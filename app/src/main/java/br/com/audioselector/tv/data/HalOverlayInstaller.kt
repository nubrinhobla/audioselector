package br.com.audioselector.tv.data

import android.content.Context
import br.com.audioselector.tv.domain.model.HalOverlayResult
import br.com.audioselector.tv.domain.model.HalOverlayStage
import br.com.audioselector.tv.domain.model.HalOverlayStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Instalador do HAL v4 (`libaudio_hal_np14.so`) no Nexus Player 14.
 *
 * O `/vendor` do LineageOS 21 x86_64 é montado em **EROFS**, portanto não é
 * possível gravar diretamente em `/vendor/lib{,64}/hw/audio.primary.x86.so`.
 * Este instalador:
 *
 *  1. copia as duas ABIs do HAL (x86 + x86_64) e o `audio_policy_configuration`
 *     para `/data/vendor/audio` com `0644` + contexto SELinux
 *     (`u:object_r:vendor_hal_file:s0` / `u:object_r:vendor_configs_file:s0`);
 *  2. guarda uma cópia do HAL original (primeira execução);
 *  3. faz `mount -o bind` sobre o HAL e a política originais (dentro do mount
 *     namespace do `init`, via `nsenter -t 1 -m` quando o Magisk esconde o
 *     bind do su);
 *  4. reinicia `vendor.audio-hal` (que tem `onrestart restart audioserver`) e
 *     confirma a assinatura do dump do AudioFlinger;
 *  5. se o HAL não carregar, desmonta tudo e religa o HAL original
 *     automaticamente (rollback), evitando deixar o aparelho sem áudio.
 */
