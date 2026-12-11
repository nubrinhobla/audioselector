package br.com.audioselector.tv.data

import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import br.com.audioselector.tv.domain.model.RootAccessBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Controlador de Hardware x86_64 de 2ª Geração para o Nexus Player 14 (LineageOS 21.0 / BRTDTV).
 *
 * Correções críticas aplicadas após teste real em PC com Placa de Vídeo AMD Radeon:
 * 1. **Leitura Direta de `/proc/asound` SEM DEPENDER DE ROOT**:
 *    Usa `java.io.File("/proc/asound/cards")` e `/proc/asound/pcm` diretamente,
 *    listando imediatamente todas as saídas HDMI da GPU AMD (`HDA-ATI`, `HD-Audio Generic`, `pcmC*D3p/7p/8p/9p`)
 *    mesmo que o Root ainda não tenha sido autorizado!
 * 2. **Busca Exaustiva de Root + Ponte Local ADB (`127.0.0.1:5555`)**:
 *    Testa todos os caminhos (`su`, `/system/xbin/su`, `/system/bin/su`, `/sbin/su`, `/debug_ramdisk/su`, `su 0 sh -c`)
 *    e, caso a ISO esteja sem daemon `su` para apps (comum no LineageOS 21 userdebug sem Magisk),
 *    conecta automaticamente no `adbd` local (`adb -s 127.0.0.1:5555 root` + `shell`)!
 * 3. **Configuração Dupla dos DOIS HALs do Android-x86**:
 *    - `audio.primary.x86` (`hal.audio.out.hdmi`, `hal.audio.out`, `hal.audio.primary.hdmi`)
 *    - `audio.hdmi.x86` (`persist.audio.hdmi.card`, `persist.audio.hdmi.card_num`, `persist.audio.hdmi.device`, `persist.audio.hdmi.multichannel=true`)
 */
class RootX86AudioController {

    private var cachedSuPath: String? = null
    /** Backend validado na sessao; a Ponte ADB nao preenche `cachedSuPath`. */
    @Volatile
    private var cachedBackend: RootAccessBackend? = null
    @Volatile
    var lastCommandLog: String = "Aguardando execução..."
        private set

    data class PrivilegeProbe(
        val backend: RootAccessBackend,
        val suPath: String?,
        val detail: String,
    )

