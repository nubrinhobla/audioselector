package br.com.audioselector.tv.domain.repository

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

/**
 * Contrato do motor de áudio otimizado para o Nexus Player 14 (LineageOS 21.0 x86_64).
 */
interface TvAudioEngine {
    fun getConnectedSinks(): List<AudioOutputSink>
    fun getCurrentPolicy(): PassthroughPolicy
    fun getFormatStatuses(policy: PassthroughPolicy): List<AudioFormatStatus>
    fun hasWriteSecureSettingsPermission(): Boolean

    fun getNexusPlayerDiagnostics(): NexusPlayer14Diagnostics
    fun getSelectedCodecStackMode(): CodecStackMode
    fun setCodecStackMode(mode: CodecStackMode)
    fun setPersistOnBoot(enabled: Boolean)

    fun applyPolicy(policy: PassthroughPolicy): Boolean
    fun setFormatEnabled(spec: SurroundFormatSpec, enabled: Boolean): Boolean
    fun enableAllSourceFormats(): Boolean

    /**
     * Roteia via Root (`su`) a saída de áudio ALSA da placa de vídeo (`pcmC*D*p`),
     * ativa `IEC958` para Bitstream e reinicia o `audioserver` do LineageOS 21 x86_64.
     */
    suspend fun routeGpuAlsaHdmiNode(
        node: AlsaHdmiNode,
        bitDepth: HalPcmBitDepth,
        restartAudioServer: Boolean = true,
    ): Boolean

    /**
     * Instala (via root/ADB) o HAL próprio de 8 canais sobre `/vendor`
     * (bind-mount em EROFS), reinicia `vendor.audio-hal` e confirma o carregamento.
     */
    suspend fun installHalOverlay(node: AlsaHdmiNode? = null): HalOverlayResult

    /** Remove o bind-mount e restaura o HAL/política originais do vendor. */
    suspend fun uninstallHalOverlay(): HalOverlayResult

    /** Estado atual do overlay (lido de /proc/self/mounts e do dump do AudioFlinger). */
    fun getHalOverlayStatus(): HalOverlayStatus

    suspend fun playChannelTestTone(channel: SpeakerChannel, durationMs: Long = 1400L)
}
