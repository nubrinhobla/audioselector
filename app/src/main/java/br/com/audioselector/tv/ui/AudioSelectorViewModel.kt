package br.com.audioselector.tv.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.AudioFormatStatus
import br.com.audioselector.tv.domain.model.AudioOutputSink
import br.com.audioselector.tv.domain.model.CodecStackMode
import br.com.audioselector.tv.domain.model.HalOverlayStatus
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import br.com.audioselector.tv.domain.model.NexusPlayer14Diagnostics
import br.com.audioselector.tv.domain.model.PassthroughPolicy
import br.com.audioselector.tv.domain.model.SpeakerChannel
import br.com.audioselector.tv.domain.model.SurroundFormatSpec
import br.com.audioselector.tv.domain.repository.TvAudioEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AudioDashboardUiState(
    val diagnostics: NexusPlayer14Diagnostics? = null,
    val sinks: List<AudioOutputSink> = emptyList(),
    val policy: PassthroughPolicy = PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS,
    val codecStackMode: CodecStackMode = CodecStackMode.HYBRID_AUTO,
    val selectedBitDepth: HalPcmBitDepth = HalPcmBitDepth.S16_LE,
    val formatStatuses: List<AudioFormatStatus> = emptyList(),
    val hasSecurePermission: Boolean = false,
    val activeTestingChannel: SpeakerChannel? = null,
    val isApplyingRootFix: Boolean = false,
    val statusBannerMessage: String? = null,
    val halOverlayStatus: HalOverlayStatus = HalOverlayStatus.NOT_INSTALLED,
    val isInstallingHal: Boolean = false,
    val halOverlayLog: String? = null,
)