    fun probePrivilegeBackend(hasWriteSecurePerm: Boolean): PrivilegeProbe {
        // 1. Testa todos os binários `su` possíveis em x86_64 (Magisk, KernelSU, SuperSU, Lineage addonsu, Android-x86 su)
        val candidatePaths = listOf(
            "/system/xbin/su",
            "/system/bin/su",
            "/sbin/su",
            "/debug_ramdisk/su",
            "/vendor/bin/su",
            "/product/bin/su",
            "su"
        )

        val errors = mutableListOf<String>()
        for (bin in candidatePaths) {
            if (bin.startsWith("/") && !File(bin).exists()) continue

            // Variante A: escrita via stdin (`su` interativo — compatível com 100% das builds Magisk e Lineage su)
            val resStdin = execProcessWithStdin(listOf(bin), "id\nexit\n", timeoutSec = 6)
            if (resStdin.stdout.contains("uid=0")) {
                cachedSuPath = bin
                cachedBackend = RootAccessBackend.SU_BINARY
                return PrivilegeProbe(
                    backend = RootAccessBackend.SU_BINARY,
                    suPath = bin,
                    detail = "Root ativo via $bin (${resStdin.stdout.trim().lineSequence().firstOrNull() ?: "uid=0"})"
                )
            }

            // Variante B: `su 0 sh -c id` (formato toybox / AOSP userdebug su)
            val resZero = execProcessArgs(listOf(bin, "0", "sh", "-c", "id"), timeoutSec = 5)
            if (resZero.stdout.contains("uid=0")) {
                cachedSuPath = "$bin:0"
                cachedBackend = RootAccessBackend.SU_BINARY
                return PrivilegeProbe(
                    backend = RootAccessBackend.SU_BINARY,
                    suPath = "$bin:0",
                    detail = "Root ativo via '$bin 0' (AOSP/Lineage userdebug su)"
                )
            }

            if (resStdin.stderr.isNotBlank() || resZero.stderr.isNotBlank()) {
                errors.add("$bin -> ${(resStdin.stderr + " " + resZero.stderr).trim().take(60)}")
            }
        }

        // 2. Fallback automático para Ponte ADB Local (LineageOS 21 userdebug vem com binário `/system/bin/adb`!)
        val adbCheck = tryLocalLoopbackAdb("id", timeoutSec = 8L)
        if (adbCheck.exitCode == 0 && (adbCheck.stdout.contains("uid=0") || adbCheck.stdout.contains("uid=2000"))) {
            cachedBackend = RootAccessBackend.LOCAL_ADB_ROOT
            return PrivilegeProbe(
                backend = RootAccessBackend.LOCAL_ADB_ROOT,
                suPath = null,
                detail = "Ponte ADB Local ativa em 127.0.0.1:5555 (${adbCheck.stdout.trim().take(45)})"
            )
        }

        // 3. Permissão WRITE_SECURE_SETTINGS já concedida
        if (hasWriteSecurePerm) {
            cachedBackend = RootAccessBackend.WRITE_SECURE_SETTINGS
            return PrivilegeProbe(
                backend = RootAccessBackend.WRITE_SECURE_SETTINGS,
                suPath = null,
                detail = "WRITE_SECURE_SETTINGS ativo (Ative 'Depuração por rede' ou Magisk para controle ALSA)"
            )
        }

        val hint = if (errors.isEmpty()) {
            "Nenhum binário su liberado para apps. Ative 'Depuração por Rede / ADB' ou 'Acesso Root -> Apps' nas Opções do Desenvolvedor!"
        } else {
            "su recusou (${errors.first()}). Verifique o gerenciador Root / Opções do Desenvolvedor."
        }
        cachedBackend = RootAccessBackend.UNPRIVILEGED
        return PrivilegeProbe(
            backend = RootAccessBackend.UNPRIVILEGED,
            suPath = null,
            detail = hint,
        )
    }

    fun readSystemProperty(key: String, defaultValue: String = ""): String {
        // Usa reflexão rápida no android.os.SystemProperties antes de criar processo shell
        val reflected = runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val getMethod = clazz.getMethod("get", String::class.java, String::class.java)
            (getMethod.invoke(null, key, defaultValue) as? String)?.trim()
        }.getOrNull()

        if (!reflected.isNullOrEmpty()) return reflected

