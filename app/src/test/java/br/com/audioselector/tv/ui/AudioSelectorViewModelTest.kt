package br.com.audioselector.tv.ui

import br.com.audioselector.tv.data.RootX86AudioController
import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.AudioFormatStatus
import br.com.audioselector.tv.domain.model.AudioOutputSink
import br.com.audioselector.tv.domain.model.CodecStackMode
import br.com.audioselector.tv.domain.model.HalOverlayResult
import br.com.audioselector.tv.domain.model.HalOverlayStage
import br.com.audioselector.tv.domain.model.HalOverlayStatus
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import br.com.audioselector.tv.domain.model.NexusPlayer14Diagnostics
import br.com.audioselector.tv.domain.model.PassthroughPolicy
import br.com.audioselector.tv.domain.model.RootAccessBackend
import br.com.audioselector.tv.domain.model.SpeakerChannel
import br.com.audioselector.tv.domain.model.SurroundFormatSpec
import br.com.audioselector.tv.domain.repository.TvAudioEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioSelectorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `activateAllSourceFormats prioriza porta HDMI conectada da placa AMD Radeon e libera todos os 12 formatos`() = runTest {
        val fakeEngine = FakeNexusPlayer14AudioEngine()
        val viewModel = AudioSelectorViewModel(fakeEngine, ioDispatcher = testDispatcher)
        advanceUntilIdle()

        viewModel.activateAllSourceFormats()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS, state.policy)
        assertEquals(SurroundFormatSpec.entries.size, state.formatStatuses.count { it.enabledInSystem })
        assertEquals("pcmC1D7p", fakeEngine.routedAlsaNode)
    }

    @Test
    fun `parsers detalhados de proc_asound detectam placa AMD HDA-ATI e HD-Audio Generic sem precisar de su`() {
        val cardsSample = """
             0 [Generic_1      ]: HDA-Intel - HD-Audio Generic
                                  HD-Audio Generic at 0xfc988000 irq 91
             1 [HDMI           ]: HDA-ATI - HDA ATI HDMI
                                  HDA ATI HDMI at 0xfc960000 irq 92
        """.trimIndent()

        val pcmSample = """
            00-00: ALC897 Analog : ALC897 Analog : playback 1 : capture 1
            01-03: HDMI 0 : HDMI 0 : playback 1
            01-07: HDMI 1 : LG TV eARC : playback 1
            01-08: HDMI 2 : HDMI 2 : playback 1
        """.trimIndent()

        val eldSample = """
            monitor_present      1
            eld_valid            1
            monitor_name         LG TV SSCR2
            sad0_coding_type     [0x1] LPCM
            sad0_max_channels    8
            sad1_coding_type     [0xa] E-AC-3
            sad2_coding_type     [0xc] TrueHD
            sad3_coding_type     [0xb] DTS-HD
        """.trimIndent()

        val cards = RootX86AudioController.parseAsoundCardsDetailed(cardsSample)
        val pcms = RootX86AudioController.parseAsoundPcmPlaybackNodes(pcmSample)
        val eld = RootX86AudioController.parseEldInformation(eldSample)

        assertEquals("HDMI", cards[1]?.shortId)
        assertTrue(cards[1]?.description?.contains("HDA ATI HDMI") == true)
        assertEquals(4, pcms.size)
        assertEquals(1, pcms[2].cardNumber)
        assertEquals(7, pcms[2].deviceNumber)
        assertTrue(eld.connected)
        assertEquals("LG TV SSCR2", eld.monitorName)
        assertEquals(8, eld.maxChannels)
        assertTrue(eld.codecs.containsAll(listOf("LPCM", "E-AC-3", "TrueHD", "DTS-HD")))
    }

    @Test
    fun `runChannelToneTest deve disparar teste acustico no canal selecionado`() = runTest {
        val fakeEngine = FakeNexusPlayer14AudioEngine()
        val viewModel = AudioSelectorViewModel(fakeEngine, ioDispatcher = testDispatcher)
        advanceUntilIdle()

        viewModel.runChannelToneTest(SpeakerChannel.LOW_FREQUENCY)
        advanceUntilIdle()

        assertTrue(fakeEngine.testedChannels.contains(SpeakerChannel.LOW_FREQUENCY))
    }

    @Test
    fun `installHalOverlay monta o HAL v4 e atualiza o estagio para HAL_LOADED`() = runTest {
        val fakeEngine = FakeNexusPlayer14AudioEngine()
        val viewModel = AudioSelectorViewModel(fakeEngine, ioDispatcher = testDispatcher)
        advanceUntilIdle()

        assertEquals(HalOverlayStage.NOT_INSTALLED, viewModel.uiState.value.halOverlayStatus.stage)

        viewModel.installHalOverlay()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, fakeEngine.halInstallCount)
        assertEquals(HalOverlayStage.HAL_LOADED, state.halOverlayStatus.stage)
        assertTrue(state.halOverlayStatus.isLibraryMounted)
        assertTrue(state.halOverlayStatus.isPolicyMounted)
        assertTrue(state.halOverlayLog.orEmpty().contains("NP14_HAL_LOADED_OK"))
        assertEquals(false, state.isInstallingHal)
    }

    @Test
    fun `uninstallHalOverlay volta o estagio para NOT_INSTALLED e restaura o HAL original`() = runTest {
        val fakeEngine = FakeNexusPlayer14AudioEngine()
        val viewModel = AudioSelectorViewModel(fakeEngine, ioDispatcher = testDispatcher)
        advanceUntilIdle()

        viewModel.installHalOverlay()
        advanceUntilIdle()
        viewModel.uninstallHalOverlay()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, fakeEngine.halUninstallCount)
        assertEquals(HalOverlayStage.NOT_INSTALLED, state.halOverlayStatus.stage)
    }

    private class FakeNexusPlayer14AudioEngine : TvAudioEngine {
        private var currentPolicy = PassthroughPolicy.AUTO_HDMI_EDID
        private var codecStack = CodecStackMode.HYBRID_AUTO
        private var persistBoot = true
        private val manualEnabled = mutableSetOf(SurroundFormatSpec.PCM_2_0.id)
        var routedAlsaNode: String? = null
        val testedChannels = mutableListOf<SpeakerChannel>()
        var halInstallCount = 0
        var halUninstallCount = 0
        private var halStatus: HalOverlayStatus = HalOverlayStatus.NOT_INSTALLED

        override fun getNexusPlayerDiagnostics(): NexusPlayer14Diagnostics {
            return NexusPlayer14Diagnostics(
                rootBackend = RootAccessBackend.LOCAL_ADB_ROOT,
                hasRootAccess = true,
                suDiagnosticDetail = "Ponte ADB Local ativa em 127.0.0.1:5555 (uid=0)",
                kernelVersion = "6.12.30-x86_64",
                buildFingerprint = "LineageOS 21.0-20250618-UNOFFICIAL-x86_64_tv",
                gpuDriver = "AMD Radeon / Ryzen (amdgpu + HDA ATI HDMI)",
                audioHalPrimary = "x86",
                propHalAudioOut = routedAlsaNode ?: "pcmC0D0p",
                propHalAudioOutHdmi = routedAlsaNode ?: "",
                propPersistHdmiCard = if (routedAlsaNode != null) "HDMI" else "",
                propPersistHdmiDevice = if (routedAlsaNode != null) "7" else "",
                propPersistHdmiMultichannel = routedAlsaNode != null,
                propHalAudioPrimaryHdmi = routedAlsaNode != null,
                propHalAudioHdmiFormat = 0,
                ffmpegC2Detected = true,
                brtdtvOmxDetected = true,
                iec958Unmuted = routedAlsaNode != null,
                persistOnBootEnabled = persistBoot,
                rawAsoundCardsSummary = "0 [Generic_1]: HDA-Intel | 1 [HDMI]: HDA-ATI - HDA ATI HDMI",
                alsaHdmiNodes = listOf(
                    AlsaHdmiNode(
                        pcmNodeName = "pcmC1D3p",
                        cardNumber = 1,
                        deviceNumber = 3,
                        cardId = "HDMI",
                        cardDriverDescription = "HDA-ATI - HDA ATI HDMI",
                        deviceTitle = "HDMI 0",
                        monitorName = null,
                        eldConnected = false,
                        eldMaxChannels = 8,
                        eldSupportedCodecs = emptyList(),
                        isAmdGpuHdmi = true,
                        isIgnoredIntelHdmiBug = false,
                        isCurrentlyRoutedInHal = routedAlsaNode == "pcmC1D3p",
                    ),
                    AlsaHdmiNode(
                        pcmNodeName = "pcmC1D7p",
                        cardNumber = 1,
                        deviceNumber = 7,
                        cardId = "HDMI",
                        cardDriverDescription = "HDA-ATI - HDA ATI HDMI",
                        deviceTitle = "HDMI 1",
                        monitorName = "LG TV eARC",
                        eldConnected = true,
                        eldMaxChannels = 8,
                        eldSupportedCodecs = listOf("LPCM", "AC-3", "E-AC-3", "TrueHD", "DTS-HD"),
                        isAmdGpuHdmi = true,
                        isIgnoredIntelHdmiBug = false,
                        isCurrentlyRoutedInHal = routedAlsaNode == "pcmC1D7p",
                    )
                ),
                lastExecutionLog = "AUDIOSELECTOR_OK",
            )
        }

        override fun getSelectedCodecStackMode(): CodecStackMode = codecStack
        override fun setCodecStackMode(mode: CodecStackMode) {
            codecStack = mode
        }

        override fun setPersistOnBoot(enabled: Boolean) {
            persistBoot = enabled
        }

        override fun getConnectedSinks(): List<AudioOutputSink> = listOf(
            AudioOutputSink(
                deviceId = 1,
                name = "HDMI Placa de Vídeo AMD (x86_64)",
                connectionType = "HDMI eARC (Alta Banda)",
                maxChannels = 8,
                sampleRatesHz = listOf(48000, 96000, 192000),
                supportedEncodings = setOf(2, 5, 6, 14, 18),
                isActiveOutput = true,
            )
        )

        override fun getCurrentPolicy(): PassthroughPolicy = currentPolicy

        override fun getFormatStatuses(policy: PassthroughPolicy): List<AudioFormatStatus> {
            return SurroundFormatSpec.entries.map { spec ->
                val enabled = when (policy) {
                    PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS -> true
                    PassthroughPolicy.STEREO_PCM_ONLY -> spec == SurroundFormatSpec.PCM_2_0
                    PassthroughPolicy.MANUAL_SELECTION -> manualEnabled.contains(spec.id)
                    PassthroughPolicy.AUTO_HDMI_EDID -> spec.channelCount <= 6
                }
                AudioFormatStatus(
                    spec = spec,
                    reportedByHdmiSink = spec.channelCount <= 8,
                    enabledInSystem = enabled,
                    directPlaybackSupported = true,
                )
            }
        }

        override fun hasWriteSecureSettingsPermission(): Boolean = true

        override fun applyPolicy(policy: PassthroughPolicy): Boolean {
            currentPolicy = policy
            return true
        }

        override fun setFormatEnabled(spec: SurroundFormatSpec, enabled: Boolean): Boolean {
            currentPolicy = PassthroughPolicy.MANUAL_SELECTION
            if (enabled) manualEnabled.add(spec.id) else manualEnabled.remove(spec.id)
            manualEnabled.add(SurroundFormatSpec.PCM_2_0.id)
            return true
        }

        override fun enableAllSourceFormats(): Boolean {
            currentPolicy = PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS
            manualEnabled.addAll(SurroundFormatSpec.entries.map { it.id })
            return true
        }

        override suspend fun routeGpuAlsaHdmiNode(
            node: AlsaHdmiNode,
            bitDepth: HalPcmBitDepth,
            restartAudioServer: Boolean,
        ): Boolean {
            routedAlsaNode = node.pcmNodeName
            return true
        }

        override suspend fun installHalOverlay(node: AlsaHdmiNode?): HalOverlayResult {
            halInstallCount++
            routedAlsaNode = node?.pcmNodeName ?: routedAlsaNode
            halStatus = HalOverlayStatus(
                stage = HalOverlayStage.HAL_LOADED,
                libraryBindMounts = listOf(
                    "/data/vendor/audio/libaudio_hal_np14.so /vendor/lib/hw/audio.primary.x86.so ext4 rw 0 0",
                    "/data/vendor/audio/libaudio_hal_np14_64.so /vendor/lib64/hw/audio.primary.x86.so ext4 rw 0 0",
                ),
                policyBindMount = "/data/vendor/audio/audio_policy_configuration_np14.xml " +
                    "/vendor/etc/audio_policy_configuration.xml ext4 rw 0 0",
                stagedLibraries = listOf("libaudio_hal_np14.so", "libaudio_hal_np14_64.so"),
                halDumpSignature = "AudioSelector NP14 HAL (8ch LPCM + IEC61937)",
                surroundFormatsReported = listOf("AUDIO_FORMAT_AC3", "AUDIO_FORMAT_E_AC3", "AUDIO_FORMAT_DTS"),
                selinuxContexts = "u:object_r:vendor_hal_file:s0 libaudio_hal_np14.so",
                detail = "HAL v4 confirmado pelo AudioFlinger.",
            )
            return HalOverlayResult(
                success = true,
                stage = HalOverlayStage.HAL_LOADED,
                logLines = listOf("MOUNT_PHASE=1", "NP14_MOUNTED_OK", "NP14_HAL_LOADED_OK", "DONE"),
                halLoaded = true,
                rolledBack = false,
                messagePtBr = "HAL v4 ativo: 8 canais LPCM + IEC61937.",
            )
        }

        override suspend fun uninstallHalOverlay(): HalOverlayResult {
            halUninstallCount++
            halStatus = HalOverlayStatus.NOT_INSTALLED
            return HalOverlayResult(
                success = true,
                stage = HalOverlayStage.NOT_INSTALLED,
                logLines = listOf("NP14_RESTORED_OK"),
                halLoaded = false,
                rolledBack = false,
                messagePtBr = "Overlay removido.",
            )
        }

        override fun getHalOverlayStatus(): HalOverlayStatus = halStatus

        override suspend fun playChannelTestTone(channel: SpeakerChannel, durationMs: Long) {
            testedChannels.add(channel)
        }
    }
}
