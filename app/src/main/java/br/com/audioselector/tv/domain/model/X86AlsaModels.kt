package br.com.audioselector.tv.domain.model

/**
 * Representa o método real de privilégio encontrado no Nexus Player 14 (LineageOS 21.0 x86_64).
 */
enum class RootAccessBackend(val labelPtBr: String) {
    SU_BINARY("Binário Root Direto (su)"),
    LOCAL_ADB_ROOT("ADB Root Local (127.0.0.1:5555)"),
    WRITE_SECURE_SETTINGS("Permissão Sistema (WRITE_SECURE_SETTINGS)"),
    UNPRIVILEGED("Apenas Leitura (/proc/asound) — Ative Root nas Opções do Desenvolvedor");

    val canExecuteRootShell: Boolean
        get() = this == SU_BINARY || this == LOCAL_ADB_ROOT
}

/**
 * Nó PCM ALSA real detectado em `/proc/asound/pcm` e `/proc/asound/cards` no Kernel Linux 6.x (x86_64).
 * Em placas AMD Radeon / Ryzen Vega (`amdgpu`), os pinos HDMI/DP aparecem tipicamente como:
 * `pcmC1D3p` (HDMI 0), `pcmC1D7p` (HDMI 1), `pcmC1D8p` (HDMI 2), `pcmC1D9p` (HDMI 3),
 * com `cardId = "HDMI"` ou `"Generic"` (`HDA-ATI - HDA ATI HDMI` / `HD-Audio Generic`).
 */
data class AlsaHdmiNode(
    val pcmNodeName: String,              // ex: "pcmC1D3p", "pcmC1D7p"
    val cardNumber: Int,                  // ex: 1
    val deviceNumber: Int,                // ex: 3, 7, 8, 9
    val cardId: String,                   // ex: "HDMI", "Generic", "PCH", "NVidia"
    val cardDriverDescription: String,    // ex: "HDA-ATI - HDA ATI HDMI"
    val deviceTitle: String,              // ex: "HDMI 0", "HDMI 1"
    val monitorName: String?,             // lido de /proc/asound/cardX/eld#Y.Z
    val eldConnected: Boolean,            // monitor_present=1 e eld_valid=1 (ou Jack=on)
    val eldMaxChannels: Int,              // 2, 6 ou 8 canais
    val eldSupportedCodecs: List<String>, // ex: ["LPCM", "AC-3", "E-AC-3", "TrueHD", "DTS-HD"]
    val isAmdGpuHdmi: Boolean,            // true se HDA-ATI / HD-Audio Generic / amdgpu
    val isIgnoredIntelHdmiBug: Boolean,   // true se info->id contém "IntelHDMI"
    val isCurrentlyRoutedInHal: Boolean,  // true se ativo em hal.audio.out.hdmi OU persist.audio.hdmi.*
)

/**
 * Formato de amostra PCM aceito pelo `audio_hw.c` (`hal.audio.out.hdmi.format`).
 */
enum class HalPcmBitDepth(
    val propValue: Int,
    val labelPtBr: String,
    val descriptionPtBr: String,
) {
    S16_LE(
        propValue = 0,
        labelPtBr = "16-bit (S16_LE — Bitstream HDMI IEC61937 + Compatibilidade Total)",
        descriptionPtBr = "Padrão exigido para Bitstream AC-3, E-AC-3, Dolby Atmos, TrueHD e DTS-HD na saída HDMI da AMD Radeon."
    ),
    S32_LE(
        propValue = 1,
        labelPtBr = "32-bit (S32_LE — LPCM Alta Resolução AMD/SOF)",
        descriptionPtBr = "Alinhamento 32-bit para LPCM multicanal puro decodificado pelo FFmpeg 7.1."
    );
}

/**
 * Pilha de decodificadores do Nexus Player 14 (FFmpeg 7.1 C2 vs OMX BRTDTV).
 */
enum class CodecStackMode(
    val id: String,
    val titlePtBr: String,
    val descriptionPtBr: String,
) {
    PASSTHROUGH_FIRST(
        id = "passthrough_first",
        titlePtBr = "Prioridade Bitstream HDMI (RAW via Placa AMD Radeon)",
        descriptionPtBr = "Envia AC-3, E-AC-3, Dolby Atmos, TrueHD e DTS-HD direto pelo HDMI da placa AMD via IEC958."
    ),
    FFMPEG_MULTICHANNEL_LPCM(
        id = "ffmpeg_lpcm_71",
        titlePtBr = "Decodificação FFmpeg 7.1 C2/OMX -> LPCM Multicanal (5.1 / 7.1)",
        descriptionPtBr = "Ativa persist.audio.hdmi.multichannel=true e usa c2.ffmpeg (8ch) para entregar LPCM multicanal limpo."
    ),
    HYBRID_AUTO(
        id = "hybrid_auto",
        titlePtBr = "Híbrido Completo (Bitstream IEC958 + Multicanal LPCM AMD)",
        descriptionPtBr = "Ativa AMBOS os HALs (audio.primary.x86 + audio.hdmi.x86) para funcionar em Kodi, Stremio, SmartTube e apps nativos."
    );
}

