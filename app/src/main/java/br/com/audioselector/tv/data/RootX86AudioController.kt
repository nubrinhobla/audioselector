package br.com.audioselector.tv.data

import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Controlador Root (`su`) específico para o Nexus Player 14 Android TV
 * (LineageOS 21.0 x86_64 por @hmtheboy154 / BRTDTV).
 *
 * Contorna as limitações reais do `platform_hardware_libaudio` (`audio_hw.c`):
 * 1. Varre `/proc/asound/cards`, `/proc/asound/pcm` e `/proc/asound/cardX/eld#*` (EDID real da GPU Intel/AMD/NVIDIA);
 * 2. Contorna o filtro `!strstr(info->id, "IntelHDMI")` definindo explicitamente `hal.audio.out.hdmi` e `hal.audio.out`;
 * 3. Destrava os switches ALSA `IEC958`, `IEC958 Default PCM` e `Master` em todas as saídas HDMI da GPU;
 * 4. Concede `WRITE_SECURE_SETTINGS` ao próprio pacote automaticamente via `su` e reinicia `audioserver` sem rebootar o PC.
 */
class RootX86AudioController {

    fun checkSuAvailable(): Boolean {
        val result = execSuSync("id")
        return result.exitCode == 0 && result.stdout.contains("uid=0")
    }

    fun readSystemProperty(key: String, defaultValue: String = ""): String {
        val res = execShellSync("getprop $key")
        return res.stdout.trim().ifEmpty { defaultValue }
    }

    fun scanAlsaHdmiNodes(activeHalOut: String, activeHalHdmi: String): List<AlsaHdmiNode> {
        val cardsText = execSuSync("cat /proc/asound/cards 2>/dev/null").stdout
        val pcmText = execSuSync("cat /proc/asound/pcm 2>/dev/null").stdout

        val cardIdMap = parseAsoundCards(cardsText)
        val rawPcms = parseAsoundPcmPlaybackNodes(pcmText)

        return rawPcms.map { raw ->
            val cardShortId = cardIdMap[raw.cardNumber] ?: "Card${raw.cardNumber}"
            val eldDump = execSuSync("cat /proc/asound/card${raw.cardNumber}/eld* 2>/dev/null").stdout
            val eldInfo = parseEldInformation(eldDump)

            val pcmNode = "pcmC${raw.cardNumber}D${raw.deviceNumber}p"
            val isIntelBug = cardShortId.contains("IntelHDMI", ignoreCase = true) ||
                raw.deviceTitle.contains("IntelHDMI", ignoreCase = true)

            AlsaHdmiNode(
                pcmNodeName = pcmNode,
                cardNumber = raw.cardNumber,
                deviceNumber = raw.deviceNumber,
                cardId = cardShortId,
                deviceTitle = raw.deviceTitle,
                monitorName = eldInfo.monitorName,
                eldConnected = eldInfo.connected,
                eldMaxChannels = eldInfo.maxChannels,
                eldSupportedCodecs = eldInfo.codecs,
                isIgnoredIntelHdmiBug = isIntelBug,
                isCurrentlyRoutedInHal = (pcmNode == activeHalHdmi || pcmNode == activeHalOut),
            )
        }.sortedWith(
            compareByDescending<AlsaHdmiNode> { it.isCurrentlyRoutedInHal }
                .thenByDescending { it.eldConnected }
                .thenByDescending { it.deviceTitle.contains("HDMI", ignoreCase = true) }
        )
    }

    /**
     * Aplica roteamento direto na placa HDMI da GPU, destrava o bitstream IEC958 no mixer ALSA,
     * grava todas as chaves Surround/Atmos do Android 14 e reinicia o `audioserver` do LineageOS 21.
     */
    suspend fun activateGpuHdmiFullFormats(
        packageName: String,
        pcmNodeName: String,
        cardNumber: Int,
        bitDepth: HalPcmBitDepth,
        enabledEncodingIdsCsv: String,
        restartAudioServer: Boolean = true,
    ): Boolean = withContext(Dispatchers.IO) {
        val safePcm = pcmNodeName.replace(Regex("[^a-zA-Z0-9_]"), "")
        val bringupCmd =
            "alsa_amixer -c $cardNumber set IEC958 on; alsa_amixer -c $cardNumber set 'IEC958',1 on; alsa_amixer -c $cardNumber set 'IEC958',2 on"

        val script = buildString {
            // 1. Garante que o próprio app tenha WRITE_SECURE_SETTINGS sem precisar de outro PC com ADB
            appendLine("pm grant $packageName android.permission.WRITE_SECURE_SETTINGS 2>/dev/null || true")

            // 2. Configura propriedades lidas por platform_hardware_libaudio/hal/audio_hw.c (LineageOS 21 x86_64)
            appendLine("setprop hal.audio.primary.hdmi 1")
            appendLine("setprop hal.audio.out.hdmi $safePcm")
            appendLine("setprop hal.audio.out $safePcm")
            appendLine("setprop hal.audio.out.hdmi.format ${bitDepth.propValue}")
            appendLine("setprop hal.audio.out.hdmi.command \"$bringupCmd\"")
            appendLine("setprop audio.safemedia.bypass true")

            // 3. Destrava switches digitais S/PDIF & HDMI IEC958 para Bitstream (AC-3, E-AC-3 Atmos, TrueHD, DTS-HD)
            appendLine("for idx in 0 1 2 3 4; do alsa_amixer -c $cardNumber set 'IEC958',\$idx on 2>/dev/null || true; done")
            appendLine("alsa_amixer -c $cardNumber set 'IEC958 Default PCM' on 2>/dev/null || true")
            appendLine("alsa_amixer -c $cardNumber set Master 100% unmute 2>/dev/null || true")
            appendLine("alsa_amixer -c $cardNumber set PCM 100% unmute 2>/dev/null || true")
            appendLine("alsa_ctl store 2>/dev/null || true")

            // 4. Força Android 14 (API 34) a liberar todos os formatos Surround da fonte globalmente
            appendLine("settings put global encoded_surround_output 2")
            appendLine("settings put global encoded_surround_output_enabled_formats \"$enabledEncodingIdsCsv\"")
            appendLine("settings put global hdmi_control_auto_device_off_enabled 0 2>/dev/null || true")

            // 5. Limpa cache estático `cached_info[7]` do audio_hw.c reiniciando apenas o processo de áudio
            if (restartAudioServer) {
                appendLine("killall audioserver 2>/dev/null || stop audioserver && start audioserver || true")
            }
        }

        val res = execSuSync(script)
        res.exitCode == 0
    }

