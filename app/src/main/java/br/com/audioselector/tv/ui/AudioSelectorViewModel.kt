package br.com.audioselector.tv.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.AudioFormatStatus
import br.com.audioselector.tv.domain.model.AudioOutputSink
import br.com.audioselector.tv.domain.model.CodecStackMode
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import br.com.audioselector.tv.domain.model.NexusPlayer14Diagnostics
import br.com.audioselector.tv.domain.model.PassthroughPolicy
import br.com.audioselector.tv.domain.model.SpeakerChannel
import br.com.audioselector.tv.domain.model.SurroundFormatSpec
import br.com.audioselector.tv.domain.repository.TvAudioEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AudioDashboardUiState(
    val diagnostics: NexusPlayer14Diagnostics? = null,
    val sinks: List<AudioOutputSink> = emptyList(),
    val policy: PassthroughPolicy = PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS,
    val codecStackMode: CodecStackMode = CodecStackMode.PASSTHROUGH_FIRST,
    val selectedBitDepth: HalPcmBitDepth = HalPcmBitDepth.S16_LE,
    val formatStatuses: List<AudioFormatStatus> = emptyList(),
    val hasSecurePermission: Boolean = false,
    val activeTestingChannel: SpeakerChannel? = null,
    val isApplyingRootFix: Boolean = false,
    val statusBannerMessage: String? = null,
)

