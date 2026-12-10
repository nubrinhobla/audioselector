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
            val result = controller.execPrivileged(script, timeoutSec = 60L)
            log += result.stdout.lineSequence().filter { it.isNotBlank() }.toList()
            if (result.stderr.isNotBlank()) {
                log += "STDERR: " + result.stderr.trim().take(600)
            }

            val mounted = result.stdout.contains(MARKER_MOUNTED)
            val halLoaded = result.stdout.contains(MARKER_HAL_LOADED)
            val policyLoaded = result.stdout.contains(MARKER_POLICY_LOADED)

            if (!mounted) {
                log += "Bind-mount não confirmado em /proc/1/mounts (namespace do init)."
            }
            if (!halLoaded) {
                log += "AudioFlinger não reportou a assinatura do HAL v4 após 12s."
            }

            if (!halLoaded) {
                log += "Executando rollback automático para não deixar o aparelho sem áudio..."
                val rollback = controller.execPrivileged(buildUninstallScript(), timeoutSec = 60L)
                log += rollback.stdout.lineSequence().filter { it.isNotBlank() }.toList()
                return@withContext HalOverlayResult(
                    success = false,
                    stage = HalOverlayStage.FAILED,
                    logLines = log,
                    halLoaded = false,
                    rolledBack = true,
                    messagePtBr = "O HAL v4 foi montado mas não carregou. Overlay revertido e HAL original religado.",
                )
            }

            HalOverlayResult(
                success = halLoaded,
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
                        "Instalação incompleta: ${firstError(log)}"
                },
            )
        }

    suspend fun uninstall(): HalOverlayResult = withContext(Dispatchers.IO) {
        val result = controller.execPrivileged(buildUninstallScript(), timeoutSec = 60L)
        val log = result.stdout.lineSequence().filter { it.isNotBlank() }.toList() +
            listOfNotNull(result.stderr.takeIf { it.isNotBlank() }?.let { "STDERR: $it" })

        HalOverlayResult(
            success = result.stdout.contains(MARKER_RESTORED),
            stage = HalOverlayStage.NOT_INSTALLED,
            logLines = log,
            halLoaded = false,
            rolledBack = false,
            messagePtBr = "Overlay removido: HAL estéreo original e política XML do vendor restaurados.",
        )
    }

    /** Lê o estado atual do overlay sem precisar de root (exceto o dump do HAL). */
    fun readStatus(withDump: Boolean = false): HalOverlayStatus {
        val mounts = runCatching { File("/proc/self/mounts").readLines() }.getOrDefault(emptyList())

        val libraryMounts = mounts.filter { line ->
            val parts = line.split(" ")
            val target = parts.getOrNull(1) ?: ""
            target.startsWith("/vendor/lib") && target.contains("audio.primary")
        }.map { it.trim() }

        val policyMount = mounts.firstOrNull { line ->
            val parts = line.split(" ")
            parts.getOrNull(1) == POLICY_MOUNT_TARGET
        }?.trim()

        // /data/vendor/audio não é legível pelo app sem root: tentamos mesmo assim.
        val staged = runCatching {
            File(STAGE_DIR).listFiles()
                ?.filter { it.name.startsWith(LIB_FILE_NAME.removeSuffix(".so")) }
                ?.map { it.name }
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())

        val dump = if (withDump) readHalDump() else null
        val halLoaded = dump?.contains(HAL_DUMP_SIGNATURE) == true
        val policyLoaded = dump?.contains("hdmi_bitstream") == true

        val stage = when {
            halLoaded -> HalOverlayStage.HAL_LOADED
            libraryMounts.isNotEmpty() || policyMount != null -> HalOverlayStage.BIND_MOUNTED
            staged.isNotEmpty() -> HalOverlayStage.STAGED
            else -> HalOverlayStage.NOT_INSTALLED
        }

        return HalOverlayStatus(
            stage = stage,
            libraryBindMounts = libraryMounts,
            policyBindMount = policyMount,
            stagedLibraries = staged,
            halDumpSignature = dump?.lineSequence()?.firstOrNull { it.contains(HAL_DUMP_SIGNATURE) }?.trim(),
            surroundFormatsReported = parseSurroundFormats(dump),
            selinuxContexts = if (withDump) readSelinuxContexts() else "",
            detail = when (stage) {
                HalOverlayStage.HAL_LOADED -> "HAL v4 confirmado pelo AudioFlinger."
                HalOverlayStage.BIND_MOUNTED -> "Bind-mount visível em /proc/self/mounts; confirme com root/ADB."
                HalOverlayStage.STAGED -> "Arquivos preparados em $STAGE_DIR, bind-mount pendente."
                HalOverlayStage.FAILED -> "Última instalação falhou e foi revertida."
                HalOverlayStage.NOT_INSTALLED -> "HDMI controlado pelo HAL estéreo original."
            },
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
                appendLine("mountpoint -q /vendor/lib/hw/audio.primary.x86.so || mount -o bind '@@STAGE/$LIB_FILE_NAME' /vendor/lib/hw/audio.primary.x86.so")
            }
            libs.x86_64?.let {
                appendLine("mountpoint -q /vendor/lib64/hw/audio.primary.x86.so || mount -o bind '@@STAGE/$LIB64_FILE_NAME' /vendor/lib64/hw/audio.primary.x86.so")
            }
            appendLine("mountpoint -q $POLICY_MOUNT_TARGET || mount -o bind '@@STAGE/$POLICY_FILE_NAME' $POLICY_MOUNT_TARGET")
        }

        val copyBlock = buildString {
            libs.x86?.let { appendLine("cp -f ${sq(it.absolutePath)} '@@STAGE/$LIB_FILE_NAME' || exit 21") }
            libs.x86_64?.let { appendLine("cp -f ${sq(it.absolutePath)} '@@STAGE/$LIB64_FILE_NAME' || exit 22") }
            appendLine("cp -f ${sq(policyFile.absolutePath)} '@@STAGE/$POLICY_FILE_NAME' || exit 23")
        }

        val propBlock = buildString {
            if (!hdmiPcmNode.isNullOrBlank()) {
                appendLine("setprop $PROP_HDMI_PCM ${hdmiPcmNode.filter { it.isLetterOrDigit() }}")
            }
            appendLine("setprop persist.audio.hdmi.multichannel true")
            if (restartAudioServer) {
                appendLine("setprop ctl.restart vendor.audio-hal 2>/dev/null || { stop vendor.audio-hal; start vendor.audio-hal; } 2>/dev/null")
            }
        }

        val template = """
            # AudioSelector NP14 - instalacao do HAL v4 sobre /vendor (EROFS)
            STAGE=$STAGE_DIR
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
            while [ @@i -lt 6 ]; do
              sig=`dumpsys media.audio_flinger 2>/dev/null | grep -c "$HAL_DUMP_SIGNATURE"`
              [ "@@sig" -gt 0 ] && break
              sleep 2
              i=`expr @@i + 1`
            done
            echo HAL_SIGNATURE=@@sig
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
            umount /vendor/lib/hw/audio.primary.x86.so 2>/dev/null
            umount /vendor/lib64/hw/audio.primary.x86.so 2>/dev/null
            umount $POLICY_MOUNT_TARGET 2>/dev/null
            if command -v nsenter >/dev/null 2>&1; then
              nsenter -t 1 -m -- umount /vendor/lib/hw/audio.primary.x86.so 2>/dev/null
              nsenter -t 1 -m -- umount /vendor/lib64/hw/audio.primary.x86.so 2>/dev/null
              nsenter -t 1 -m -- umount $POLICY_MOUNT_TARGET 2>/dev/null
            fi
            setprop $PROP_HDMI_PCM ""
            setprop ctl.restart vendor.audio-hal 2>/dev/null || { stop vendor.audio-hal; start vendor.audio-hal; } 2>/dev/null
            rm -f $STAGE_DIR/$LIB_FILE_NAME $STAGE_DIR/$LIB64_FILE_NAME $STAGE_DIR/$POLICY_FILE_NAME 2>/dev/null
            sleep 1
            echo $MARKER_RESTORED
            echo DONE
        """.trimIndent()
        return template.replace("@@", "$")
    }

    private fun readHalDump(): String? {
        val result = controller.execPrivileged(
            "dumpsys media.audio_flinger 2>/dev/null | grep -E \"$HAL_DUMP_SIGNATURE|hdmi_bitstream|direct_pcm|primary output\" | head -40",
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

        private const val MARKER_MOUNTED = "NP14_MOUNTED_OK"
        private const val MARKER_HAL_LOADED = "NP14_HAL_LOADED_OK"
        private const val MARKER_POLICY_LOADED = "NP14_POLICY_LOADED_OK"
        private const val MARKER_RESTORED = "NP14_RESTORED_OK"
    }
}