    fun checkIec958Unmuted(cardNumber: Int): Boolean {
        val out = execSuSync("alsa_amixer -c $cardNumber get IEC958 2>/dev/null").stdout
        return out.contains("[on]", ignoreCase = true)
    }

    fun detectGpuDriver(): String {
        val dri = execSuSync("ls -l /sys/class/drm/card*/device/driver 2>/dev/null").stdout
        return when {
            dri.contains("amdgpu") -> "AMD Radeon (amdgpu HDMI Audio)"
            dri.contains("radeon") -> "AMD Radeon Legacy (radeon HDMI)"
            dri.contains("i915") -> "Intel Graphics (i915 HDA/SOF HDMI)"
            dri.contains("xe") -> "Intel Arc / Xe (xe HDMI Audio)"
            dri.contains("nouveau") || dri.contains("nvidia") -> "NVIDIA GeForce (HDA NVidia HDMI)"
            dri.contains("virtio") -> "VirtIO GPU"
            else -> readSystemProperty("ro.hardware.egl", "MESA 3D 26.0.3 x86_64")
        }
    }

    fun detectCodecStack(): Pair<Boolean, Boolean> {
        val codecsXml = execShellSync("cat /vendor/etc/media_codecs.xml /system/etc/media_codecs.xml 2>/dev/null").stdout
        val propPlugin = readSystemProperty("media.sf.omx-plugin", "")
        val hasFfmpegC2 = codecsXml.contains("ffmpeg_c2", ignoreCase = true) ||
            execShellSync("getprop | grep -i ffmpeg").stdout.isNotBlank()
        val hasOmx = codecsXml.contains("omx", ignoreCase = true) || propPlugin.isNotBlank()
        return Pair(hasFfmpegC2, hasOmx)
    }

    data class ShellResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun execSuSync(command: String): ShellResult {
        return runCatching {
            val process = ProcessBuilder("su", "-c", command).start()
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            val code = process.waitFor()
            ShellResult(code, stdout, stderr)
        }.getOrElse {
            ShellResult(-1, "", it.message ?: "su indisponível")
        }
    }

    private fun execShellSync(command: String): ShellResult {
        return runCatching {
            val process = ProcessBuilder("sh", "-c", command).start()
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            val code = process.waitFor()
            ShellResult(code, stdout, stderr)
        }.getOrElse {
            ShellResult(-1, "", it.message ?: "erro shell")
        }
    }

    companion object {
        data class RawPcmEntry(val cardNumber: Int, val deviceNumber: Int, val deviceTitle: String)
        data class ParsedEld(val connected: Boolean, val monitorName: String?, val maxChannels: Int, val codecs: List<String>)

        /**
         * Faz parse de `/proc/asound/cards` (ex: ` 0 [PCH            ]: HDA-Intel - HDA Intel PCH`).
         */
        fun parseAsoundCards(cardsContent: String): Map<Int, String> {
            val map = mutableMapOf<Int, String>()
            val regex = Regex("""^\s*(\d+)\s*\[([^\]]+)]""", RegexOption.MULTILINE)
            regex.findAll(cardsContent).forEach { match ->
                val index = match.groupValues[1].toIntOrNull() ?: return@forEach
                val id = match.groupValues[2].trim()
                map[index] = id
            }
            return map
        }

        /**
         * Faz parse de `/proc/asound/pcm` filtrando apenas dispositivos com `playback`.
         * Formato típico do Kernel 6.x:
         * `00-03: HDMI 0 : HDMI 0 : playback 1`
         * `01-07: HDMI 1 :LG TV : playback 1`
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
         * Faz parse dos arquivos `/proc/asound/cardX/eld#Y.Z` expostos pelos drivers i915/amdgpu/nvidia no Kernel 6.1..6.12.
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