class AudioSelectorViewModel(
    private val engine: TvAudioEngine,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AudioDashboardUiState())
    val uiState: StateFlow<AudioDashboardUiState> = _uiState.asStateFlow()

    init {
        refreshSystemAudioState()
    }

    fun refreshSystemAudioState() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(statusBannerMessage = "Escaneando /proc/asound (GPU AMD Radeon), portas HDMI e privilégios Root/ADB...")
            }
            val snapshot = withContext(ioDispatcher) {
                val diag = engine.getNexusPlayerDiagnostics()
                val currentPolicy = engine.getCurrentPolicy()
                val sinks = engine.getConnectedSinks()
                val statuses = engine.getFormatStatuses(currentPolicy)
                val hasPerm = engine.hasWriteSecureSettingsPermission()
                val codecMode = engine.getSelectedCodecStackMode()
                val bitDepth = HalPcmBitDepth.entries.find { it.propValue == diag.propHalAudioHdmiFormat }
                    ?: HalPcmBitDepth.S16_LE
                val halStatus = engine.getHalOverlayStatus()
                RefreshSnapshot(diag, sinks, currentPolicy, codecMode, bitDepth, statuses, hasPerm, halStatus)
            }

            _uiState.update {
                it.copy(
                    diagnostics = snapshot.diag,
                    sinks = snapshot.sinks,
                    policy = snapshot.policy,
                    codecStackMode = snapshot.codecMode,
                    selectedBitDepth = snapshot.bitDepth,
                    formatStatuses = snapshot.statuses,
                    hasSecurePermission = snapshot.hasPerm,
                    halOverlayStatus = snapshot.halStatus,
                    halOverlayLog = snapshot.halStatus.lastLogTail.takeIf { it.isNotBlank() },
                    statusBannerMessage = "Escaneamento concluído: ${snapshot.diag.alsaHdmiNodes.size} saídas ALSA detectadas • ${snapshot.diag.suDiagnosticDetail}"
                )
            }
        }
    }

    /**
     * Ação 1-Clique calibrada para Placa AMD Radeon no Nexus Player 14:
     * Prioriza o pino HDMI da GPU AMD conectado via ELD (`eldConnected = true`),
     * configura AMBOS os HALs (`persist.audio.hdmi.*` + `hal.audio.out.hdmi`),
     * destrava `IEC958` e libera todos os 12 formatos (2.0 a Dolby Atmos/TrueHD/DTS-HD)!
     */
    fun activateAllSourceFormats() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isApplyingRootFix = true,
                    statusBannerMessage = "Ativando HDMI da Placa AMD Radeon (HAL Primário + HAL Multicanal + IEC958 + 12 Formatos)..."
                )
            }

            val result = withContext(ioDispatcher) {
                val diag = engine.getNexusPlayerDiagnostics()
                val preferredHdmiNode = diag.alsaHdmiNodes.firstOrNull { it.eldConnected && it.isAmdGpuHdmi }
                    ?: diag.alsaHdmiNodes.firstOrNull { it.eldConnected }
                    ?: diag.alsaHdmiNodes.firstOrNull { it.isAmdGpuHdmi }
                    ?: diag.alsaHdmiNodes.firstOrNull { it.deviceTitle.contains("HDMI", ignoreCase = true) }
                    ?: diag.alsaHdmiNodes.firstOrNull()

                val rootSuccess = if (preferredHdmiNode != null) {
                    engine.routeGpuAlsaHdmiNode(
                        node = preferredHdmiNode,
                        bitDepth = _uiState.value.selectedBitDepth,
                        restartAudioServer = true,
                    )
                } else {
                    false
                }

                val globalApplied = engine.enableAllSourceFormats()
                val updatedDiag = engine.getNexusPlayerDiagnostics()
                val updatedPolicy = engine.getCurrentPolicy()
                val statuses = engine.getFormatStatuses(updatedPolicy)
                Triple(rootSuccess || globalApplied, preferredHdmiNode, RefreshSnapshot(
                    updatedDiag,
                    engine.getConnectedSinks(),
                    updatedPolicy,
                    engine.getSelectedCodecStackMode(),
                    _uiState.value.selectedBitDepth,
                    statuses,
                    engine.hasWriteSecureSettingsPermission(),
                    engine.getHalOverlayStatus(),
                ))
            }

            val (ok, node, snap) = result
            val halNote = when (snap.halStatus.stage) {
                br.com.audioselector.tv.domain.model.HalOverlayStage.HAL_LOADED ->
                    " HAL v4 ATIVO (8 canais + IEC61937)."
                br.com.audioselector.tv.domain.model.HalOverlayStage.BIND_MOUNTED ->
                    " Bind-mount do HAL v4 aplicado."
                else ->
                    " HAL v4 pendente: ${snap.halStatus.detail}"
            }
            val msg = if (ok && snap.diag.hasRootAccess) {
                "SUCESSO! Placa AMD '${node?.pcmNodeName ?: "HDMI"}' (${node?.cardId} dev ${node?.deviceNumber}) ativada em persist.audio.hdmi + hal.audio.out.hdmi + IEC958 ON + Todos os formatos liberados!"
            } else if (ok) {
                "Formatos globais Android 14 ativados! Para fixar o pino ALSA ${node?.pcmNodeName ?: "HDMI"} da AMD Radeon, ative 'Depuração por Rede (ADB)' ou 'Acesso Root -> Apps' nas Opções do Desenvolvedor."
            } else {
                "Atenção: ${snap.diag.suDiagnosticDetail} — Abra 'Opções do Desenvolvedor' (botão no topo) e ligue 'Depuração por Rede / Acesso Root'."
            }
            val msgWithHal = msg + halNote

            _uiState.update {
                it.copy(
                    isApplyingRootFix = false,
                    diagnostics = snap.diag,
                    sinks = snap.sinks,
                    policy = snap.policy,
                    formatStatuses = snap.statuses,
                    hasSecurePermission = snap.hasPerm,
                    halOverlayStatus = snap.halStatus,
                    halOverlayLog = snap.halStatus.lastLogTail.takeIf { it.isNotBlank() }
                        ?: it.halOverlayLog,
                    statusBannerMessage = msgWithHal,
                )
            }
        }
    }

    fun selectAlsaGpuNode(node: AlsaHdmiNode) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isApplyingRootFix = true,
                    statusBannerMessage = "Roteando saída AMD/ALSA /dev/snd/${node.pcmNodeName} (Card=${node.cardId}, Dev=${node.deviceNumber}) e reiniciando HAL..."
                )
            }
            val (ok, updatedDiag, statuses) = withContext(ioDispatcher) {
                val applied = engine.routeGpuAlsaHdmiNode(
                    node = node,
                    bitDepth = _uiState.value.selectedBitDepth,
                    restartAudioServer = true,
                )
                val d = engine.getNexusPlayerDiagnostics()
                val p = engine.getCurrentPolicy()
                Triple(applied, d, engine.getFormatStatuses(p))
            }

            _uiState.update {
                it.copy(
                    isApplyingRootFix = false,
                    diagnostics = updatedDiag,
                    policy = engine.getCurrentPolicy(),
                    formatStatuses = statuses,
                    statusBannerMessage = if (ok) {
                        "ATIVO: /dev/snd/${node.pcmNodeName} (${node.monitorName ?: node.deviceTitle}) gravado em persist.audio.hdmi.card=${node.cardId}, device=${node.deviceNumber}, multichannel=true!"
                    } else {
                        "Não foi possível gravar via Root/ADB (${updatedDiag.suDiagnosticDetail}). Ligue 'Depuração por Rede' nas Opções do Desenvolvedor e clique novamente!"
                    }
                )
            }
        }
    }

    fun selectBitDepth(bitDepth: HalPcmBitDepth) {
        _uiState.update {
            it.copy(
                selectedBitDepth = bitDepth,
                statusBannerMessage = "Bit-Depth selecionado: ${bitDepth.labelPtBr}. Clique na porta HDMI da sua AMD Radeon para aplicar."
            )
        }
    }

    fun selectCodecStackMode(mode: CodecStackMode) {
        engine.setCodecStackMode(mode)
        _uiState.update {
            it.copy(
                codecStackMode = mode,
                statusBannerMessage = "Modo de áudio ajustado: ${mode.titlePtBr}"
            )
        }
    }

    fun togglePersistOnBoot() {
        val current = _uiState.value.diagnostics?.persistOnBootEnabled ?: true
        val next = !current
        engine.setPersistOnBoot(next)
        refreshSystemAudioState()
    }

    fun selectPolicy(policy: PassthroughPolicy) {
        viewModelScope.launch {
            val (appliedGlobally, statuses) = withContext(ioDispatcher) {
                val ok = engine.applyPolicy(policy)
                ok to engine.getFormatStatuses(policy)
            }
            _uiState.update {
                it.copy(
                    policy = policy,
                    formatStatuses = statuses,
                    statusBannerMessage = if (appliedGlobally) {
                        "Política '${policy.titlePtBr}' gravada no Settings.Global do Nexus Player 14!"
                    } else {
                        "Política '${policy.titlePtBr}' selecionada (aguardando permissão Root/ADB para gravação global)."
                    }
                )
            }
        }
    }

    fun toggleFormat(spec: SurroundFormatSpec) {
        viewModelScope.launch {
            val current = _uiState.value.formatStatuses.find { it.spec == spec }?.enabledInSystem ?: false
            val targetState = !current
            val (updatedPolicy, statuses) = withContext(ioDispatcher) {
                engine.setFormatEnabled(spec, targetState)
                val p = engine.getCurrentPolicy()
                p to engine.getFormatStatuses(p)
            }
            _uiState.update {
                it.copy(
                    policy = updatedPolicy,
                    formatStatuses = statuses,
                    statusBannerMessage = "${spec.displayName} (${spec.channelBadge}): ${if (targetState) "ATIVADO" else "DESATIVADO"}"
                )
            }
        }
    }

    /**
     * Instala o HAL v4 (bind-mount do `libaudio_hal_np14.so` + política 7.0)
     * sobre o HAL estéreo do vendor. É a única etapa capaz de fazer o Android TV
     * reportar 5.1/7.1 e liberar AC-3/E-AC-3/DTS na saída HDMI da AMD.
     */
    fun installHalOverlay() {
        if (_uiState.value.isInstallingHal) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInstallingHal = true,
                    statusBannerMessage = "Copiando HAL v4 (x86 + x86_64) para /data/vendor/audio, aplicando SELinux, bind-mount em /vendor e reiniciando vendor.audio-hal...",
                )
            }

            val (result, status) = withContext(ioDispatcher) {
                val diag = engine.getNexusPlayerDiagnostics()
                val node = diag.alsaHdmiNodes.firstOrNull { it.eldConnected && it.isAmdGpuHdmi }
                    ?: diag.alsaHdmiNodes.firstOrNull { it.eldConnected }
                    ?: diag.alsaHdmiNodes.firstOrNull { it.isAmdGpuHdmi }
                    ?: diag.alsaHdmiNodes.firstOrNull()
                val res = engine.installHalOverlay(node)
                res to engine.getHalOverlayStatus()
            }

            _uiState.update {
                it.copy(
                    isInstallingHal = false,
                    halOverlayStatus = status,
                    halOverlayLog = result.logLines.joinToString("\n").take(3000),
                    statusBannerMessage = result.messagePtBr,
                    formatStatuses = engine.getFormatStatuses(it.policy),
                )
            }
        }
    }

    /** Remove o bind-mount e devolve o HAL + política originais do vendor. */
    fun uninstallHalOverlay() {
        if (_uiState.value.isInstallingHal) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInstallingHal = true,
                    statusBannerMessage = "Removendo bind-mounts de /vendor e religando o HAL original...",
                )
            }
            val (result, status) = withContext(ioDispatcher) {
                val res = engine.uninstallHalOverlay()
                res to engine.getHalOverlayStatus()
            }
            _uiState.update {
                it.copy(
                    isInstallingHal = false,
                    halOverlayStatus = status,
                    halOverlayLog = result.logLines.joinToString("\n").take(2000),
                    statusBannerMessage = result.messagePtBr,
                )
            }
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

    private data class RefreshSnapshot(
        val diag: NexusPlayer14Diagnostics,
        val sinks: List<AudioOutputSink>,
        val policy: PassthroughPolicy,
        val codecMode: CodecStackMode,
        val bitDepth: HalPcmBitDepth,
        val statuses: List<AudioFormatStatus>,
        val hasPerm: Boolean,
        val halStatus: HalOverlayStatus,
    )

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
