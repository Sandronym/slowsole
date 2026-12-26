package com.slowsole.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.slowsole.app.service.BluetoothReceiver
import com.slowsole.app.ui.SlowSoleViewModel
import com.slowsole.app.ui.screens.DashboardScreen
import com.slowsole.app.ui.screens.DemoScreen
import com.slowsole.app.ui.screens.RadarListScreen
import com.slowsole.app.ui.screens.SettingsScreen
import com.slowsole.app.ui.screens.SetupAndCarsScreen
import com.slowsole.app.ui.theme.SlowSoleTheme

private enum class SlowSoleTab(val labelDe: String, val icon: ImageVector) {
    COCKPIT("Cockpit", Icons.Default.Speed),
    DEMO("Demo", Icons.Default.DirectionsCar),
    RADARS("Radare", Icons.Default.Radar),
    SETUP("Setup", Icons.Default.Bluetooth),
    SETTINGS("Optionen", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {

    private val viewModel: SlowSoleViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleAutoStartIntent(intent)

        setContent {
            SlowSoleAppRoot(viewModel = viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionsAndBluetooth()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAutoStartIntent(intent)
    }

    private fun handleAutoStartIntent(intent: Intent?) {
        val carName = intent?.getStringExtra(BluetoothReceiver.EXTRA_AUTO_START_CAR_NAME)
        if (!carName.isNullOrBlank()) {
            viewModel.startManualDriving(carName)
        }
    }
}

@Composable
private fun SlowSoleAppRoot(viewModel: SlowSoleViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val drivingState by viewModel.drivingState.collectAsStateWithLifecycle()
    val demoState by viewModel.demoState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val voskModelState by viewModel.voskModelState.collectAsStateWithLifecycle()
    val osmCacheStatus by viewModel.osmCacheStatus.collectAsStateWithLifecycle()
    val cameras by viewModel.cameras.collectAsStateWithLifecycle()
    val cachedTiles by viewModel.cachedTiles.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(SlowSoleTab.COCKPIT) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    SlowSoleTheme(themeMode = settings.themeMode) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    SlowSoleTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.labelDe) },
                            label = { Text(tab.labelDe, maxLines = 1) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                when (currentTab) {
                    SlowSoleTab.COCKPIT -> DashboardScreen(
                        drivingState = drivingState,
                        settings = settings,
                        permissions = permissions,
                        voiceState = voiceState,
                        osmCacheStatus = osmCacheStatus,
                        cachedTileCount = cachedTiles.size,
                        onStartManualDrive = { viewModel.startManualDriving() },
                        onStopManualDrive = { viewModel.stopManualDriving() },
                        onOpenSetup = { currentTab = SlowSoleTab.SETUP },
                        onOpenDemo = { currentTab = SlowSoleTab.DEMO },
                        onTriggerVoiceReport = { viewModel.triggerLiveVoiceReport() }
                    )

                    SlowSoleTab.DEMO -> DemoScreen(
                        demoState = demoState,
                        trackSamples = viewModel.getTestTrackSamples(),
                        voiceState = voiceState,
                        onStart = { viewModel.startDemo() },
                        onPause = { viewModel.pauseDemo() },
                        onReset = { viewModel.resetDemo() },
                        onRewind300m = { viewModel.rewindDemo300m() },
                        onToggleAutopilot = { viewModel.setDemoAutopilot(it) },
                        onManualSpeedChange = { viewModel.setDemoManualSpeed(it) },
                        onToggleRealAlerts = { viewModel.setDemoRealAlerts(it) },
                        onStartDemoVoiceStandby = { viewModel.startDemoVoiceStandby() },
                        onStopVoiceStandby = { viewModel.stopVoiceStandby() },
                        onTriggerDemoMicOnce = { viewModel.triggerDemoVoiceCommandOnce() },
                        onSubmitTextCommand = { viewModel.submitDemoTextCommand(it) }
                    )

                    SlowSoleTab.RADARS -> RadarListScreen(
                        cameras = cameras,
                        cachedTiles = cachedTiles,
                        osmCacheStatus = osmCacheStatus,
                        onRefreshOsmNow = { viewModel.refreshOsmAroundCurrentPosition() },
                        onClearOsmCache = { viewModel.clearOsmCache() },
                        onAddManualRadar = { type, limit, label ->
                            viewModel.reportManualRadar(type, limit, label)
                        },
                        onRetryOsmSync = { viewModel.retryOsmSubmission(it) },
                        onDeleteCamera = { viewModel.deleteCamera(it) }
                    )

                    SlowSoleTab.SETUP -> SetupAndCarsScreen(
                        permissions = permissions,
                        pairedDevices = pairedDevices,
                        savedCarDevices = settings.savedCarDevices,
                        onToggleCarDevice = { viewModel.toggleCarDevice(it) },
                        onRefreshStatus = { viewModel.refreshPermissionsAndBluetooth() }
                    )

                    SlowSoleTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        voskModelState = voskModelState,
                        onSetThemeMode = { viewModel.setThemeMode(it) },
                        onSetGeneralThreshold = { viewModel.setGeneralThreshold(it) },
                        onSetRadarThreshold = { viewModel.setRadarThreshold(it) },
                        onSetRadarDistance = { viewModel.setRadarDistance(it) },
                        onSetEnableOverlay = { viewModel.setEnableOverlay(it) },
                        onSetEnableVibration = { viewModel.setEnableVibration(it) },
                        onSetEnableSound = { viewModel.setEnableSound(it) },
                        onSetStage1Sound = { viewModel.setStage1Sound(it) },
                        onSetStage2Sound = { viewModel.setStage2Sound(it) },
                        onPreviewSound = { viewModel.previewSound(it) },
                        onSetAudioOutput = { viewModel.setAudioOutput(it) },
                        onTestAudioRouting = { viewModel.testAudioRouting() },
                        onSetVoiceStandby = { viewModel.setVoiceStandbyEnabled(it) },
                        onSetDefaultRadarType = { viewModel.setDefaultReportedRadarType(it) },
                        onDownloadVoskModel = { viewModel.downloadVoskGermanModel() },
                        onDeleteVoskModel = { viewModel.deleteVoskGermanModel() },
                        onSetAutoFetchOsm = { viewModel.setAutoFetchOsm(it) },
                        onSetOsmSignature = { viewModel.setOsmSignature(it) }
                    )
                }
            }
        }
    }
}
