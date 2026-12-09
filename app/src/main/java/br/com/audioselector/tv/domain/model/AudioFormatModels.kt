package br.com.audioselector.tv.domain.model

/**
 * Representa todos os layouts de canais e codecs bitstream/surround suportados pelo Android TV (API 29+).
 */
enum class SurroundFormatSpec(
    val id: String,
    val displayName: String,
    val channelBadge: String,
    val androidEncoding: Int,
    val channelCount: Int,
    val requiresEarCOrHdmi21: Boolean,
    val descriptionPtBr: String,
) {
    PCM_2_0(
        id = "pcm_2_0",
        displayName = "PCM Linear Estéreo",
        channelBadge = "2.0",
        androidEncoding = 2, // AudioFormat.ENCODING_PCM_16BIT
        channelCount = 2,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Áudio digital descomprimido em 2 canais (Esquerda e Direita). Compatível com 100% das TVs e Soundbars."
    ),
    PCM_2_1(
        id = "pcm_2_1",
        displayName = "PCM Multicanal + Subwoofer",
        channelBadge = "2.1",
        androidEncoding = 2, // AudioFormat.ENCODING_PCM_16BIT
        channelCount = 3,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Estéreo frontal dedicado com canal LFE (Subwoofer) isolado para graves profundos."
    ),
    PCM_5_1(
        id = "pcm_5_1",
        displayName = "LPCM Multicanal 5.1",
        channelBadge = "5.1",
        androidEncoding = 2, // AudioFormat.ENCODING_PCM_16BIT
        channelCount = 6,
        requiresEarCOrHdmi21 = true,
        descriptionPtBr = "6 canais PCM sem compressão (FL, FR, C, LFE, SL, SR). Exige HDMI direto no Receiver ou HDMI eARC."
    ),
    PCM_7_1(
        id = "pcm_7_1",
        displayName = "LPCM Multicanal 7.1",
        channelBadge = "7.1",
        androidEncoding = 2, // AudioFormat.ENCODING_PCM_16BIT
        channelCount = 8,
        requiresEarCOrHdmi21 = true,
        descriptionPtBr = "8 canais PCM sem perdas adicionando Surround Traseiro Esquerdo/Direito (BL, BR) via eARC/HDMI."
    ),
    DOLBY_DIGITAL_5_1(
        id = "ac3_5_1",
        displayName = "Dolby Digital (AC-3)",
        channelBadge = "5.1",
        androidEncoding = 5, // AudioFormat.ENCODING_AC3
        channelCount = 6,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Bitstream surround clássico 5.1 (até 640 kbps). Passa por HDMI ARC comum e cabo óptico SPDIF."
    ),
    DOLBY_DIGITAL_PLUS(
        id = "eac3_7_1",
        displayName = "Dolby Digital Plus (E-AC-3)",
        channelBadge = "5.1 / 7.1",
        androidEncoding = 6, // AudioFormat.ENCODING_E_AC3
        channelCount = 8,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Padrão principal dos apps de streaming (Netflix, Prime Video, Disney+, Max) via HDMI ARC/eARC."
    ),
    DOLBY_ATMOS_DDP(
        id = "eac3_joc_atmos",
        displayName = "Dolby Atmos (E-AC-3 JOC)",
        channelBadge = "Atmos",
        androidEncoding = 18, // AudioFormat.ENCODING_E_AC3_JOC
        channelCount = 10,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Áudio espacial baseado em objetos sobre Dolby Digital Plus. Compatível com apps de streaming via ARC/eARC."
    ),
    DOLBY_TRUEHD_ATMOS(
        id = "dolby_truehd_atmos",
        displayName = "Dolby TrueHD / Atmos Lossless",
        channelBadge = "7.1.4 Atmos",
        androidEncoding = 14, // AudioFormat.ENCODING_DOLBY_TRUEHD
        channelCount = 12,
        requiresEarCOrHdmi21 = true,
        descriptionPtBr = "Áudio espacial sem perdas (Blu-ray Remux / Plex / Kodi). Exige HDMI direto ou HDMI eARC de alta banda."
    ),
    DOLBY_MAT_ATMOS(
        id = "dolby_mat",
        displayName = "Dolby MAT 2.0/2.1 (Atmos PCM)",
        channelBadge = "MAT Atmos",
        androidEncoding = 24, // AudioFormat.ENCODING_DOLBY_MAT
        channelCount = 12,
        requiresEarCOrHdmi21 = true,
        descriptionPtBr = "Metadados Atmos encapsulados em PCM multicanal para baixa latência em Android TV e jogos."
    ),
    DTS_5_1(
        id = "dts_5_1",
        displayName = "DTS Digital Surround",
        channelBadge = "5.1",
        androidEncoding = 7, // AudioFormat.ENCODING_DTS
        channelCount = 6,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Bitstream DTS 5.1 tradicional (até 1.5 Mbps) compatível com HDMI ARC, eARC e óptico."
    ),
    DTS_HD_MA(
        id = "dts_hd_7_1",
        displayName = "DTS-HD Master Audio / DTS:X",
        channelBadge = "7.1 / DTS:X",
        androidEncoding = 8, // AudioFormat.ENCODING_DTS_HD
        channelCount = 8,
        requiresEarCOrHdmi21 = true,
        descriptionPtBr = "Áudio multicanal sem perdas 7.1 e suporte à camada espacial baseada em objetos DTS:X via HDMI/eARC."
    ),
    AAC_MULTICHANNEL(
        id = "aac_lc_5_1",
        displayName = "AAC Multicanal (LC / HE-AAC)",
        channelBadge = "2.0 / 5.1",
        androidEncoding = 10, // AudioFormat.ENCODING_AAC_LC
        channelCount = 6,
        requiresEarCOrHdmi21 = false,
        descriptionPtBr = "Áudio multicanal AAC usado em transmissões ISDB-Tb (TV Digital Brasileira), YouTube 5.1 e MP4."
    );
}

