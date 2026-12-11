package br.com.audioselector.tv.data

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.AudioFormatStatus
import br.com.audioselector.tv.domain.model.AudioOutputSink
import br.com.audioselector.tv.domain.model.CodecStackMode
import br.com.audioselector.tv.domain.model.HalOverlayResult
import br.com.audioselector.tv.domain.model.HalOverlayStatus
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import br.com.audioselector.tv.domain.model.NexusPlayer14Diagnostics
import br.com.audioselector.tv.domain.model.PassthroughPolicy
import br.com.audioselector.tv.domain.model.SpeakerChannel
import br.com.audioselector.tv.domain.model.SurroundFormatSpec
import br.com.audioselector.tv.domain.repository.TvAudioEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class AndroidTvAudioEngine(
    private val context: Context,
    private val rootController: RootX86AudioController = RootX86AudioController(),
) : TvAudioEngine {

    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val halInstaller = HalOverlayInstaller(context, rootController)

    override fun hasWriteSecureSettingsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun getNexusPlayerDiagnostics(): NexusPlayer14Diagnostics {
        val hasSecurePerm = hasWriteSecureSettingsPermission()
        val probe = rootController.probePrivilegeBackend(hasSecurePerm)
        val hasRootShell = probe.backend.canExecuteRootShell

        val kernel = System.getProperty("os.version") ?: "Linux 6.x x86_64"
        val propOut = rootController.readSystemProperty("hal.audio.out", "")
        val propHdmi = rootController.readSystemProperty("hal.audio.out.hdmi", "")
        val persistCard = rootController.readSystemProperty("persist.audio.hdmi.card", "")
        val persistCardNum = rootController.readSystemProperty("persist.audio.hdmi.card_num", "")
        val persistDev = rootController.readSystemProperty("persist.audio.hdmi.device", "")
        val persistMulti = rootController.readSystemProperty("persist.audio.hdmi.multichannel", "false")
            .equals("true", ignoreCase = true)

        val propPrimaryHdmi = rootController.readSystemProperty("hal.audio.primary.hdmi", "0") == "1" ||
            rootController.readSystemProperty("hal.audio.primary.hdmi", "false").equals("true", ignoreCase = true)
        val propFormat = rootController.readSystemProperty("hal.audio.out.hdmi.format", "0").toIntOrNull() ?: 0
        val audioHal = rootController.readSystemProperty("ro.hardware.audio.primary", "x86")
        val (hasFfmpegC2, hasOmx) = rootController.detectCodecStack()

        val cardsRaw = rootController.readProcAsoundCardsRaw()

        // AGORA SEMPRE ESCANEIA /proc/asound MESMO SEM ROOT!
        val alsaNodes = rootController.scanAlsaHdmiNodes(
            activeHalOut = propOut,
            activeHalHdmi = propHdmi,
            persistCard = persistCard,
            persistCardNum = persistCardNum,
            persistDevice = persistDev,
        )

        val activeCard = alsaNodes.firstOrNull { it.isCurrentlyRoutedInHal }?.cardNumber
            ?: alsaNodes.firstOrNull { it.isAmdGpuHdmi }?.cardNumber
            ?: alsaNodes.firstOrNull()?.cardNumber ?: 0

        val iecUnmuted = rootController.checkIec958Unmuted(activeCard)

        val cardsSummary = cardsRaw.lineSequence()
            .filter { it.contains("[") }
            .joinToString("  |  ") { it.trim() }
            .ifEmpty { "Nenhuma entrada lida em /proc/asound/cards" }

        return NexusPlayer14Diagnostics(
            rootBackend = probe.backend,
            hasRootAccess = hasRootShell,
            suDiagnosticDetail = probe.detail,
            kernelVersion = kernel,
            buildFingerprint = Build.DISPLAY ?: "LineageOS 21.0 x86_64 TV",
            gpuDriver = rootController.detectGpuDriver(cardsRaw),
            audioHalPrimary = audioHal,
            propHalAudioOut = propOut.ifEmpty { "(padrão)" },
            propHalAudioOutHdmi = propHdmi.ifEmpty { "(não fixado)" },
            propPersistHdmiCard = persistCard.ifEmpty { "(padrão)" },
            propPersistHdmiDevice = persistDev.ifEmpty { "(auto)" },
            propPersistHdmiMultichannel = persistMulti,
            propHalAudioPrimaryHdmi = propPrimaryHdmi,
            propHalAudioHdmiFormat = propFormat,
            ffmpegC2Detected = hasFfmpegC2,
            brtdtvOmxDetected = hasOmx,
            iec958Unmuted = iecUnmuted,
            persistOnBootEnabled = prefs.getBoolean(KEY_PERSIST_ON_BOOT, true),
            rawAsoundCardsSummary = cardsSummary,
            alsaHdmiNodes = alsaNodes,
            lastExecutionLog = rootController.lastCommandLog,
        )
    }

    override fun getSelectedCodecStackMode(): CodecStackMode {
        val saved = prefs.getString(KEY_CODEC_STACK_MODE, CodecStackMode.HYBRID_AUTO.id)
        return CodecStackMode.entries.find { it.id == saved } ?: CodecStackMode.HYBRID_AUTO
    }

    override fun setCodecStackMode(mode: CodecStackMode) {
        prefs.edit().putString(KEY_CODEC_STACK_MODE, mode.id).apply()
    }

    override fun setPersistOnBoot(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PERSIST_ON_BOOT, enabled).apply()
    }

    override fun getConnectedSinks(): List<AudioOutputSink> {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.map { device ->
            AudioOutputSink(
                deviceId = device.id,
                name = device.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: mapDeviceTypeLabel(device.type),
                connectionType = mapDeviceTypeLabel(device.type),
                maxChannels = device.channelCounts.maxOrNull() ?: 8,
                sampleRatesHz = device.sampleRates.sorted().ifEmpty { listOf(44100, 48000, 96000, 192000) },
                supportedEncodings = device.encodings.toSet(),
                isActiveOutput = isPreferredHdmiOrArcDevice(device.type),
            )
        }.sortedByDescending { it.isActiveOutput }
    }

    override fun getCurrentPolicy(): PassthroughPolicy {
        val savedId = prefs.getString(KEY_POLICY_ID, null)
        if (savedId != null) {
            PassthroughPolicy.entries.find { it.id == savedId }?.let { return it }
        }

        val systemMode = runCatching {
            Settings.Global.getInt(context.contentResolver, SETTING_ENCODED_SURROUND_OUTPUT, 0)
        }.getOrDefault(0)

        return PassthroughPolicy.entries.find { it.globalSettingValue == systemMode }
            ?: PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS
    }

    override fun getFormatStatuses(policy: PassthroughPolicy): List<AudioFormatStatus> {
        val sinks = getConnectedSinks()
        val allSinkEncodings = sinks.flatMap { it.supportedEncodings }.toSet()
        val maxSinkChannels = sinks.maxOfOrNull { it.maxChannels } ?: 8
        val manualOverrides = getManualEnabledSet()

        return SurroundFormatSpec.entries.map { spec ->
            val reportedByHdmi = when (spec) {
                SurroundFormatSpec.PCM_2_0 -> true
                SurroundFormatSpec.PCM_2_1 -> maxSinkChannels >= 3
                SurroundFormatSpec.PCM_5_1 -> maxSinkChannels >= 6
                SurroundFormatSpec.PCM_7_1 -> maxSinkChannels >= 8
                else -> allSinkEncodings.contains(spec.androidEncoding)
            }

            val directSupported = queryDirectPlaybackSupport(spec)

            val enabledInSystem = when (policy) {
                PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS -> true
                PassthroughPolicy.AUTO_HDMI_EDID -> reportedByHdmi || directSupported
                PassthroughPolicy.STEREO_PCM_ONLY -> spec == SurroundFormatSpec.PCM_2_0
                PassthroughPolicy.MANUAL_SELECTION -> manualOverrides.contains(spec.id)
            }

            AudioFormatStatus(
                spec = spec,
                reportedByHdmiSink = reportedByHdmi,
                enabledInSystem = enabledInSystem,
                directPlaybackSupported = directSupported,
            )
        }
    }

    override fun applyPolicy(policy: PassthroughPolicy): Boolean {
        prefs.edit().putString(KEY_POLICY_ID, policy.id).apply()

        if (policy == PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS) {
            val allIds = SurroundFormatSpec.entries.map { it.id }.toSet()
            prefs.edit().putStringSet(KEY_MANUAL_FORMATS, allIds).apply()
        }

        return writeAndroid14SurroundSettings(policy)
    }

    override fun setFormatEnabled(spec: SurroundFormatSpec, enabled: Boolean): Boolean {
        val current = getManualEnabledSet().toMutableSet()
        if (enabled) current.add(spec.id) else current.remove(spec.id)
        current.add(SurroundFormatSpec.PCM_2_0.id)

        prefs.edit()
            .putString(KEY_POLICY_ID, PassthroughPolicy.MANUAL_SELECTION.id)
            .putStringSet(KEY_MANUAL_FORMATS, current)
            .apply()

        setAndroid14SurroundFormat(spec.androidEncoding, enabled)
        return writeAndroid14SurroundSettings(PassthroughPolicy.MANUAL_SELECTION)
    }

    override fun enableAllSourceFormats(): Boolean {
        val allIds = SurroundFormatSpec.entries.map { it.id }.toSet()
        prefs.edit()
            .putString(KEY_POLICY_ID, PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS.id)
            .putStringSet(KEY_MANUAL_FORMATS, allIds)
            .apply()

        SurroundFormatSpec.entries.forEach { spec ->
            setAndroid14SurroundFormat(spec.androidEncoding, true)
        }

        return writeAndroid14SurroundSettings(PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS)
    }

    override suspend fun routeGpuAlsaHdmiNode(
        node: AlsaHdmiNode,
        bitDepth: HalPcmBitDepth,
        restartAudioServer: Boolean,
    ): Boolean {
        prefs.edit()
            .putString(KEY_SAVED_ALSA_PCM_NODE, node.pcmNodeName)
            .putInt(KEY_SAVED_ALSA_CARD, node.cardNumber)
            .putInt(KEY_SAVED_ALSA_DEV, node.deviceNumber)
            .putString(KEY_SAVED_ALSA_CARD_ID, node.cardId)
            .putInt(KEY_SAVED_ALSA_BIT_DEPTH, bitDepth.propValue)
            .putString(KEY_POLICY_ID, PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS.id)
            .apply()

        val allEncodingsCsv = SurroundFormatSpec.entries
            .map { it.androidEncoding }
            .distinct()
            .joinToString(",")

        val ok = rootController.activateGpuHdmiFullFormats(
            packageName = context.packageName,
            node = node,
            bitDepth = bitDepth,
            enabledEncodingIdsCsv = allEncodingsCsv,
            enableMultichannelLpcm = true,
            restartAudioServer = restartAudioServer,
        )

        // v4.0: instala o HAL proprio de 8 canais por bind-mount (o HAL do vendor e estereo).
        val overlay = halInstaller.install(node.pcmNodeName, restartAudioServer = restartAudioServer)
        prefs.edit()
            .putBoolean(KEY_HAL_OVERLAY_INSTALLED, overlay.success)
            .putString(KEY_HAL_OVERLAY_LAST_LOG, overlay.logLines.joinToString("\n").take(4000))
            .apply()

        // Tambem grava via ContentResolver local caso WRITE_SECURE_SETTINGS tenha acabado de ser concedida
        writeAndroid14SurroundSettings(PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS)
        return ok || overlay.success
    }

    suspend fun reapplySavedX86HdmiConfigOnBoot() {
        if (!prefs.getBoolean(KEY_PERSIST_ON_BOOT, true)) return
        val savedPcm = prefs.getString(KEY_SAVED_ALSA_PCM_NODE, null) ?: return
        val savedCard = prefs.getInt(KEY_SAVED_ALSA_CARD, 0)
        val savedDev = prefs.getInt(KEY_SAVED_ALSA_DEV, 3)
        val savedCardId = prefs.getString(KEY_SAVED_ALSA_CARD_ID, "HDMI") ?: "HDMI"
        val savedBitDepthVal = prefs.getInt(KEY_SAVED_ALSA_BIT_DEPTH, HalPcmBitDepth.S16_LE.propValue)
        val bitDepth = HalPcmBitDepth.entries.find { it.propValue == savedBitDepthVal }
            ?: HalPcmBitDepth.S16_LE

        val enabledCsv = getManualEnabledSet()
            .mapNotNull { id -> SurroundFormatSpec.entries.find { it.id == id }?.androidEncoding }
            .distinct()
            .joinToString(",")

        val savedNode = AlsaHdmiNode(
            pcmNodeName = savedPcm,
            cardNumber = savedCard,
            deviceNumber = savedDev,
            cardId = savedCardId,
            cardDriverDescription = savedCardId,
            deviceTitle = "HDMI $savedDev",
            monitorName = null,
            eldConnected = true,
            eldMaxChannels = 8,
            eldSupportedCodecs = emptyList(),
            isAmdGpuHdmi = true,
            isIgnoredIntelHdmiBug = false,
            isCurrentlyRoutedInHal = true,
        )

        rootController.activateGpuHdmiFullFormats(
            packageName = context.packageName,
            node = savedNode,
            bitDepth = bitDepth,
            enabledEncodingIdsCsv = enabledCsv,
            enableMultichannelLpcm = true,
            restartAudioServer = false,
        )

        // O /vendor e EROFS: os bind-mounts do HAL v4 somem a cada boot e precisam
        // ser reaplicados aqui antes de religar o HAL HIDL.
        if (prefs.getBoolean(KEY_HAL_OVERLAY_INSTALLED, false)) {
            val overlay = halInstaller.install(savedPcm, restartAudioServer = true)
            prefs.edit()
                .putBoolean(KEY_HAL_OVERLAY_INSTALLED, overlay.success)
                .putString(KEY_HAL_OVERLAY_LAST_LOG, overlay.logLines.joinToString("\n").take(4000))
                .apply()
        }
    }

    /**
     * Instala o HAL v4 (`libaudio_hal_np14.so`) por bind-mount sobre
     * `/vendor/lib{,64}/hw/audio.primary.x86.so` e recarrega o HAL HIDL 7.1.
     * E isto que finalmente libera 5.1/7.1 LPCM e IEC61937 (AC-3/E-AC-3/DTS)
     * para o Android TV, Kodi, ExoPlayer e o menu de formatos do sistema.
     */
    override suspend fun installHalOverlay(node: AlsaHdmiNode?): HalOverlayResult {
        val pcmNode = node?.pcmNodeName ?: prefs.getString(KEY_SAVED_ALSA_PCM_NODE, null)
        val result = halInstaller.install(pcmNode, restartAudioServer = true)
        persistHalOverlayResult(result)

        if (result.success) {
            writeAndroid14SurroundSettings(PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS)
        }
        val path = halLogFilePath
        return if (path != null) result.copy(messagePtBr = result.messagePtBr + "\nLog: " + path) else result
    }

    /** Guarda o resultado (prefs + arquivo de log facil de abrir/enviar). */
    private fun persistHalOverlayResult(result: HalOverlayResult) {
        prefs.edit()
            .putBoolean(KEY_HAL_OVERLAY_INSTALLED, result.success)
            .putString(KEY_HAL_OVERLAY_LAST_LOG, result.logLines.joinToString("\n").take(4000))
            .apply()

        runCatching {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            File(dir, "hal_v4_ultimo_log.txt").writeText(
                buildString {
                    appendLine("AudioSelector TV v4.0 — HAL v4 (${Build.MODEL})")
                    appendLine("Data: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
                    appendLine("Sucesso: ${result.success} • Estágio: ${result.stage} • HAL carregado: ${result.halLoaded} • Rollback: ${result.rolledBack}")
                    appendLine("Mensagem: ${result.messagePtBr}")
                    appendLine("--- LOG ---")
                    result.logLines.forEach { appendLine(it) }
                }
            )
        }
        halLogFilePath = runCatching {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            File(dir, "hal_v4_ultimo_log.txt").absolutePath
        }.getOrNull()
    }

    /** Caminho do ultimo log do HAL v4 (para o usuario abrir/enviar). */
    @Volatile
    var halLogFilePath: String? = null
        private set

    override suspend fun uninstallHalOverlay(): HalOverlayResult {
        val result = halInstaller.uninstall()
        persistHalOverlayResult(result)
        // Depois do persist (que grava o log): o overlay NAO deve ser reaplicado no boot.
        prefs.edit().putBoolean(KEY_HAL_OVERLAY_INSTALLED, false).apply()
        val path = halLogFilePath
        return if (path != null) result.copy(messagePtBr = result.messagePtBr + "\nLog: " + path) else result
    }

    override fun getHalOverlayStatus(): HalOverlayStatus =
        halInstaller.readStatus(withDump = rootController.hasCachedRoot())
            .copy(lastLogTail = prefs.getString(KEY_HAL_OVERLAY_LAST_LOG, "").orEmpty().take(2500))

    override suspend fun playChannelTestTone(channel: SpeakerChannel, durationMs: Long) {
        withContext(Dispatchers.IO) {
            val sampleRate = 48_000
            val channelConfig = AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            val totalChannels = 8
            val targetChannelIndex = mapSpeakerToChannelIndex(channel)

            val totalFrames = ((sampleRate * durationMs) / 1000L).toInt()
            val pcmBuffer = ShortArray(totalFrames * totalChannels)

            val angularFreq = 2.0 * PI * channel.testFrequencyHz / sampleRate
            for (frame in 0 until totalFrames) {
                val envelope = when {
                    frame < 1200 -> frame / 1200.0
                    frame > totalFrames - 1200 -> (totalFrames - frame) / 1200.0
                    else -> 1.0
                }
                val sample = (sin(frame * angularFreq) * Short.MAX_VALUE * 0.45 * envelope)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()

                pcmBuffer[frame * totalChannels + targetChannelIndex] = sample
            }

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build()

            val audioFormat = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(channelConfig)
                .build()

            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                channelConfig,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcmBuffer.size * 2)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(minBufBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrElse {
                buildStereoFallbackTrack(audioAttributes, sampleRate, totalFrames, channel)
            }

            try {
                if (track.channelCount == 8) {
                    track.write(pcmBuffer, 0, pcmBuffer.size)
                }
                track.play()
                kotlinx.coroutines.delay(durationMs + 80L)
            } finally {
                runCatching {
                    track.stop()
                    track.release()
                }
            }
        }
    }

    private fun buildStereoFallbackTrack(
        attrs: AudioAttributes,
        sampleRate: Int,
        totalFrames: Int,
        channel: SpeakerChannel,
    ): AudioTrack {
        val stereoBuffer = ShortArray(totalFrames * 2)
        val angularFreq = 2.0 * PI * channel.testFrequencyHz / sampleRate
        val leftGain = if (channel.id.endsWith("r") && channel != SpeakerChannel.FRONT_CENTER) 0.15 else 1.0
        val rightGain = if (channel.id.endsWith("l")) 0.15 else 1.0

        for (frame in 0 until totalFrames) {
            val env = when {
                frame < 1200 -> frame / 1200.0
                frame > totalFrames - 1200 -> (totalFrames - frame) / 1200.0
                else -> 1.0
            }
            val base = sin(frame * angularFreq) * Short.MAX_VALUE * 0.42 * env
            stereoBuffer[frame * 2] = (base * leftGain).toInt().toShort()
            stereoBuffer[frame * 2 + 1] = (base * rightGain).toInt().toShort()
        }

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        return AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(stereoBuffer.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
            .also { it.write(stereoBuffer, 0, stereoBuffer.size) }
    }

    private fun queryDirectPlaybackSupport(spec: SurroundFormatSpec): Boolean {
        return runCatching {
            val channelMask = when (spec.channelCount) {
                2 -> AudioFormat.CHANNEL_OUT_STEREO
                3 -> AudioFormat.CHANNEL_OUT_STEREO or AudioFormat.CHANNEL_OUT_LOW_FREQUENCY
                6 -> AudioFormat.CHANNEL_OUT_5POINT1
                else -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            }
            val format = AudioFormat.Builder()
                .setEncoding(spec.androidEncoding)
                .setSampleRate(48_000)
                .setChannelMask(channelMask)
                .build()

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build()

            AudioManager.getDirectPlaybackSupport(format, attrs) !=
                AudioManager.DIRECT_PLAYBACK_NOT_SUPPORTED
        }.getOrDefault(spec == SurroundFormatSpec.PCM_2_0)
    }

    private fun writeAndroid14SurroundSettings(policy: PassthroughPolicy): Boolean {
        if (!hasWriteSecureSettingsPermission()) return false

        val enabledEncodingsCsv = getManualEnabledSet()
            .mapNotNull { id -> SurroundFormatSpec.entries.find { it.id == id }?.androidEncoding }
            .distinct()
            .joinToString(",")

        return runCatching {
            Settings.Global.putInt(
                context.contentResolver,
                SETTING_ENCODED_SURROUND_OUTPUT,
                policy.globalSettingValue
            )
            Settings.Global.putString(
                context.contentResolver,
                SETTING_ENCODED_SURROUND_ENABLED_FORMATS,
                enabledEncodingsCsv
            )
            true
        }.getOrDefault(false)
    }

    private fun setAndroid14SurroundFormat(encoding: Int, enabled: Boolean) {
        runCatching {
            val method = AudioManager::class.java.getMethod(
                "setSurroundFormatEnabled",
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            )
            method.invoke(audioManager, encoding, enabled)
        }
    }

    private fun getManualEnabledSet(): Set<String> {
        return prefs.getStringSet(KEY_MANUAL_FORMATS, null)
            ?: SurroundFormatSpec.entries.map { it.id }.toSet()
    }

    private fun mapSpeakerToChannelIndex(channel: SpeakerChannel): Int = when (channel) {
        SpeakerChannel.FRONT_LEFT, SpeakerChannel.TOP_FRONT_LEFT -> 0
        SpeakerChannel.FRONT_RIGHT, SpeakerChannel.TOP_FRONT_RIGHT -> 1
        SpeakerChannel.FRONT_CENTER -> 2
        SpeakerChannel.LOW_FREQUENCY -> 3
        SpeakerChannel.BACK_LEFT, SpeakerChannel.TOP_BACK_LEFT -> 4
        SpeakerChannel.BACK_RIGHT, SpeakerChannel.TOP_BACK_RIGHT -> 5
        SpeakerChannel.SIDE_LEFT -> 6
        SpeakerChannel.SIDE_RIGHT -> 7
    }

    private fun isPreferredHdmiOrArcDevice(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_HDMI ||
            type == AudioDeviceInfo.TYPE_HDMI_ARC ||
            type == AudioDeviceInfo.TYPE_HDMI_EARC ||
            type == AudioDeviceInfo.TYPE_LINE_DIGITAL
    }

    private fun mapDeviceTypeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_HDMI -> "HDMI Placa de Vídeo AMD (x86_64)"
        AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI ARC"
        AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI eARC (Alta Banda)"
        AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE -> "HDMI/ALSA Line Digital"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "DAC USB"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "ALSA Primary Output (hal.audio.out)"
        else -> "Saída ALSA ($type)"
    }

    companion object {
        private const val PREFS_NAME = "audioselector_np14_x86_prefs"
        private const val KEY_POLICY_ID = "selected_policy_id"
        private const val KEY_MANUAL_FORMATS = "manual_enabled_formats"
        private const val KEY_CODEC_STACK_MODE = "codec_stack_mode"
        private const val KEY_PERSIST_ON_BOOT = "persist_alsa_hdmi_on_boot"
        private const val KEY_SAVED_ALSA_PCM_NODE = "saved_alsa_pcm_node"
        private const val KEY_SAVED_ALSA_CARD = "saved_alsa_card"
        private const val KEY_SAVED_ALSA_DEV = "saved_alsa_dev"
        private const val KEY_SAVED_ALSA_CARD_ID = "saved_alsa_card_id"
        private const val KEY_SAVED_ALSA_BIT_DEPTH = "saved_alsa_bit_depth"
        private const val KEY_HAL_OVERLAY_INSTALLED = "hal_overlay_installed"
        private const val KEY_HAL_OVERLAY_LAST_LOG = "hal_overlay_last_log"

        private const val SETTING_ENCODED_SURROUND_OUTPUT = "encoded_surround_output"
        private const val SETTING_ENCODED_SURROUND_ENABLED_FORMATS = "encoded_surround_output_enabled_formats"
    }
}
