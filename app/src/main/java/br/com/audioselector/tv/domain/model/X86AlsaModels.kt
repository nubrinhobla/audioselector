package br.com.audioselector.tv.domain.model

/**
 * Nó PCM ALSA real detectado em `/proc/asound/pcm` e `/dev/snd/pcmC*D*p` no Kernel Linux 6.x (x86_64).
 * Exemplo em GPUs Intel/AMD/NVIDIA: `pcmC0D3p`, `pcmC0D7p`, `pcmC1D3p`, `pcmC1D8p`.
 */
data class AlsaHdmiNode(
    val pcmNodeName: String,         // ex: "pcmC0D3p"
    val cardNumber: Int,             // ex: 0
    val deviceNumber: Int,           // ex: 3
    val cardId: String,              // ex: "HDMI", "PCH", "NVidia"
    val deviceTitle: String,         // ex: "HDMI 0 / DisplayPort"
    val monitorName: String?,        // lido de /proc/asound/cardX/eld#Y.Z (ex: "LG TV SSCR2" ou "AVR-X2800H")
    val eldConnected: Boolean,       // bit monitor_present=1 e eld_valid=1 no driver DRM/ALSA
    val eldMaxChannels: Int,         // máximo de canais LPCM no ELD (2, 6 ou 8)
    val eldSupportedCodecs: List<String>, // ex: ["LPCM", "AC-3", "E-AC-3", "TrueHD", "DTS-HD"]
    val isIgnoredIntelHdmiBug: Boolean,   // true quando info->id contém "IntelHDMI" (bug conhecido do audio_hw.c)
    val isCurrentlyRoutedInHal: Boolean,  // true se getprop hal.audio.out.hdmi / hal.audio.out aponta para este nó
)

/**
 * Formato de amostra PCM aceito pelo `get_format_from_prop` do `audio_hw.c` (LineageOS 21 x86_64).
 */
enum class HalPcmBitDepth(
    val propValue: Int,
    val labelPtBr: String,
    val descriptionPtBr: String,
) {
    S16_LE(
        propValue = 0, // PCM_FORMAT_S16_LE no tinyalsa
        labelPtBr = "16-bit (S16_LE — Padrão Compatível + Bitstream IEC61937)",
        descriptionPtBr = "Obrigatório para encapsulamento Bitstream HDMI (AC-3, E-AC-3 Atmos, DTS) e máxima compatibilidade."
    ),
    S32_LE(
        propValue = 1, // PCM_FORMAT_S32_LE no tinyalsa
        labelPtBr = "32-bit (S32_LE — Alta Resolução LPCM GPU/SOF)",
        descriptionPtBr = "Recomendado para GPUs AMD/Intel SOF modernas que exigem alinhamento 32-bit em LPCM multicanal."
    );
}

/**
 * Estado da pilha de decodificadores do Nexus Player 14 (FFmpeg 7.1 C2 vs OMX BRTDTV).
 */
enum class CodecStackMode(
    val id: String,
    val titlePtBr: String,
    val descriptionPtBr: String,
) {
    PASSTHROUGH_FIRST(
        id = "passthrough_first",
        titlePtBr = "Prioridade Bitstream HDMI (RAW para TV / Soundbar / Receiver)",
        descriptionPtBr = "Envia AC-3, E-AC-3, Dolby Atmos, TrueHD e DTS-HD direto pelo cabo HDMI da GPU via IEC958 sem decodificar antes."
    ),
    FFMPEG_MULTICHANNEL_LPCM(
        id = "ffmpeg_lpcm_71",
        titlePtBr = "Decodificação FFmpeg 7.1 C2/OMX -> LPCM Multicanal (8 Canais)",
        descriptionPtBr = "Usa o decoder c2.ffmpeg / OMX.ffmpeg (até 8 canais 192kHz) da ISO BRTDTV para entregar LPCM 5.1/7.1 limpo via HDMI."
    ),
    HYBRID_AUTO(
        id = "hybrid_auto",
        titlePtBr = "Híbrido Inteligente (Bitstream suportado no ELD + FFmpeg LPCM no restante)",
        descriptionPtBr = "Lê o ELD real da placa de vídeo: faz Bitstream nos codecs que sua TV/Receiver aceita e usa FFmpeg 8ch nos demais."
    );
}

/**
 * Diagnóstico completo de baixo nível do Nexus Player 14 (LineageOS 21.0 x86_64).
 */
data class NexusPlayer14Diagnostics(
    val hasRootAccess: Boolean,
    val kernelVersion: String,
    val buildFingerprint: String,
    val gpuDriver: String,
    val audioHalPrimary: String,
    val propHalAudioOut: String,
    val propHalAudioOutHdmi: String,
    val propHalAudioPrimaryHdmi: Boolean,
    val propHalAudioHdmiFormat: Int,
    val ffmpegC2Detected: Boolean,
    val brtdtvOmxDetected: Boolean,
    val iec958Unmuted: Boolean,
    val persistOnBootEnabled: Boolean,
    val alsaHdmiNodes: List<AlsaHdmiNode>,
)
