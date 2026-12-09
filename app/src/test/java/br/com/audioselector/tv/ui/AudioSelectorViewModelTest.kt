package br.com.audioselector.tv.ui

import br.com.audioselector.tv.data.RootX86AudioController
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
    fun `activateAllSourceFormats roteia porta HDMI da GPU via Root e libera todos os 12 formatos`() = runTest {
        val fakeEngine = FakeNexusPlayer14AudioEngine()
        val viewModel = AudioSelectorViewModel(fakeEngine)

        viewModel.activateAllSourceFormats()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(PassthroughPolicy.FORCE_ALL_SOURCE_FORMATS, state.policy)
        assertEquals(SurroundFormatSpec.entries.size, state.formatStatuses.count { it.enabledInSystem })
        assertEquals("pcmC1D7p", fakeEngine.routedAlsaNode)
    }

    @Test
    fun `parsers de proc_asound e ELD do Kernel 6_x detectam placas GPU HDMI corretamente`() {
        val cardsSample = """
             0 [PCH            ]: HDA-Intel - HDA Intel PCH
                                  HDA Intel PCH at 0xf7f30000 irq 131
             1 [HDMI           ]: HDA-ATI - HDA ATI HDMI
                                  HDA ATI HDMI at 0xf7e60000 irq 132
        """.trimIndent()

        val pcmSample = """
            00-00: ALC897 Analog : ALC897 Analog : playback 1 : capture 1
            01-03: HDMI 0 : HDMI 0 : playback 1
            01-07: HDMI 1 : LG TV eARC : playback 1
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

        val cards = RootX86AudioController.parseAsoundCards(cardsSample)
        val pcms = RootX86AudioController.parseAsoundPcmPlaybackNodes(pcmSample)
        val eld = RootX86AudioController.parseEldInformation(eldSample)

        assertEquals("HDMI", cards[1])
        assertEquals(3, pcms.size)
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
        val viewModel = AudioSelectorViewModel(fakeEngine)

        viewModel.runChannelToneTest(SpeakerChannel.LOW_FREQUENCY)
        advanceUntilIdle()

        assertTrue(fakeEngine.testedChannels.contains(SpeakerChannel.LOW_FREQUENCY))
    }

    private class FakeNexusPlayer14AudioEngine : TvAudioEngine {
        private var currentPolicy = PassthroughPolicy.AUTO_HDMI_EDID
        private var codecStack = CodecStackMode.PASSTHROUGH_FIRST
        private var persistBoot = true
        private val manualEnabled = mutableSetOf(SurroundFormatSpec.PCM_2_0.id)
        var routedAlsaNode: String? = null
        val testedChannels = mutableListOf<SpeakerChannel>()

        override fun getNexusPlayerDiagnostics(): NexusPlayer14Diagnostics {
            return NexusPlayer14Diagnostics(
                hasRootAccess = true,
                kernelVersion = "6.12.30-x86_64",
                buildFingerprint = "LineageOS 21.0-20250618-UNOFFICIAL-x86_64_tv",
                gpuDriver = "AMD Radeon (amdgpu HDMI Audio)",
                audioHalPrimary = "x86",
                propHalAudioOut = routedAlsaNode ?: "pcmC0D0p",
                propHalAudioOutHdmi = routedAlsaNode ?: "",
                propHalAudioPrimaryHdmi = routedAlsaNode != null,
                propHalAudioHdmiFormat = 0,
                ffmpegC2Detected = true,
                brtdtvOmxDetected = true,
                iec958Unmuted = routedAlsaNode != null,
                persistOnBootEnabled = persistBoot,
                alsaHdmiNodes = listOf(
                    AlsaHdmiNode(
                        pcmNodeName = "pcmC1D3p",
                        cardNumber = 1,
                        deviceNumber = 3,
                        cardId = "HDMI",
                        deviceTitle = "HDMI 0",
                        monitorName = null,
                        eldConnected = false,
                        eldMaxChannels = 2,
                        eldSupportedCodecs = emptyList(),
                        isIgnoredIntelHdmiBug = false,
                        isCurrentlyRoutedInHal = routedAlsaNode == "pcmC1D3p",
                    ),
                    AlsaHdmiNode(
                        pcmNodeName = "pcmC1D7p",
                        cardNumber = 1,
                        deviceNumber = 7,
                        cardId = "HDMI",
                        deviceTitle = "HDMI 1",
                        monitorName = "LG TV eARC",
                        eldConnected = true,
                        eldMaxChannels = 8,
                        eldSupportedCodecs = listOf("LPCM", "AC-3", "E-AC-3", "TrueHD", "DTS-HD"),
                        isIgnoredIntelHdmiBug = false,
                        isCurrentlyRoutedInHal = routedAlsaNode == "pcmC1D7p",
                    )
                ),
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
                name = "HDMI Placa de Vídeo (x86_64)",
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

        override suspend fun playChannelTestTone(channel: SpeakerChannel, durationMs: Long) {
            testedChannels.add(channel)
        }
    }
}
