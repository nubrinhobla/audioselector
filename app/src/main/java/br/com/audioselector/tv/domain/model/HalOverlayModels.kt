package br.com.audioselector.tv.domain.model

/**
 * Resultado de uma tentativa de instalação/remoção do overlay do HAL v4.
 * Mantido separado de [HalOverlayStatus] para que a UI consiga narrar cada
 * etapa do processo privilegiado (cópia, SELinux, bind-mount, reload do HAL).
 */
data class HalOverlayResult(
    val success: Boolean,
    val stage: HalOverlayStage,
    val logLines: List<String>,
    val halLoaded: Boolean,
    val rolledBack: Boolean,
    val messagePtBr: String,
)

/** Formatos que o HAL v4 consegue entregar na saída HDMI da GPU. */
data class HalCapabilityReport(
    val maxLpcmChannels: Int,
    val pcmSampleRatesHz: List<Int>,
    val bitstreamFormats: List<String>,
    val supportsIec61937: Boolean,
    val supportsHbr192k: Boolean,
)