/**
 * Política global de ativação de áudio surround/passthrough do Android TV.
 */
enum class PassthroughPolicy(
    val id: String,
    val titlePtBr: String,
    val subtitlePtBr: String,
    val globalSettingValue: Int,
) {
    AUTO_HDMI_EDID(
        id = "auto",
        titlePtBr = "Automático (EDID HDMI/eARC)",
        subtitlePtBr = "Ativa automaticamente todos os formatos reportados pela TV, Soundbar ou Receiver via HDMI.",
        globalSettingValue = 0,
    ),
    FORCE_ALL_SOURCE_FORMATS(
        id = "force_all",
        titlePtBr = "Forçar Todos os Formatos da Fonte (Passthrough Total)",
        subtitlePtBr = "Libera todos os codecs (2.0, 2.1, 5.1, 7.1, Dolby Atmos, TrueHD, DTS-HD) mesmo quando o EDID da TV oculta suporte.",
        globalSettingValue = 2,
    ),
    MANUAL_SELECTION(
        id = "manual",
        titlePtBr = "Seleção Manual por Formato",
        subtitlePtBr = "Permite ativar ou bloquear individualmente cada formato/codec disponível na fonte.",
        globalSettingValue = 3,
    ),
    STEREO_PCM_ONLY(
        id = "never",
        titlePtBr = "Apenas Estéreo 2.0 (Downmix Seguro)",
        subtitlePtBr = "Desativa bitstream e converte qualquer fonte 5.1/7.1/Atmos para PCM 2.0.",
        globalSettingValue = 1,
    );
}

/**
 * Estado consolidado de um formato de áudio no sistema.
 */
data class AudioFormatStatus(
    val spec: SurroundFormatSpec,
    val reportedByHdmiSink: Boolean,
    val enabledInSystem: Boolean,
    val directPlaybackSupported: Boolean,
) {
    val effectiveActive: Boolean
        get() = enabledInSystem && (reportedByHdmiSink || directPlaybackSupported)
}

/**
 * Dispositivo de saída de áudio conectado ao Android TV.
 */
data class AudioOutputSink(
    val deviceId: Int,
    val name: String,
    val connectionType: String,
    val maxChannels: Int,
    val sampleRatesHz: List<Int>,
    val supportedEncodings: Set<Int>,
    val isActiveOutput: Boolean,
)

/**
 * Canais individuais para teste acústico de caixas/canais (2.0 até 7.1.4 Atmos).
 */
enum class SpeakerChannel(
    val id: String,
    val labelPtBr: String,
    val shortCode: String,
    val layoutGroup: String,
    val testFrequencyHz: Double,
) {
    FRONT_LEFT("fl", "Frontal Esquerdo", "FL", "2.0", 440.0),
    FRONT_RIGHT("fr", "Frontal Direito", "FR", "2.0", 523.25),
    LOW_FREQUENCY("lfe", "Subwoofer (LFE)", "SUB", "2.1", 65.0),
    FRONT_CENTER("fc", "Central (Diálogos)", "C", "5.1", 493.88),
    SIDE_LEFT("sl", "Surround Esquerdo", "SL", "5.1", 392.0),
    SIDE_RIGHT("sr", "Surround Direito", "SR", "5.1", 392.0),
    BACK_LEFT("bl", "Traseiro Esquerdo", "BL", "7.1", 349.23),
    BACK_RIGHT("br", "Traseiro Direito", "BR", "7.1", 349.23),
    TOP_FRONT_LEFT("tfl", "Altura Frontal Esq. (Atmos)", "TFL", "Atmos", 659.25),
    TOP_FRONT_RIGHT("tfr", "Altura Frontal Dir. (Atmos)", "TFR", "Atmos", 698.46),
    TOP_BACK_LEFT("tbl", "Altura Traseiro Esq. (Atmos)", "TBL", "Atmos", 587.33),
    TOP_BACK_RIGHT("tbr", "Altura Traseiro Dir. (Atmos)", "TBR", "Atmos", 622.25);
}