class AudioSelectorViewModel(
    private val engine: TvAudioEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AudioDashboardUiState())
    val uiState: StateFlow<AudioDashboardUiState> = _uiState.asStateFlow()

    init {
        refreshSystemAudioState()
    }

    fun refreshSystemAudioState() {
        val diag = engine.getNexusPlayerDiagnostics()
        val currentPolicy = engine.getCurrentPolicy()
        val sinks = engine.getConnectedSinks()
        val statuses = engine.getFormatStatuses(currentPolicy)
        val hasPerm = engine.hasWriteSecureSettingsPermission()
        val codecMode = engine.getSelectedCodecStackMode()
        val bitDepth = HalPcmBitDepth.entries.find { it.propValue == diag.propHalAudioHdmiFormat }
            ?: HalPcmBitDepth.S16_LE

        _uiState.update {
            it.copy(
                diagnostics = diag,
                sinks = sinks,
                policy = currentPolicy,
                codecStackMode = codecMode,
                selectedBitDepth = bitDepth,
                formatStatuses = statuses,
                hasSecurePermission = hasPerm,
            )
        }
    }

    /**
     * Ação 1-Clique do Nexus Player 14:
     * Escolhe automaticamente o nó HDMI conectado na GPU (`eldConnected = true`),
     * contorna o bloqueio IntelHDMI do `audio_hw.c`, destrava o switch ALSA `IEC958`
     * e ativa todos os formatos 2.0, 2.1, 5.1, 7.1, Dolby Atmos, TrueHD e DTS-HD via Root!
     */
    fun activateAllSourceFormats() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isApplyingRootFix = true,
                    statusBannerMessage = "Aplicando roteamento ALSA HDMI (Root) + IEC958 + Todos os Formatos no Nexus Player 14..."
                )
            }

            val diag = engine.getNexusPlayerDiagnostics()
            val preferredHdmiNode = diag.alsaHdmiNodes.firstOrNull { it.eldConnected }
                ?: diag.alsaHdmiNodes.firstOrNull { it.deviceTitle.contains("HDMI", ignoreCase = true) }
                ?: diag.alsaHdmiNodes.firstOrNull()

            val rootSuccess = if (diag.hasRootAccess && preferredHdmiNode != null) {
                engine.routeGpuAlsaHdmiNode(
                    node = preferredHdmiNode,
                    bitDepth = _uiState.value.selectedBitDepth,
                    restartAudioServer = true,
                )
            } else {
                engine.enableAllSourceFormats()
            }

            engine.enableAllSourceFormats()
            val updatedDiag = engine.getNexusPlayerDiagnostics()
            val updatedPolicy = engine.getCurrentPolicy()
            val statuses = engine.getFormatStatuses(updatedPolicy)

            val message = if (rootSuccess && diag.hasRootAccess) {
                "ROOT ATIVO: Placa GPU '${preferredHdmiNode?.pcmNodeName ?: "HDMI"}' fixada no HAL x86 + IEC958 ligado + 12 Formatos (2.0 a Dolby Atmos/TrueHD/DTS-HD) liberados!"
            } else if (rootSuccess) {
                "Todos os formatos da fonte (2.0 a Dolby Atmos) ativados nas configurações globais do Android 14!"
            } else {
                "Perfil salvo! Conceda acesso Superusuário (su) quando solicitado pelo LineageOS 21."
            }

            _uiState.update {
                it.copy(
                    isApplyingRootFix = false,
                    diagnostics = updatedDiag,
                    policy = updatedPolicy,
                    formatStatuses = statuses,
                    statusBannerMessage = message,
                )
            }
        }
    }

    fun selectAlsaGpuNode(node: AlsaHdmiNode) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isApplyingRootFix = true,
                    statusBannerMessage = "Fixando saída ALSA ${node.pcmNodeName} (${node.deviceTitle}) via Root e reiniciando audioserver..."
                )
            }
            val ok = engine.routeGpuAlsaHdmiNode(
                node = node,
                bitDepth = _uiState.value.selectedBitDepth,
                restartAudioServer = true,
            )
            val updatedDiag = engine.getNexusPlayerDiagnostics()
            val updatedPolicy = engine.getCurrentPolicy()
            val statuses = engine.getFormatStatuses(updatedPolicy)

            _uiState.update {
                it.copy(
                    isApplyingRootFix = false,
                    diagnostics = updatedDiag,
                    policy = updatedPolicy,
                    formatStatuses = statuses,
                    statusBannerMessage = if (ok) {
                        "Saída HDMI da GPU alterada para ${node.pcmNodeName} (${node.monitorName ?: node.deviceTitle}) com IEC958 Bitstream ativo!"
                    } else {
                        "Falha ao executar comando su para ${node.pcmNodeName}. Verifique a permissão Root no Nexus Player 14."
                    }
                )
            }
        }
    }

    fun selectBitDepth(bitDepth: HalPcmBitDepth) {
        _uiState.update {
            it.copy(
                selectedBitDepth = bitDepth,
                statusBannerMessage = "Formato PCM do HAL x86 definido para: ${bitDepth.labelPtBr}. Clique na porta HDMI da GPU para reaplicar."
            )
        }
    }

    fun selectCodecStackMode(mode: CodecStackMode) {
        engine.setCodecStackMode(mode)
        _uiState.update {
            it.copy(
                codecStackMode = mode,
                statusBannerMessage = "Pilha C2 FFmpeg / OMX BRTDTV ajustada para: ${mode.titlePtBr}"
            )
        }
    }

    fun togglePersistOnBoot() {
        val current = _uiState.value.diagnostics?.persistOnBootEnabled ?: true
        val next = !current
        engine.setPersistOnBoot(next)
        val updatedDiag = engine.getNexusPlayerDiagnostics()
        _uiState.update {
            it.copy(
                diagnostics = updatedDiag,
                statusBannerMessage = if (next) {
                    "Auto-ativação no Boot ATIVADA: hal.audio.out.hdmi e IEC958 serão restaurados sempre que ligar o PC."
                } else {
                    "Auto-ativação no Boot DESATIVADA."
                }
            )
        }
    }

    fun selectPolicy(policy: PassthroughPolicy) {
        val appliedGlobally = engine.applyPolicy(policy)
        val statuses = engine.getFormatStatuses(policy)

        val message = if (appliedGlobally) {
            "Modo '${policy.titlePtBr}' gravado no Settings.Global do Nexus Player 14."
        } else {
            "Modo '${policy.titlePtBr}' selecionado."
        }

        _uiState.update {
            it.copy(
                policy = policy,
                formatStatuses = statuses,
                statusBannerMessage = message,
            )
        }
    }

    fun toggleFormat(spec: SurroundFormatSpec) {
        val current = _uiState.value.formatStatuses.find { it.spec == spec }?.enabledInSystem ?: false
        val targetState = !current
        engine.setFormatEnabled(spec, targetState)
        val updatedPolicy = engine.getCurrentPolicy()
        val statuses = engine.getFormatStatuses(updatedPolicy)

        _uiState.update {
            it.copy(
                policy = updatedPolicy,
                formatStatuses = statuses,
                statusBannerMessage = "${spec.displayName} (${spec.channelBadge}): ${if (targetState) "ATIVADO" else "DESATIVADO"}"
            )
        }
    }

    fun runChannelToneTest(channel: SpeakerChannel) {
        if (_uiState.value.activeTestingChannel != null) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeTestingChannel = channel,
                    statusBannerMessage = "Emitindo sinal 48kHz no canal ${channel.labelPtBr} (${channel.testFrequencyHz.toInt()} Hz)..."
                )
            }
            engine.playChannelTestTone(channel)
            _uiState.update {
                it.copy(
                    activeTestingChannel = null,
                    statusBannerMessage = "Teste concluído no canal ${channel.labelPtBr} (${channel.shortCode})."
                )
            }
        }
    }

    companion object {
        fun provideFactory(engine: TvAudioEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AudioSelectorViewModel(engine) as T
                }
            }
    }
}
