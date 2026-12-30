package com.slowsole.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.service.BluetoothReceiver
import com.slowsole.app.service.LocationService
import com.slowsole.app.ui.SlowSoleViewModel
import com.slowsole.app.ui.screens.DashboardScreen
import com.slowsole.app.ui.screens.DemoScreen
import com.slowsole.app.ui.screens.RadarListScreen
import com.slowsole.app.ui.screens.RgbFieldEditorDialog
import com.slowsole.app.ui.screens.SettingsScreen
import com.slowsole.app.ui.theme.LocalRgbRegistry
import com.slowsole.app.ui.theme.RgbFieldRegistry
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.RgbTouchOverlay
import com.slowsole.app.ui.theme.SlowSoleTheme
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.ThemePaletteConfig
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private enum class SlowSoleTab(val labelDe: String, val icon: ImageVector) {
    COCKPIT("Cockpit", Icons.Default.Speed),
    DEMO("Demo", Icons.Default.DirectionsCar),
    RADARS("Radare", Icons.Default.Radar),
    SETTINGS("Optionen", Icons.Default.Settings)
}

private data class RgbEditorTarget(val field: ThemeField, val part: RgbPart)

class MainActivity : ComponentActivity() {

    private val viewModel: SlowSoleViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleAutoStartIntent(intent)

        setContent {
            SlowSoleAppRoot(viewModel = viewModel)
        }