        val res = execProcessArgs(listOf("/system/bin/getprop", key), timeoutSec = 3)
        return res.stdout.trim().ifEmpty { defaultValue }
    }

    /**
     * Lê `/proc/asound/cards` diretamente pelo sistema de arquivos Linux (funciona COM ou SEM Root!).
     */
    fun readProcAsoundCardsRaw(): String {
        val direct = runCatching { File("/proc/asound/cards").takeIf { it.canRead() }?.readText() }.getOrNull()
        if (!direct.isNullOrBlank()) return direct

        val shell = execProcessArgs(listOf("sh", "-c", "cat /proc/asound/cards 2>/dev/null"), 3).stdout
        if (shell.isNotBlank()) return shell

        return runPrivilegedCommand("cat /proc/asound/cards 2>/dev/null").stdout
    }

    /**
     * Lê `/proc/asound/pcm` diretamente pelo sistema de arquivos Linux (funciona COM ou SEM Root!).
     */
    fun readProcAsoundPcmRaw(): String {
        val direct = runCatching { File("/proc/asound/pcm").takeIf { it.canRead() }?.readText() }.getOrNull()
        if (!direct.isNullOrBlank()) return direct

        val shell = execProcessArgs(listOf("sh", "-c", "cat /proc/asound/pcm 2>/dev/null"), 3).stdout
        if (shell.isNotBlank()) return shell

        return runPrivilegedCommand("cat /proc/asound/pcm 2>/dev/null").stdout
    }

    /**
     * Varre TODAS as saídas de áudio e portas HDMI/DisplayPort da Placa de Vídeo AMD/Intel/NVIDIA.
     * Nunca retorna vazio mesmo sem Root!
     */
    fun scanAlsaHdmiNodes(
        activeHalOut: String,
        activeHalHdmi: String,
        persistCard: String,
        persistCardNum: String,
        persistDevice: String,
    ): List<AlsaHdmiNode> {
        val cardsText = readProcAsoundCardsRaw()
        val pcmText = readProcAsoundPcmRaw()

        val cardMap = parseAsoundCardsDetailed(cardsText)
        val rawPcms = parseAsoundPcmPlaybackNodes(pcmText)

        // Se SELinux bloquear totalmente /proc/asound sem root, também olha /dev/snd/pcmC*D*p
        val effectivePcms = if (rawPcms.isNotEmpty()) {
            rawPcms
        } else {
            scanDevSndFallback()
        }

        return effectivePcms.map { raw ->
            val cardMeta = cardMap[raw.cardNumber]
            val cardShortId = cardMeta?.shortId ?: "Card${raw.cardNumber}"
            val cardDesc = cardMeta?.description ?: raw.deviceTitle

            val eldDump = readEldForCardAndDevice(raw.cardNumber, raw.deviceNumber)
            val eldInfo = parseEldInformation(eldDump)

            val pcmNode = "pcmC${raw.cardNumber}D${raw.deviceNumber}p"
            val isAmd = cardDesc.contains("ATI", ignoreCase = true) ||
                cardDesc.contains("AMD", ignoreCase = true) ||
                cardDesc.contains("Radeon", ignoreCase = true) ||
                (cardShortId.equals("Generic", ignoreCase = true) && raw.deviceTitle.contains("HDMI", ignoreCase = true)) ||
                (cardShortId.equals("HDMI", ignoreCase = true) && raw.deviceTitle.contains("HDMI", ignoreCase = true))

            val isIntelBug = cardShortId.contains("IntelHDMI", ignoreCase = true) ||
                cardDesc.contains("IntelHDMI", ignoreCase = true)

            val matchesPersistHal = (
                (persistCard.equals(cardShortId, ignoreCase = true) || persistCardNum == raw.cardNumber.toString()) &&
                    persistDevice == raw.deviceNumber.toString()
                )

            val isRouted = pcmNode == activeHalHdmi || pcmNode == activeHalOut || matchesPersistHal

            AlsaHdmiNode(
                pcmNodeName = pcmNode,
                cardNumber = raw.cardNumber,
                deviceNumber = raw.deviceNumber,
                cardId = cardShortId,
                cardDriverDescription = cardDesc,
                deviceTitle = raw.deviceTitle,
                monitorName = eldInfo.monitorName,
                eldConnected = eldInfo.connected,
                eldMaxChannels = if (eldInfo.connected) eldInfo.maxChannels else if (raw.deviceTitle.contains("HDMI", true)) 8 else 2,
                eldSupportedCodecs = eldInfo.codecs,
                isAmdGpuHdmi = isAmd,
                isIgnoredIntelHdmiBug = isIntelBug,
                isCurrentlyRoutedInHal = isRouted,
            )
        }.sortedWith(
            compareByDescending<AlsaHdmiNode> { it.isCurrentlyRoutedInHal }
                .thenByDescending { it.eldConnected }
                .thenByDescending { it.isAmdGpuHdmi }
                .thenByDescending { it.deviceTitle.contains("HDMI", ignoreCase = true) }
        )
    }

    private fun readEldForCardAndDevice(cardNumber: Int, deviceNumber: Int): String {
        val cardDir = File("/proc/asound/card$cardNumber")
        val directFiles = runCatching {
            cardDir.listFiles { _, name -> name.startsWith("eld") }
                ?.sortedBy { it.name }
                ?.mapNotNull { f -> runCatching { f.readText() }.getOrNull() }
                ?: emptyList()
        }.getOrDefault(emptyList())

        if (directFiles.isNotEmpty()) {
            // Mapeia tipicamente dev 3->eld#0, dev 7->eld#1, dev 8->eld#2, dev 9->eld#3
            val preferredIdx = when (deviceNumber) {
                3 -> 0
                7 -> 1
                8 -> 2
                9 -> 3
                else -> 0
            }
            return directFiles.getOrNull(preferredIdx)
                ?: directFiles.firstOrNull { it.contains("monitor_present\t\t1") || it.contains("monitor_present      1") }
                ?: directFiles.joinToString("\n")
        }

        // Fallback via shell privilegiado se disponível
        val probe = cachedSuPath
        return if (probe != null) {
            runPrivilegedCommand("cat /proc/asound/card$cardNumber/eld* 2>/dev/null").stdout
        } else {
            ""
        }
    }

    private fun scanDevSndFallback(): List<RawPcmEntry> {
        val sndDir = File("/dev/snd")
        val entries = runCatching {
            sndDir.list()?.filter { it.startsWith("pcmC") && it.endsWith("p") }?.mapNotNull { name ->
                val match = Regex("""pcmC(\d+)D(\d+)p""").matchEntire(name) ?: return@mapNotNull null
                val c = match.groupValues[1].toInt()
                val d = match.groupValues[2].toInt()
                val title = if (d in listOf(3, 7, 8, 9, 10)) "HDMI / DisplayPort (Dev $d)" else "ALSA Playback (Dev $d)"
                RawPcmEntry(c, d, title)
            } ?: emptyList()
        }.getOrDefault(emptyList())
        return entries.sortedWith(compareBy({ it.cardNumber }, { it.deviceNumber }))
    }

    /**
     * Aplica a ativação completa nos DOIS HALs do LineageOS 21 x86_64:
     * 1. `audio.hdmi.x86` (`persist.audio.hdmi.card`, `persist.audio.hdmi.card_num`, `persist.audio.hdmi.device`, `persist.audio.hdmi.multichannel=true`)
     * 2. `audio.primary.x86` (`hal.audio.primary.hdmi=1`, `hal.audio.out.hdmi=pcmCXDYp`, `hal.audio.out=pcmCXDYp`)
     * 3. Mixer ALSA (`IEC958` + `alsa_iecset audio off` quando em Bitstream + `Playback Channel Map`)
     * 4. Configurações globais Android 14 (`encoded_surround_output=2` + todos os codecs 2.0..Atmos/TrueHD/DTS-HD)
     * 5. Reinício limpo do HAL de áudio (`vendor.audio-hal` + `audioserver`).
     */
    suspend fun activateGpuHdmiFullFormats(
        packageName: String,
        node: AlsaHdmiNode,
        bitDepth: HalPcmBitDepth,
        enabledEncodingIdsCsv: String,
        enableMultichannelLpcm: Boolean = true,
        restartAudioServer: Boolean = true,
    ): Boolean = withContext(Dispatchers.IO) {
        val safePcm = node.pcmNodeName.replace(Regex("[^a-zA-Z0-9_]"), "")
        val safeCardId = node.cardId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        val c = node.cardNumber
        val d = node.deviceNumber

        val bringupCmd =
            "alsa_amixer -c $c set IEC958 on; alsa_amixer -c $c set 'IEC958',0 on; alsa_amixer -c $c set 'IEC958',1 on; alsa_amixer -c $c set 'IEC958',2 on; alsa_amixer -c $c set 'IEC958',3 on"

        val script = buildString {
            // 1. Auto-concede permissão WRITE_SECURE_SETTINGS para o próprio app
            appendLine("pm grant $packageName android.permission.WRITE_SECURE_SETTINGS 2>/dev/null || true")

            // 2. Configura o HAL Multicanal HDMI (`audio.hdmi.x86` -> tinyaudio_hw.c — PERSISTENTE NO DISCO!)
            appendLine("setprop persist.audio.hdmi.card $safeCardId")
            appendLine("setprop persist.audio.hdmi.card_num $c")
            appendLine("setprop persist.audio.hdmi.device $d")
            appendLine("setprop persist.audio.hdmi.multichannel ${if (enableMultichannelLpcm) "true" else "false"}")

            // 3. Configura o HAL Primário (`audio.primary.x86` -> audio_hw.c) para apontar para a MESMA porta HDMI da AMD Radeon
            appendLine("setprop hal.audio.primary.hdmi 1")
            appendLine("setprop hal.audio.out.hdmi $safePcm")
            appendLine("setprop hal.audio.out $safePcm")
            appendLine("setprop hal.audio.out.speaker $safePcm")
            appendLine("setprop hal.audio.out.hdmi.format ${bitDepth.propValue}")
            appendLine("setprop hal.audio.out.hdmi.command \"$bringupCmd\"")
            appendLine("setprop audio.safemedia.bypass true")

            // 4. Destrava TODOS os switches digitais IEC958 da GPU AMD Radeon (HDMI 0, 1, 2, 3, 4)
            appendLine("for idx in 0 1 2 3 4 5; do alsa_amixer -c $c set 'IEC958',\$idx on 2>/dev/null || true; done")
            appendLine("alsa_amixer -c $c set IEC958 on 2>/dev/null || true")
            appendLine("alsa_amixer -c $c set 'IEC958 Default PCM' on 2>/dev/null || true")
            appendLine("alsa_amixer -c $c set Master 100% unmute 2>/dev/null || true")
            appendLine("alsa_amixer -c $c set PCM 100% unmute 2>/dev/null || true")
            appendLine("alsa_ctl store 2>/dev/null || true")

            // 5. Libera globalmente todos os formatos 2.0, 2.1, 5.1, 7.1, Dolby Atmos, TrueHD e DTS-HD no Android 14
            appendLine("settings put global encoded_surround_output 2")
            appendLine("settings put global encoded_surround_output_enabled_formats \"$enabledEncodingIdsCsv\"")
            appendLine("settings put global surround_sound_supported 1 2>/dev/null || true")

            // 6. Reinicia tanto o processo HAL HIDL 7.1 quanto o audioserver para recarregar a placa AMD na hora!
            if (restartAudioServer) {
                appendLine("stop vendor.audio-hal 2>/dev/null || stop audio-hal-2-0 2>/dev/null || true")
                appendLine("killall -9 android.hardware.audio.service 2>/dev/null || true")
                appendLine("start vendor.audio-hal 2>/dev/null || start audio-hal-2-0 2>/dev/null || true")
                appendLine("killall audioserver 2>/dev/null || (stop audioserver && start audioserver) || true")
            }
            appendLine("echo AUDIOSELECTOR_OK")
        }

        val res = runPrivilegedCommand(script)
        lastCommandLog = buildString {
            appendLine("ExitCode=${res.exitCode}")
            if (res.stdout.isNotBlank()) appendLine("STDOUT: ${res.stdout.trim()}")
            if (res.stderr.isNotBlank()) appendLine("STDERR: ${res.stderr.trim()}")
        }.trim()

        res.exitCode == 0 || res.stdout.contains("AUDIOSELECTOR_OK")
    }

    fun checkIec958Unmuted(cardNumber: Int): Boolean {
        val direct = execProcessArgs(listOf("sh", "-c", "alsa_amixer -c $cardNumber get IEC958 2>/dev/null"), 3).stdout
        if (direct.contains("[on]", ignoreCase = true)) return true
        if (cachedSuPath != null) {
            val priv = runPrivilegedCommand("alsa_amixer -c $cardNumber get IEC958 2>/dev/null").stdout
            return priv.contains("[on]", ignoreCase = true)
        }
        return false
    }

    fun detectGpuDriver(cardsRaw: String): String {
        val ueventText = runCatching {
            listOf(
                File("/sys/class/drm/card0/device/uevent"),
                File("/sys/class/drm/card1/device/uevent")
            ).filter { it.canRead() }.joinToString("\n") { it.readText() }
        }.getOrDefault("")

        return when {
            ueventText.contains("DRIVER=amdgpu") || cardsRaw.contains("HDA-ATI", true) ->
                "AMD Radeon / Ryzen (amdgpu + HDA ATI HDMI)"
            ueventText.contains("DRIVER=radeon") ->
                "AMD Radeon Legacy (radeon HDMI)"
            ueventText.contains("DRIVER=i915") ->
                "Intel Graphics (i915 HDA/SOF HDMI)"
            ueventText.contains("DRIVER=xe") ->
                "Intel Arc / Xe (xe HDMI)"
            ueventText.contains("DRIVER=nouveau") || ueventText.contains("nvidia") || cardsRaw.contains("NVidia", true) ->
                "NVIDIA GeForce (HDA NVidia HDMI)"
            else -> {
                val egl = readSystemProperty("ro.hardware.egl", "")
                val vulkan = readSystemProperty("ro.hardware.vulkan", "")
                if (vulkan.contains("radeon") || vulkan.contains("amd")) {
                    "AMD Radeon (MESA RADV / $vulkan)"
                } else {
                    listOf(egl, vulkan).filter { it.isNotBlank() }.joinToString(" / ")
                        .ifEmpty { "MESA 3D 26.0.3 x86_64" }
                }
            }
        }
    }

    fun detectCodecStack(): Pair<Boolean, Boolean> {
        val vendorCodecs = runCatching { File("/vendor/etc/media_codecs.xml").takeIf { it.canRead() }?.readText() }.getOrNull() ?: ""
        val sysCodecs = runCatching { File("/system/etc/media_codecs.xml").takeIf { it.canRead() }?.readText() }.getOrNull() ?: ""
        val combined = "$vendorCodecs\n$sysCodecs"
        val ffmpegPixelFmt = readSystemProperty("persist.ffmpeg-codec2.pixel_format", "")

        val hasFfmpegC2 = combined.contains("ffmpeg_c2", ignoreCase = true) || ffmpegPixelFmt.isNotBlank()
        val hasOmx = combined.contains("omx", ignoreCase = true) ||
            File("/vendor/etc/media_codecs_ffmpeg.xml").exists() ||
            readSystemProperty("media.sf.omx-plugin", "").isNotBlank()
        return Pair(hasFfmpegC2, hasOmx)
    }

    data class ShellResult(val exitCode: Int, val stdout: String, val stderr: String)

    /**
     * Executa um script como root (`su`) ou pela ponte ADB local (`127.0.0.1:5555`).
     * Usado pelo [HalOverlayInstaller] (bind-mount do HAL, chcon, ctl.restart) e
     * pelos testes de diagnóstico.
     */
    fun execPrivileged(script: String, timeoutSec: Long = 20L): ShellResult =
        runPrivilegedCommand(script.trimIndent(), timeoutSec)

    /**
     * `true` quando ha um caminho privilegiado validado nesta sessao (`su` OU a
     * Ponte ADB local). Antes disso retornava `false` para a Ponte ADB, o que
     * fazia o cartao do HAL v4 achar que nunca havia root.
     */
    fun hasCachedRoot(): Boolean =
        cachedSuPath != null || cachedBackend == RootAccessBackend.LOCAL_ADB_ROOT

    /** Backend privilegiado ja validado (ou `UNPRIVILEGED`). */
    fun cachedPrivilegeBackend(): RootAccessBackend = cachedBackend ?: RootAccessBackend.UNPRIVILEGED

    private fun runPrivilegedCommand(script: String, timeoutSec: Long = 12L): ShellResult {
        val currentSu = cachedSuPath
        if (currentSu != null) {
            return if (currentSu.endsWith(":0")) {
                val bin = currentSu.removeSuffix(":0")
                execProcessArgs(listOf(bin, "0", "sh", "-c", script), timeoutSec = timeoutSec)
            } else {
                execProcessWithStdin(listOf(currentSu), "$script\nexit\n", timeoutSec = timeoutSec)
            }
        }

        // Ponte ADB já validada nesta sessão: vai direto nela (evita re-sondar su).
        if (cachedBackend == RootAccessBackend.LOCAL_ADB_ROOT) {
            return tryLocalLoopbackAdb(script, timeoutSec)
        }

        // Re-sonda todos os binários su
        val probe = probePrivilegeBackend(hasWriteSecurePerm = false)
        if (probe.backend == RootAccessBackend.SU_BINARY && probe.suPath != null) {
            return if (probe.suPath.endsWith(":0")) {
                val bin = probe.suPath.removeSuffix(":0")
                execProcessArgs(listOf(bin, "0", "sh", "-c", script), timeoutSec = timeoutSec)
            } else {
                execProcessWithStdin(listOf(probe.suPath), "$script\nexit\n", timeoutSec = timeoutSec)
            }
        }

        if (probe.backend == RootAccessBackend.LOCAL_ADB_ROOT) {
            return tryLocalLoopbackAdb(script, timeoutSec)
        }

        return ShellResult(-1, "", probe.detail)
    }

    /**
     * Usa o cliente `/system/bin/adb` nativo do LineageOS 21 x86_64 para conectar em `127.0.0.1:5555`
     * quando o usuário ativa "Depuração USB / Rede" nas Opções do Desenvolvedor.
     */
    private fun tryLocalLoopbackAdb(remoteCommand: String, timeoutSec: Long = 20L): ShellResult {
        val adbBin = listOf("/system/bin/adb", "/system/xbin/adb", "adb")
            .firstOrNull { !it.startsWith("/") || File(it).exists() } ?: return ShellResult(-1, "", "adb bin ausente")

        val tcpPort = readSystemProperty("service.adb.tcp.port", "5555").takeIf { it != "0" && it != "-1" } ?: "5555"
        val target = "127.0.0.1:$tcpPort"

        execProcessArgs(listOf(adbBin, "connect", target), timeoutSec = 4)
        execProcessArgs(listOf(adbBin, "-s", target, "root"), timeoutSec = 4)
        execProcessArgs(listOf(adbBin, "connect", target), timeoutSec = 4)
        // O comando remoto pode ser um script longo (bind-mount + poll do HAL):
        // respeitamos o timeout pedido pelo chamador em vez dos 10s fixos antigos.
        return execProcessArgs(listOf(adbBin, "-s", target, "shell", remoteCommand), timeoutSec = timeoutSec)
    }

    private fun execProcessWithStdin(cmd: List<String>, stdinScript: String, timeoutSec: Long): ShellResult {
        return runCatching {
            val process = ProcessBuilder(cmd).start()
            process.outputStream.bufferedWriter().use { writer ->
                writer.write(stdinScript)
                writer.flush()
            }
            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return ShellResult(-2, "", "Timeout aguardando autorização Root (${cmd.first()})")
            }
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            ShellResult(process.exitValue(), out, err)
        }.getOrElse {
            ShellResult(-1, "", it.message ?: "Erro ao iniciar ${cmd.first()}")
        }
    }

    private fun execProcessArgs(cmd: List<String>, timeoutSec: Long): ShellResult {
        return runCatching {
            val process = ProcessBuilder(cmd).start()
            process.outputStream.close()
            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return ShellResult(-2, "", "Timeout executando ${cmd.first()}")
            }
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            ShellResult(process.exitValue(), out, err)
        }.getOrElse {
            ShellResult(-1, "", it.message ?: "Falha em ${cmd.first()}")
        }
    }

    companion object {
        data class CardMeta(val cardNumber: Int, val shortId: String, val description: String)
        data class RawPcmEntry(val cardNumber: Int, val deviceNumber: Int, val deviceTitle: String)
        data class ParsedEld(val connected: Boolean, val monitorName: String?, val maxChannels: Int, val codecs: List<String>)

        /**
         * Faz parse detalhado de `/proc/asound/cards`, capturando ID curto e driver completo (ex: `HDA-ATI - HDA ATI HDMI` ou `HD-Audio Generic`).
         */
        fun parseAsoundCardsDetailed(cardsContent: String): Map<Int, CardMeta> {
            val map = mutableMapOf<Int, CardMeta>()
            val regex = Regex("""^\s*(\d+)\s*\[([^\]]+)]\s*:\s*(.+)$""", RegexOption.MULTILINE)
            regex.findAll(cardsContent).forEach { match ->
                val index = match.groupValues[1].toIntOrNull() ?: return@forEach
                val id = match.groupValues[2].trim()
                val desc = match.groupValues[3].trim()
                map[index] = CardMeta(index, id, desc)
            }
            return map
        }

        fun parseAsoundCards(cardsContent: String): Map<Int, String> =
            parseAsoundCardsDetailed(cardsContent).mapValues { it.value.shortId }

        /**
         * Faz parse de `/proc/asound/pcm` filtrando dispositivos `playback`.
         */
        fun parseAsoundPcmPlaybackNodes(pcmContent: String): List<RawPcmEntry> {
            return pcmContent.lineSequence()
                .filter { it.contains("playback", ignoreCase = true) }
                .mapNotNull { line ->
                    val parts = line.split(":")
                    if (parts.size < 2) return@mapNotNull null
                    val nums = parts[0].trim().split("-")
                    if (nums.size != 2) return@mapNotNull null
                    val card = nums[0].toIntOrNull() ?: return@mapNotNull null
                    val dev = nums[1].toIntOrNull() ?: return@mapNotNull null
                    val title = parts[1].trim()
                    RawPcmEntry(card, dev, title)
                }
                .toList()
        }

        /**
         * Faz parse dos arquivos `/proc/asound/cardX/eld#Y.Z` de GPUs AMD (`amdgpu`), Intel e NVIDIA.
         */
        fun parseEldInformation(eldContent: String): ParsedEld {
            if (eldContent.isBlank()) {
                return ParsedEld(connected = false, monitorName = null, maxChannels = 2, codecs = emptyList())
            }
            val monitorPresent = eldContent.contains(Regex("""monitor_present\s+1"""))
            val eldValid = eldContent.contains(Regex("""eld_valid\s+1"""))
            val monitorName = Regex("""monitor_name\s+(.+)""")
                .find(eldContent)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

            var maxCh = 2
            val codecs = linkedSetOf<String>()
            eldContent.lineSequence().forEach { line ->
                if (line.contains("coding_type", ignoreCase = true) || line.trim().startsWith("sad")) {
                    Regex("""max_channels\s+(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()?.let { ch ->
                        if (ch > maxCh) maxCh = ch
                    }
                    listOf("LPCM", "AC-3", "E-AC-3", "TrueHD", "DTS", "DTS-HD", "AAC").forEach { codec ->
                        if (line.contains(codec, ignoreCase = true)) codecs.add(codec)
                    }
                }
            }
            return ParsedEld(
                connected = monitorPresent && eldValid,
                monitorName = monitorName,
                maxChannels = maxCh,
                codecs = codecs.toList(),
            )
        }
    }
}
