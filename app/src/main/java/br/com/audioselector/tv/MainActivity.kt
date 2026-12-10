package br.com.audioselector.tv

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import br.com.audioselector.tv.data.AndroidTvAudioEngine
import br.com.audioselector.tv.ui.AudioSelectorViewModel
import br.com.audioselector.tv.ui.TvAudioDashboardScreen

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val audioEngine = AndroidTvAudioEngine(applicationContext)

        setContent {
            val viewModel: AudioSelectorViewModel = viewModel(
                factory = AudioSelectorViewModel.provideFactory(audioEngine)
            )
            val uiState by viewModel.uiState.collectAsState()

            TvAudioDashboardScreen(
                uiState = uiState,
                onActivateAllFormats = viewModel::activateAllSourceFormats,
                onSelectAlsaNode = viewModel::selectAlsaGpuNode,
                onSelectBitDepth = viewModel::selectBitDepth,
                onSelectCodecStackMode = viewModel::selectCodecStackMode,
                onTogglePersistBoot = viewModel::togglePersistOnBoot,
                onSelectPolicy = viewModel::selectPolicy,
                onToggleFormat = viewModel::toggleFormat,
                onTestChannel = viewModel::runChannelToneTest,
                onInstallHalOverlay = viewModel::installHalOverlay,
                onUninstallHalOverlay = viewModel::uninstallHalOverlay,
                onOpenDeveloperSettings = ::openDeveloperSettings,
                onOpenSystemSoundSettings = ::openTvSoundSettings,
                onRefresh = viewModel::refreshSystemAudioState,
            )
        }
    }

    private fun openDeveloperSettings() {
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            startActivity(devIntent)
        }.onFailure {
            startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
        }
    }

    private fun openTvSoundSettings() {
        val soundIntent = Intent(Settings.ACTION_SOUND_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            startActivity(soundIntent)
        }.onFailure {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