        lifecycleScope.launch {
            (application as SlowSoleApplication).quitRequests.collect { finishAndRemoveTask() }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as SlowSoleApplication).overlayManager.setAppVisible(true)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionsAndBluetooth()
        // If LocationService started in background via Bluetooth ACL (Android 14+ blocks mic FGS there),
        // upgrade it now that SlowSole is visibly in the foreground so "Hey Radar" standby activates.
        val app = application as SlowSoleApplication
        if (app.drivingStateHolder.state.value.isServiceRunning) {
            runCatching {
                startService(
                    Intent(this, LocationService::class.java).apply {
                        action = LocationService.ACTION_ACTIVATE_VOICE_IN_FOREGROUND
                    }
                )
            }
        }
    }

    override fun onStop() {
        (application as SlowSoleApplication).overlayManager.setAppVisible(false)
        super.onStop()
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

    val visibleTabs = remember(settings.showDemoTab) {
        SlowSoleTab.entries.filter { settings.showDemoTab || it != SlowSoleTab.DEMO }
    }
    var selectedTab by rememberSaveable { mutableStateOf(SlowSoleTab.COCKPIT) }
    val pagerState = rememberPagerState(pageCount = { visibleTabs.size })
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val rgbRegistry = remember { RgbFieldRegistry() }
    var rgbTarget by remember { mutableStateOf<RgbEditorTarget?>(null) }

    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }
    val effectivePalette = settings.themePalettes ?: ThemePaletteConfig.defaultFor(darkTheme)

    LaunchedEffect(settings.showDemoTab) {
        if (selectedTab !in visibleTabs) {
            selectedTab = SlowSoleTab.COCKPIT
        }
        val target = visibleTabs.indexOf(selectedTab).coerceAtLeast(0)
        if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    LaunchedEffect(pagerState, visibleTabs) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                visibleTabs.getOrNull(page)?.let { selectedTab = it }
            }
    }

    LaunchedEffect(settings.rgbModeEnabled) {
        if (!settings.rgbModeEnabled) rgbTarget = null
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    SlowSoleTheme(themeMode = settings.themeMode, paletteConfig = settings.themePalettes) {
        val colors = slowSoleColors
        CompositionLocalProvider(LocalRgbRegistry provides rgbRegistry) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    .rgbField(ThemeField.BACKGROUND, RgbPart.BACKGROUND)
            ) {
                Scaffold(
                    containerColor = colors.background,
                    contentColor = colors.onBackground,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        NavigationBar(
                            containerColor = colors.palette.color(ThemeField.NEUTRAL, RgbPart.BACKGROUND),
                            contentColor = colors.palette.color(ThemeField.NEUTRAL, RgbPart.TEXT),
                            modifier = Modifier.rgbField(ThemeField.NEUTRAL, RgbPart.BACKGROUND)
                        ) {
                            visibleTabs.forEachIndexed { index, tab ->
                                val selected = selectedTab == tab
                                val tabField = if (selected) ThemeField.PRIMARY else ThemeField.NEUTRAL
                                val iconColor = colors.palette.color(tabField, RgbPart.ICON)
                                val textColor = colors.palette.color(tabField, RgbPart.TEXT)
                                NavigationBarItem(
                                    modifier = Modifier.rgbField(tabField, RgbPart.BACKGROUND),
                                    selected = selected,
                                    onClick = {
                                        selectedTab = tab
                                        scope.launch {
                                            pagerState.animateScrollToPage(index)
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            tab.icon,
                                            contentDescription = tab.labelDe,
                                            tint = iconColor,
                                            modifier = Modifier.rgbField(tabField, RgbPart.ICON)
                                        )
                                    },
                                    label = {
                                        Text(
                                            tab.labelDe,
                                            color = textColor,
                                            maxLines = 1,
                                            modifier = Modifier.rgbField(tabField, RgbPart.TEXT)
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = iconColor,
                                        selectedTextColor = textColor,
                                        indicatorColor = colors.palette.color(ThemeField.PRIMARY, RgbPart.BACKGROUND),
                                        unselectedIconColor = iconColor,
                                        unselectedTextColor = textColor
                                    )
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) { page ->
                        when (visibleTabs.getOrNull(page)) {
                            SlowSoleTab.COCKPIT -> DashboardScreen(
                                drivingState = drivingState,
                                demoState = demoState,
                                settings = settings,
                                permissions = permissions,
                                voiceState = voiceState,
                                onStartManualDrive = { viewModel.startManualDriving() },
                                onStopManualDrive = { viewModel.stopManualDriving() },
                                onOpenSetup = {
                                    selectedTab = SlowSoleTab.SETTINGS
                                    val targetIndex = visibleTabs.indexOf(SlowSoleTab.SETTINGS)
                                    if (targetIndex >= 0) {
                                        scope.launch { pagerState.animateScrollToPage(targetIndex) }
                                    }
                                },
                                onTriggerVoiceReport = { viewModel.triggerLiveVoiceReport() },
                                onSetGeneralThreshold = { viewModel.setGeneralThreshold(it) },
                                onSetRadarThreshold = { viewModel.setRadarThreshold(it) }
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
                                allowOsmSubmission = settings.allowOsmSubmissions,
                                onRefreshOsmNow = { viewModel.refreshOsmAroundCurrentPosition() },
                                onClearOsmCache = { viewModel.clearOsmCache() },
                                onAddManualRadar = { type, limit, label ->
                                    viewModel.reportManualRadar(type, limit, label)
                                },
                                onRetryOsmSync = { viewModel.retryOsmSubmission(it) },
                                onDeleteCamera = { viewModel.deleteCamera(it) }
                            )

                            SlowSoleTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                permissions = permissions,
                                pairedDevices = pairedDevices,
                                voskModelState = voskModelState,
                                onSetThemeMode = { viewModel.setThemeMode(it) },
                                onSetAutoStartOnBluetooth = { viewModel.setAutoStartOnBluetoothEnabled(it) },
                                onToggleCarDevice = { viewModel.toggleCarDevice(it) },
                                onRefreshStatus = { viewModel.refreshPermissionsAndBluetooth() },
                                onSetGeneralThreshold = { viewModel.setGeneralThreshold(it) },
                                onSetRadarThreshold = { viewModel.setRadarThreshold(it) },
                                onSetRadarDistance = { viewModel.setRadarDistance(it) },
                                onSetEnableOverlay = { viewModel.setEnableOverlay(it) },
                                onSetAlwaysOnDimmedSignOverlay = { viewModel.setAlwaysOnDimmedSignOverlay(it) },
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
                                onSetAllowOsmSubmissions = { viewModel.setAllowOsmSubmissions(it) },
                                onSetOsmSignature = { viewModel.setOsmSignature(it) },
                                onSetShowDemoTab = { viewModel.setShowDemoTab(it) },
                                onSetRgbModeEnabled = { viewModel.setRgbModeEnabled(it) },
                                onExitRgbMode = { viewModel.exitRgbMode() },
                                onResetThemePalettes = { viewModel.resetThemePalettes() }
                            )

                            null -> Unit
                        }
                    }
                }

                RgbTouchOverlay(
                    enabled = settings.rgbModeEnabled && rgbTarget == null,
                    onFieldTap = { field, part ->
                        rgbTarget = RgbEditorTarget(field, part)
                    },
                    onSwipeLeft = {
                        if (pagerState.currentPage < visibleTabs.lastIndex) {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    onSwipeRight = {
                        if (pagerState.currentPage > 0) {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        }
                    }
                )

                val editorTarget = rgbTarget
                if (settings.rgbModeEnabled && editorTarget != null) {
                    RgbFieldEditorDialog(
                        field = editorTarget.field,
                        initialPart = editorTarget.part,
                        config = effectivePalette,
                        themeMode = settings.themeMode,
                        darkTheme = darkTheme,
                        onSave = { viewModel.setThemePalettes(it) },
                        onDismiss = { rgbTarget = null }
                    )
                }
            }
        }
    }
}