class HalOverlayInstaller(
    private val context: Context,
    private val controller: RootX86AudioController,
) {

    data class NativeLibraries(val x86: File?, val x86_64: File?) {
        val isEmpty: Boolean
            get() = x86 == null && x86_64 == null
    }

    /**
     * Localiza as duas ABIs compiladas pelo CMake dentro do APK instalado.
     * `nativeLibraryDir` aponta para `.../lib/<abi-primária>`; o diretório pai
     * contém as demais ABIs.
     */
    fun locateNativeLibraries(): NativeLibraries {
        val primaryDir = context.applicationInfo.nativeLibraryDir?.let { File(it) }
        val libRoot = primaryDir?.parentFile

        fun find(abi: String): File? {
            val extracted = listOfNotNull(
                primaryDir?.let { File(it, LIB_FILE_NAME) },
                libRoot?.let { File(File(it, abi), LIB_FILE_NAME) },
            ).firstOrNull { it.isFile }
            if (extracted != null) return extracted

            // O PackageManager só extrai a ABI primária (x86_64) do APK. Como o
            // serviço vendor.audio-hal é prefer32, precisamos também da .so x86:
            // nesse caso extraímos direto do APK base para o cache do app.
            return extractAbiFromApk(abi)
        }

        return NativeLibraries(x86 = find("x86"), x86_64 = find("x86_64"))
    }

    /** Extrai `lib/<abi>/libaudio_hal_np14.so` do APK instalado para o cache. */
    private fun extractAbiFromApk(abi: String): File? = runCatching {
        val dest = File(context.cacheDir, "hal-abi/$abi/$LIB_FILE_NAME")
        if (dest.isFile && dest.length() > 0L) return@runCatching dest

        val apkPath = context.applicationInfo.sourceDir ?: return@runCatching null
        java.util.zip.ZipFile(apkPath).use { zip ->
            val entry = zip.getEntry("lib/$abi/$LIB_FILE_NAME") ?: return@runCatching null
            dest.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        }
        dest.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()


    /**
     * Lê o XML de política embutido em `assets/` e remove os `<xi:include>`
     * cujo arquivo não existe em `/vendor/etc` (o libxml2 do audioserver falha
     * a política inteira se um include não for resolvido).
     */
    fun buildPolicyConfigurationXml(): String {
        val raw = context.assets.open(POLICY_ASSET).bufferedReader().use { it.readText() }
        return raw.lineSequence().filterNot { line ->
            if (!line.contains("<xi:include")) return@filterNot false
            val href = Regex("href=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return@filterNot true
            !File("/vendor/etc/$href").exists() && !File("/system/etc/$href").exists()
        }.joinToString("\n")
    }

    /** Escreve a política final no cache do app (cópia privilegiada vem depois). */
    fun writePolicyToCache(): File {
        val target = File(context.cacheDir, POLICY_FILE_NAME)
        target.writeText(buildPolicyConfigurationXml())
        return target
    }

    suspend fun install(hdmiPcmNode: String?, restartAudioServer: Boolean = true): HalOverlayResult =
        withContext(Dispatchers.IO) {
            val log = mutableListOf<String>()
            val libs = locateNativeLibraries()

            if (libs.isEmpty) {
                return@withContext HalOverlayResult(
                    success = false,
                    stage = HalOverlayStage.FAILED,
                    logLines = listOf("Nenhuma biblioteca nativa encontrada em ${context.applicationInfo.nativeLibraryDir}"),
                    halLoaded = false,
                    rolledBack = false,
                    messagePtBr = "APK instalado sem as ABIs x86/x86_64 — reinstale o APK gerado pelo CI.",
                )
            }
            if (libs.x86 == null) {
                log += "AVISO: ABI x86 ausente; o serviço vendor.audio-hal é prefer32 e pode continuar com o HAL antigo."
            }

            val policyFile = writePolicyToCache()
            val script = buildInstallScript(libs, policyFile, hdmiPcmNode, restartAudioServer)
            val result = controller.execPrivileged(script, timeoutSec = 180L)
            log += result.stdout.lineSequence().filter { it.isNotBlank() }.toList()
            if (result.stderr.isNotBlank()) {
                log += "STDERR: " + result.stderr.trim().take(600)
            }

            val mounted = result.stdout.contains(MARKER_MOUNTED)
            val halLoaded = result.stdout.contains(MARKER_HAL_LOADED)
            val policyLoaded = result.stdout.contains(MARKER_POLICY_LOADED)
            val dumpBytes = Regex("DUMP_BYTES=(\\d+)")
                .find(result.stdout)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val audioServerState = Regex("AUDIOSERVER=(\\w*)")
                .find(result.stdout)?.groupValues?.get(1).orEmpty()
            // audioserver parado/crash-loop (ex.: politica invalida) é falha real:
            // nesse caso o rollback NUNCA pode ser dispensado.
            val audioServerDead = audioServerState.isNotEmpty() && audioServerState != "running"
            val stagedMissing = Regex("NP14_STAGE_MISSING=(\\S+)")
                .findAll(result.stdout).map { it.groupValues[1] }.toList()
            // dumpsys sem permissão devolve 0 bytes: nesse caso NÃO sabemos se o HAL
            // carregou, então jamais revertemos por causa disso.
            val dumpUnreadable = dumpBytes == 0

            if (!mounted) {
                log += "Bind-mount não confirmado em /proc/1/mounts (namespace do init)."
            }
            if (!halLoaded && (!dumpUnreadable || audioServerDead)) {
                log += "AudioFlinger não reportou a assinatura do HAL v4 após 30s."
            }
            if (dumpUnreadable) {
                log += "dumpsys media.audio_flinger devolveu 0 bytes (sem permissão de DUMP ou serviço morto)."
            }
            log += "init.svc.audioserver=$audioServerState"
            if (audioServerDead) {
                log += "audioserver NÃO está rodando — a política XML provavelmente foi rejeitada."
            }

            if (result.stdout.contains(MARKER_NOT_ROOT)) {
                return@withContext HalOverlayResult(
                    success = false,
                    stage = HalOverlayStage.FAILED,
                    logLines = log + "Shell privilegiado NAO e root (uid != 0).",
                    halLoaded = false,
                    rolledBack = false,
                    messagePtBr = "O shell disponível não é root (uid 0): a Ponte ADB conectou, mas " +
                        "'adb root' foi recusado. Ative o Acesso Root/Magisk nas Opções do Desenvolvedor — " +
                        "sem uid 0 o bind-mount em /vendor é impossível.",
                )
            }

            if (!mounted) {
                // Nada foi montado (falta root/ADB ou /vendor recusou o bind):
                // não há o que reverter, então não mexemos no HAL original.
                return@withContext HalOverlayResult(
                    success = false,
                    stage = HalOverlayStage.FAILED,
                    logLines = log,
                    halLoaded = false,
                    rolledBack = false,
                    messagePtBr = "Falha ao montar o HAL v4 em /vendor: " + firstError(log) +
                        if (stagedMissing.isEmpty()) {
                            " (root/ADB precisa estar ativo; nada foi alterado no HAL original)."
                        } else {
                            " (arquivo não preparado: " + stagedMissing.joinToString(", ") + ")."
                        },
                )
            }

            if (!halLoaded && (!dumpUnreadable || audioServerDead)) {
                log += "Executando rollback automático para não deixar o aparelho sem áudio..."
                val rollback = controller.execPrivileged(buildUninstallScript(), timeoutSec = 90L)
                log += rollback.stdout.lineSequence().filter { it.isNotBlank() }.toList()
                return@withContext HalOverlayResult(
                    success = false,
                    stage = HalOverlayStage.FAILED,
                    logLines = log,
                    halLoaded = false,
                    rolledBack = true,
                    messagePtBr = if (audioServerDead)
                        "O audioserver não subiu com o HAL v4 (política XML rejeitada?). Overlay revertido e áudio original religado."
                    else
                        "O HAL v4 foi montado mas não carregou. Overlay revertido e HAL original religado.",
                )
            }

            HalOverlayResult(
                success = mounted,
                stage = when {
                    halLoaded -> HalOverlayStage.HAL_LOADED
                    mounted -> HalOverlayStage.BIND_MOUNTED
                    else -> HalOverlayStage.FAILED
                },
                logLines = log,
                halLoaded = halLoaded,
                rolledBack = false,
                messagePtBr = when {
                    halLoaded && policyLoaded ->
                        "HAL v4 ativo: 8 canais LPCM (5.1/7.1) + IEC61937 (AC-3/E-AC-3/DTS/DTS-HD) e política 7.0 carregadas."
                    halLoaded ->
                        "HAL v4 carregado. A política XML não confirmou os perfis 'direct_pcm'/'hdmi_bitstream' — verifique o log."
                    else ->
                        "Bind-mount aplicado em /vendor, mas o AudioFlinger não confirmou a assinatura do HAL v4. " +
                            "Veja o log e o cartão de status."
                },
            )
        }

    suspend fun uninstall(): HalOverlayResult = withContext(Dispatchers.IO) {
        val result = controller.execPrivileged(buildUninstallScript(), timeoutSec = 90L)
        val log = result.stdout.lineSequence().filter { it.isNotBlank() }.toList() +
            listOfNotNull(result.stderr.takeIf { it.isNotBlank() }?.let { "STDERR: $it" })

        val restored = result.stdout.contains(MARKER_RESTORED)
        val notRoot = result.stdout.contains(MARKER_NOT_ROOT)
        val stillMounted = result.stdout.contains("NP14_STILL_MOUNTED")

        HalOverlayResult(
            success = restored,
            stage = HalOverlayStage.NOT_INSTALLED,
            logLines = log,
            halLoaded = false,
            rolledBack = false,
            messagePtBr = when {
                notRoot -> "Sem root (uid 0): nada foi desmontado. Ative o Acesso Root/Magisk."
                stillMounted -> "A desmontagem não foi confirmada em /proc/1/mounts — reinicie o aparelho."
                restored -> "Overlay removido: HAL estéreo original e política XML do vendor restaurados."
                else -> "Remoção não confirmada: ${firstError(log)}"
            },
        )
    }

    /**
     * Estado real do overlay.
     *
     * O bind-mount é feito no namespace de mount do `init`, então
     * `/proc/self/mounts` (uid do app) **não** mostra nada e `/data/vendor/audio`
     * também não é legível sem root — era por isso que o cartão mostrava
     * "não instalado" mesmo com o HAL ativo. Com root/ADB lemos
     * `/proc/1/mounts`, `ls -Z /data/vendor/audio` e o dump do AudioFlinger.
     */
    fun readStatus(withDump: Boolean = false): HalOverlayStatus {
        val probe = if (controller.hasCachedRoot()) probeViaRoot() else null
        // Só dizemos "root disponível" se o shell privilegiado realmente for uid 0.
        val rootAvailable = probe?.isRoot == true

        val selfMounts = runCatching { File("/proc/self/mounts").readLines() }.getOrDefault(emptyList())
        val mounts = (probe?.mounts.orEmpty() + selfMounts).distinct()

        val libraryMounts = mounts.filter { line ->
            val target = line.split(" ").getOrNull(1) ?: ""
            target.startsWith("/vendor/lib") && target.contains("audio.primary")
        }.map { it.trim() }

        val policyMount = mounts.firstOrNull { line ->
            line.split(" ").getOrNull(1) == POLICY_MOUNT_TARGET
        }?.trim()

        val staged = probe?.staged?.takeIf { it.isNotEmpty() } ?: runCatching {
            File(STAGE_DIR).listFiles()
                ?.filter { it.name.startsWith(LIB_FILE_NAME.removeSuffix(".so")) }
                ?.map { it.name }
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())

        val dumpText = probe?.rawDump
        fun looksLoaded(text: String?): Boolean =
            text != null && (text.contains(HAL_DUMP_SIGNATURE) || text.contains(HAL_DUMP_SIGNATURE_ALT))

        val halLoaded = probe?.halLoaded == true ||
            looksLoaded(dumpText) ||
            (probe == null && withDump && looksLoaded(readHalDump()))
        val policyLoaded = probe?.policyLoaded == true

        val stage = when {
            halLoaded -> HalOverlayStage.HAL_LOADED
            libraryMounts.isNotEmpty() || policyMount != null -> HalOverlayStage.BIND_MOUNTED
            staged.isNotEmpty() -> HalOverlayStage.STAGED
            else -> HalOverlayStage.NOT_INSTALLED
        }

        val signature = dumpText?.lineSequence()
            ?.firstOrNull { it.contains(HAL_DUMP_SIGNATURE) || it.contains(HAL_DUMP_SIGNATURE_ALT) }
            ?.trim()

        return HalOverlayStatus(
            stage = stage,
            libraryBindMounts = libraryMounts,
            policyBindMount = policyMount,
            stagedLibraries = staged,
            halDumpSignature = signature,
            surroundFormatsReported = parseSurroundFormats(dumpText ?: probe?.formatsHint),
            selinuxContexts = probe?.selinux.orEmpty(),
            rootAvailable = rootAvailable,
            detail = when (stage) {
                HalOverlayStage.HAL_LOADED ->
                    "HAL v4 confirmado pelo AudioFlinger" + (if (policyLoaded) " + política 7.0 (hdmi_bitstream/direct_pcm)." else ".")
                HalOverlayStage.BIND_MOUNTED ->
                    "${libraryMounts.size} bind-mount(s) visíveis + política=" + (policyMount != null) +
                        " — o AudioFlinger ainda não reportou a assinatura."
                HalOverlayStage.STAGED ->
                    "Arquivos em $STAGE_DIR (" + staged.joinToString(", ") + "), bind-mount pendente (root/ADB)."
                HalOverlayStage.FAILED ->
                    "Última tentativa falhou e foi revertida — veja o log abaixo."
                HalOverlayStage.NOT_INSTALLED ->
                    if (rootAvailable) "Nada montado em /vendor — HAL estéreo original em uso (2.0)."
                    else "Sem root/ADB: não é possível ler o namespace do init, então este estado não é confiável."
            },
        )
    }

    private data class RootProbe(
        val uid: String,
        val isRoot: Boolean,
        val mounts: List<String>,
        val staged: List<String>,
        val selinux: String,
        val rawDump: String?,
        val formatsHint: String?,
        val halLoaded: Boolean,
        val policyLoaded: Boolean,
    )

    /** Uma única chamada privilegiada para ler tudo o que importa. */
    private fun probeViaRoot(): RootProbe? {
        val script = listOf(
            "echo NP14P_UID",
            "id -u 2>/dev/null",
            "echo NP14P_MOUNTS",
            "grep -hE ' /vendor/(lib|lib64)/hw/audio.primary.x86[.]so | /vendor/etc/audio_policy_configuration[.]xml ' /proc/1/mounts /proc/self/mounts 2>/dev/null | head -8",
            "echo NP14P_STAGE",
            "ls -Z $STAGE_DIR 2>/dev/null | head -12",
            "echo NP14P_SIG",
            "dumpsys media.audio_flinger 2>/dev/null | grep -E 'AudioSelector NP14|NP14 stream|hdmi_bitstream|direct_pcm' | head -8",
            "echo NP14P_FORMATS",
            "dumpsys media.audio_flinger 2>/dev/null | grep -m 40 'AUDIO_FORMAT_'",
            "echo NP14P_POLICY",
            "dumpsys media.audio_policy 2>/dev/null | grep -cE 'hdmi_bitstream|direct_pcm'",
            "echo NP14P_END",
        ).joinToString("\n")

        val result = controller.execPrivileged(script, timeoutSec = 25L)
        val out = result.stdout
        if (!out.contains("NP14P_MOUNTS")) return null

        fun section(name: String, next: String): String {
            val from = out.indexOf(name).takeIf { it >= 0 } ?: return ""
            val bodyStart = from + name.length
            val to = out.indexOf(next, bodyStart).takeIf { it >= 0 } ?: out.length
            return out.substring(bodyStart, to).trim()
        }

        val uidOut = section("NP14P_UID", "NP14P_MOUNTS").trim()
        val isRoot = uidOut == "0"
        val mounts = section("NP14P_MOUNTS", "NP14P_STAGE")
            .lineSequence().filter { it.isNotBlank() }.toList()
        val staged = section("NP14P_STAGE", "NP14P_SIG")
            .lineSequence().filter { it.isNotBlank() }.map { it.trim() }.toList()
        val sigText = section("NP14P_SIG", "NP14P_FORMATS")
        val formatsHint = section("NP14P_FORMATS", "NP14P_POLICY")
        val policyCount = section("NP14P_POLICY", "NP14P_END").toIntOrNull() ?: 0

        return RootProbe(
            uid = uidOut,
            isRoot = isRoot,
            mounts = mounts,
            staged = staged,
            selinux = staged.filter { it.contains(LIB_FILE_NAME) }.joinToString("\n"),
            rawDump = sigText.takeIf { it.isNotBlank() },
            formatsHint = formatsHint.takeIf { it.isNotBlank() },
            halLoaded = sigText.contains(HAL_DUMP_SIGNATURE) || sigText.contains(HAL_DUMP_SIGNATURE_ALT),
            policyLoaded = policyCount > 0,
        )
    }

    // ------------------------------------------------------------------
    // Scripts privilegiados
    // ------------------------------------------------------------------

    private fun buildInstallScript(
        libs: NativeLibraries,
        policyFile: File,
        hdmiPcmNode: String?,
        restartAudioServer: Boolean,
    ): String {
        val mountBlock = buildString {
            libs.x86?.let {
                appendLine(
                    "mountpoint -q /vendor/lib/hw/audio.primary.x86.so || " +
                        "mount -o bind \"$STAGE_DIR/$LIB_FILE_NAME\" /vendor/lib/hw/audio.primary.x86.so || echo NP14_MOUNT_FAIL_x86"
                )
            }
            libs.x86_64?.let {
                appendLine(
                    "mountpoint -q /vendor/lib64/hw/audio.primary.x86.so || " +
                        "mount -o bind \"$STAGE_DIR/$LIB64_FILE_NAME\" /vendor/lib64/hw/audio.primary.x86.so || echo NP14_MOUNT_FAIL_x86_64"
                )
            }
            appendLine(
                "mountpoint -q $POLICY_MOUNT_TARGET || " +
                    "mount -o bind \"$STAGE_DIR/$POLICY_FILE_NAME\" $POLICY_MOUNT_TARGET || echo NP14_MOUNT_FAIL_POLICY"
            )
        }

        val copyBlock = buildString {
            libs.x86?.let {
                appendLine("cp -f ${sq(it.absolutePath)} \"$STAGE_DIR/$LIB_FILE_NAME\" || exit 21")
            }
            libs.x86_64?.let {
                appendLine("cp -f ${sq(it.absolutePath)} \"$STAGE_DIR/$LIB64_FILE_NAME\" || exit 22")
            }
            appendLine("cp -f ${sq(policyFile.absolutePath)} \"$STAGE_DIR/$POLICY_FILE_NAME\" || exit 23")
        }

        val propBlock = buildString {
            if (!hdmiPcmNode.isNullOrBlank()) {
                appendLine("setprop $PROP_HDMI_PCM ${hdmiPcmNode.filter { it.isLetterOrDigit() }}")
            }
            appendLine("setprop persist.audio.hdmi.multichannel true")
            if (restartAudioServer) {
                // Sequencia usada pelos ROMs x86: garante que o processo relê a .so
                // montada (o `ctl.restart` isolado é fire-and-forget e pode não existir
                // com esse nome de serviço em todas as builds).
                appendLine("setprop ctl.restart vendor.audio-hal 2>/dev/null")
                appendLine("setprop ctl.restart audio-hal-2-0 2>/dev/null")
                appendLine("stop vendor.audio-hal 2>/dev/null")
                appendLine("stop audio-hal-2-0 2>/dev/null")
                appendLine("killall -9 android.hardware.audio.service 2>/dev/null")
                appendLine("killall audioserver 2>/dev/null")
                appendLine("sleep 1")
                appendLine("start vendor.audio-hal 2>/dev/null || start audio-hal-2-0 2>/dev/null")
            }
        }

        val template = """
            # AudioSelector NP14 - instalacao do HAL v4 sobre /vendor (EROFS)
            STAGE=$STAGE_DIR
            if [ "`id -u 2>/dev/null`" != "0" ]; then
              echo $MARKER_NOT_ROOT
              echo "uid=`id -u 2>/dev/null` — sem root o bind-mount em /vendor e impossivel"
              exit 30
            fi
            echo NP14_UID_OK
            mkdir -p "@@STAGE" || exit 11
            for pair in \
              /vendor/lib/hw/audio.primary.x86.so:@@STAGE/stock.audio.primary.x86.so \
              /vendor/lib64/hw/audio.primary.x86.so:@@STAGE/stock.audio.primary.x86_64.so \
              /vendor/etc/audio_policy_configuration.xml:@@STAGE/stock.audio_policy_configuration.xml; do
              src=@@{pair%%:*}; dst=@@{pair##*:}
              if [ -e "@@{src}" ] && [ ! -e "@@{dst}" ]; then cp -f "@@{src}" "@@{dst}" 2>/dev/null; fi
            done
            $copyBlock
            chmod 0644 "@@STAGE/$LIB_FILE_NAME" "@@STAGE/$POLICY_FILE_NAME" 2>/dev/null
            chmod 0644 "@@STAGE/$LIB64_FILE_NAME" 2>/dev/null
            chown root:root "@@STAGE/$LIB_FILE_NAME" "@@STAGE/$POLICY_FILE_NAME" 2>/dev/null
            chcon u:object_r:vendor_hal_file:s0 "@@STAGE/$LIB_FILE_NAME" 2>/dev/null
            chcon u:object_r:vendor_hal_file:s0 "@@STAGE/$LIB64_FILE_NAME" 2>/dev/null
            chcon u:object_r:vendor_configs_file:s0 "@@STAGE/$POLICY_FILE_NAME" 2>/dev/null
            ls -lZ "@@STAGE" 2>/dev/null
            for f in "@@STAGE/$LIB_FILE_NAME" "@@STAGE/$LIB64_FILE_NAME" "@@STAGE/$POLICY_FILE_NAME"; do
              [ -s "@@f" ] || echo NP14_STAGE_MISSING=@@f
            done
            echo MOUNT_PHASE=1
            $mountBlock
            if ! grep -q " $POLICY_MOUNT_TARGET " /proc/1/mountinfo 2>/dev/null; then
              if command -v nsenter >/dev/null 2>&1; then
                echo MOUNT_PHASE=2
                nsenter -t 1 -m -- mountpoint -q /vendor/lib/hw/audio.primary.x86.so || nsenter -t 1 -m -- mount -o bind "@@STAGE/$LIB_FILE_NAME" /vendor/lib/hw/audio.primary.x86.so 2>/dev/null
                nsenter -t 1 -m -- mountpoint -q /vendor/lib64/hw/audio.primary.x86.so || nsenter -t 1 -m -- mount -o bind "@@STAGE/$LIB64_FILE_NAME" /vendor/lib64/hw/audio.primary.x86.so 2>/dev/null
                nsenter -t 1 -m -- mountpoint -q $POLICY_MOUNT_TARGET || nsenter -t 1 -m -- mount -o bind "@@STAGE/$POLICY_FILE_NAME" $POLICY_MOUNT_TARGET 2>/dev/null
              fi
            fi
            $propBlock
            if grep -q " $POLICY_MOUNT_TARGET " /proc/1/mounts 2>/dev/null || grep -q " $POLICY_MOUNT_TARGET " /proc/self/mounts 2>/dev/null; then echo $MARKER_MOUNTED; fi
            i=0
            sig=0
            while [ @@i -lt 15 ]; do
              sig=`dumpsys media.audio_flinger 2>/dev/null | grep -cE "$HAL_DUMP_SIGNATURE|$HAL_DUMP_SIGNATURE_ALT"`
              [ "@@sig" -gt 0 ] && break
              sleep 2
              i=`expr @@i + 1`
            done
            dump_bytes=`dumpsys media.audio_flinger 2>/dev/null | wc -c`
            echo DUMP_BYTES=@@dump_bytes
            echo AUDIOSERVER=`getprop init.svc.audioserver`
            echo HAL_SIGNATURE=@@sig
            if [ "@@sig" -eq 0 ]; then
              # Fallback: o processo do HAL mapeou o NOSSO inode (bind-mount ativo)?
              mnt_inode=`stat -c '%d:%i' /vendor/lib64/hw/audio.primary.x86.so 2>/dev/null`
              [ -z "@@mnt_inode" ] && mnt_inode=`stat -c '%d:%i' /vendor/lib/hw/audio.primary.x86.so 2>/dev/null`
              stage_inode=`stat -c '%d:%i' "@@STAGE/$LIB64_FILE_NAME" 2>/dev/null`
              [ -z "@@stage_inode" ] && stage_inode=`stat -c '%d:%i' "@@STAGE/$LIB_FILE_NAME" 2>/dev/null`
              echo MOUNT_INODE=@@mnt_inode STAGE_INODE=@@stage_inode
              if [ -n "@@mnt_inode" ] && [ "@@mnt_inode" = "@@stage_inode" ]; then
                for p in `pidof android.hardware.audio.service` `pidof vendor.audio-hal` `pidof audioserver`; do
                  for f in /proc/@@p/map_files/*; do
                    case "`readlink @@f 2>/dev/null`" in
                      *audio.primary.x86.so*)
                        if [ "`stat -c '%d:%i' @@f 2>/dev/null`" = "@@mnt_inode" ]; then
                          echo NP14_MAPPED_INODE
                          sig=1
                        fi
                        ;;
                    esac
                  done
                done
              fi
              echo HAL_SIGNATURE_AFTER_MAPS=@@sig
            fi
            if [ "@@sig" -gt 0 ]; then echo $MARKER_HAL_LOADED; fi
            pol=`dumpsys media.audio_policy 2>/dev/null | grep -c hdmi_bitstream`
            if [ "@@pol" -gt 0 ]; then echo $MARKER_POLICY_LOADED; fi
            dumpsys media.audio_policy 2>/dev/null | grep -m3 -E "direct_pcm|hdmi_bitstream|HDMI Out"
            echo DONE
        """.trimIndent()

        return template.replace("@@", "$")
    }

    private fun buildUninstallScript(): String {
        val template = """
            # AudioSelector NP14 - remocao do overlay
            if [ "`id -u 2>/dev/null`" != "0" ]; then
              echo $MARKER_NOT_ROOT
              exit 30
            fi
            umount /vendor/lib/hw/audio.primary.x86.so 2>/dev/null
            umount /vendor/lib64/hw/audio.primary.x86.so 2>/dev/null
            umount $POLICY_MOUNT_TARGET 2>/dev/null
            if command -v nsenter >/dev/null 2>&1; then
              nsenter -t 1 -m -- umount /vendor/lib/hw/audio.primary.x86.so 2>/dev/null
              nsenter -t 1 -m -- umount /vendor/lib64/hw/audio.primary.x86.so 2>/dev/null
              nsenter -t 1 -m -- umount $POLICY_MOUNT_TARGET 2>/dev/null
            fi
            setprop $PROP_HDMI_PCM ""
            setprop ctl.restart vendor.audio-hal 2>/dev/null
            stop vendor.audio-hal 2>/dev/null
            killall -9 android.hardware.audio.service 2>/dev/null
            killall audioserver 2>/dev/null
            sleep 1
            start vendor.audio-hal 2>/dev/null || true
            rm -f $STAGE_DIR/$LIB_FILE_NAME $STAGE_DIR/$LIB64_FILE_NAME $STAGE_DIR/$POLICY_FILE_NAME 2>/dev/null
            sleep 1
            if grep -q " $POLICY_MOUNT_TARGET " /proc/1/mounts 2>/dev/null; then
              echo NP14_STILL_MOUNTED
            else
              echo $MARKER_RESTORED
            fi
            echo DONE
        """.trimIndent()
        return template.replace("@@", "$")
    }

    private fun readHalDump(): String? {
        val result = controller.execPrivileged(
            "dumpsys media.audio_flinger 2>/dev/null | grep -E \"$HAL_DUMP_SIGNATURE|$HAL_DUMP_SIGNATURE_ALT|hdmi_bitstream|direct_pcm|primary output\" | head -40",
            timeoutSec = 15L,
        )
        return result.stdout.takeIf { it.isNotBlank() }
    }

    private fun readSelinuxContexts(): String {
        val result = controller.execPrivileged(
            "ls -ZZ $STAGE_DIR 2>/dev/null | head -8",
            timeoutSec = 10L,
        )
        return result.stdout.trim()
    }

    private fun parseSurroundFormats(dump: String?): List<String> {
        if (dump.isNullOrBlank()) return emptyList()
        return Regex("""AUDIO_FORMAT_[A-Z0-9_]+""")
            .findAll(dump)
            .map { it.value }
            .distinct()
            .take(12)
            .toList()
    }

    private fun firstError(log: List<String>): String =
        log.firstOrNull { it.startsWith("STDERR") || it.contains("failed", true) || it.contains("No such file") }
            ?.take(180)
            ?: "verifique se o root/ADB está ativo"

    private fun sq(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    companion object {
        const val LIB_FILE_NAME = "libaudio_hal_np14.so"
        const val LIB64_FILE_NAME = "libaudio_hal_np14_64.so"
        const val POLICY_FILE_NAME = "audio_policy_configuration_np14.xml"
        const val POLICY_ASSET = "audio_policy_configuration_np14.xml"
        const val STAGE_DIR = "/data/vendor/audio"
        const val POLICY_MOUNT_TARGET = "/vendor/etc/audio_policy_configuration.xml"
        const val PROP_HDMI_PCM = "persist.audioselector.hdmi.pcm"
        const val HAL_DUMP_SIGNATURE = "AudioSelector NP14"
        /** Segunda assinatura: linha "NP14 stream" do `out_dump` do HAL. */
        const val HAL_DUMP_SIGNATURE_ALT = "NP14 stream"

        private const val MARKER_MOUNTED = "NP14_MOUNTED_OK"
        private const val MARKER_HAL_LOADED = "NP14_HAL_LOADED_OK"
        private const val MARKER_POLICY_LOADED = "NP14_POLICY_LOADED_OK"
        private const val MARKER_RESTORED = "NP14_RESTORED_OK"
        private const val MARKER_NOT_ROOT = "NP14_NOT_ROOT"
    }
}