/**
 * Diagnóstico completo e transparente do Nexus Player 14 (LineageOS 21.0 x86_64).
 */
data class NexusPlayer14Diagnostics(
    val rootBackend: RootAccessBackend,
    val hasRootAccess: Boolean,
    val suDiagnosticDetail: String,
    val kernelVersion: String,
    val buildFingerprint: String,
    val gpuDriver: String,
    val audioHalPrimary: String,
    val propHalAudioOut: String,
    val propHalAudioOutHdmi: String,
    val propPersistHdmiCard: String,
    val propPersistHdmiDevice: String,
    val propPersistHdmiMultichannel: Boolean,
    val propHalAudioPrimaryHdmi: Boolean,
    val propHalAudioHdmiFormat: Int,
    val ffmpegC2Detected: Boolean,
    val brtdtvOmxDetected: Boolean,
    val iec958Unmuted: Boolean,
    val persistOnBootEnabled: Boolean,
    val rawAsoundCardsSummary: String,
    val alsaHdmiNodes: List<AlsaHdmiNode>,
    val lastExecutionLog: String,
)

/**
 * Estágio do HAL próprio (`libaudio_hal_np14.so`) instalado por bind-mount sobre
 * `/vendor/lib{,64}/hw/audio.primary.x86.so` no Nexus Player 14.
 *
 * O `/vendor` do LineageOS 21 x86_64 é **EROFS (somente leitura)**, portanto a
 * única forma de substituir o HAL estéreo original é copiar a biblioteca para
 * `/data/vendor/audio`, aplicar o contexto SELinux correto e fazer `mount -o bind`
 * sobre o arquivo original — reaplicando o bind em cada boot.
 */
enum class HalOverlayStage(val labelPtBr: String) {
    NOT_INSTALLED("Não instalado — HAL estéreo original em uso"),
    STAGED("Bibliotecas copiadas para /data/vendor/audio"),
    BIND_MOUNTED("Bind-mount aplicado em /vendor (aguardando audioserver)"),
    HAL_LOADED("HAL v4 carregado — 8 canais LPCM + IEC61937 ativos"),
    FAILED("Falha na instalação — HAL original preservado");

    val isActive: Boolean
        get() = this == HAL_LOADED
}

/**
 * Estado real do overlay do HAL, lido de `/proc/self/mounts`, do diretório
 * `/data/vendor/audio` e do dump do AudioFlinger (quando há root/ADB).
 */
data class HalOverlayStatus(
    val stage: HalOverlayStage,
    val libraryBindMounts: List<String>,
    val policyBindMount: String?,
    val stagedLibraries: List<String>,
    val halDumpSignature: String?,
    val surroundFormatsReported: List<String>,
    val selinuxContexts: String,
    val detail: String,
    /** Houve root/ADB nesta leitura? Sem root o bind-mount do init nao e visivel. */
    val rootAvailable: Boolean = false,
    /** Ultimo log persistido da instalacao (sobrevive ao restart do app). */
    val lastLogTail: String = "",
) {
    val isLibraryMounted: Boolean
        get() = libraryBindMounts.isNotEmpty()

    val isPolicyMounted: Boolean
        get() = policyBindMount != null

    val summaryPtBr: String
        get() = when (stage) {
            HalOverlayStage.HAL_LOADED ->
                "HAL v4 ativo: ${libraryBindMounts.size} biblioteca(s) + política XML montadas"
            HalOverlayStage.BIND_MOUNTED ->
                "Bind-mount aplicado, mas o AudioFlinger ainda não confirmou a assinatura do HAL v4"
            HalOverlayStage.STAGED ->
                "Arquivos prontos em /data/vendor/audio — falta o bind-mount (root/ADB)"
            HalOverlayStage.FAILED ->
                "Instalação falhou; o HAL estéreo original continua no lugar"
            HalOverlayStage.NOT_INSTALLED ->
                if (rootAvailable) "Nenhum overlay instalado — HDMI limitado a 2.0 PCM pelo HAL original"
                else "Estado desconhecido sem root/ADB — HDMI ainda no HAL estéreo original (2.0)"
        }

    companion object {
        val NOT_INSTALLED = HalOverlayStatus(
            stage = HalOverlayStage.NOT_INSTALLED,
            libraryBindMounts = emptyList(),
            policyBindMount = null,
            stagedLibraries = emptyList(),
            halDumpSignature = null,
            surroundFormatsReported = emptyList(),
            selinuxContexts = "",
            detail = "Execute 'Instalar HAL v4' com root/ADB ativo.",
        )
    }
}
