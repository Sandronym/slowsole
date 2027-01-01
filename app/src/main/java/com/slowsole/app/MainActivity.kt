package com.slowsole.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.service.BluetoothReceiver
import com.slowsole.app.ui.SlowSoleViewModel
import com.slowsole.app.ui.screens.DashboardScreen
import com.slowsole.app.ui.screens.DemoScreen
import com.slowsole.app.ui.screens.RadarListScreen
import com.slowsole.app.ui.screens.RgbFieldEditorDialog
import com.slowsole.app.ui.screens.RgbFieldPickerSheet
import com.slowsole.app.ui.screens.RgbStudioTopBar
import com.slowsole.app.ui.screens.SettingsScreen
import com.slowsole.app.ui.screens.HausmeisterScreen
import com.slowsole.app.ui.screens.BackroomScreen
import com.slowsole.app.ui.screens.BackroomLoginDialog
import com.slowsole.app.ui.theme.SlowSoleTopBar
import com.slowsole.app.ui.theme.SlowSoleBottomBar
import com.slowsole.app.ui.theme.slowGlass
import com.slowsole.app.ui.theme.LocalRgbPageKey
import com.slowsole.app.ui.theme.LocalRgbRegistry
import com.slowsole.app.ui.theme.RgbFieldRegistry
import com.slowsole.app.ui.theme.RgbHighlightOverlay
import com.slowsole.app.ui.theme.RgbPart
import com.slowsole.app.ui.theme.RgbTouchOverlay
import com.slowsole.app.ui.theme.SlowSoleTheme
import com.slowsole.app.ui.theme.ThemeField
import com.slowsole.app.ui.theme.ThemePaletteConfig
import com.slowsole.app.ui.theme.rgbField
import com.slowsole.app.ui.theme.slowSoleColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

enum class SlowSoleTab(val labelDe: String, val icon: ImageVector) {
    COCKPIT("Cockpit", Icons.Default.Speed),
    DEMO("Demo", Icons.Default.DirectionsCar),
    RADARS("Radare", Icons.Default.Radar),
    SETTINGS("Optionen", Icons.Default.Settings)
}

private data class RgbEditorTarget(
    val field: ThemeField,
    val part: RgbPart,
    val dockAtTop: Boolean = false
)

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
        val app = application as SlowSoleApplication
        app.overlayManager.setAppVisible(true)
        app.calendarCommandBridge.start("ui")
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionsAndBluetooth()
    }

    override fun onStop() {
        val app = application as SlowSoleApplication
        app.overlayManager.setAppVisible(false)
        app.calendarCommandBridge.stop("ui")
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
    val osmCacheStatus by viewModel.osmCacheStatus.collectAsStateWithLifecycle()
    val cameras by viewModel.cameras.collectAsStateWithLifecycle()
    val speedZones by viewModel.speedZones.collectAsStateWithLifecycle()
    val calendarBridgeStatus by viewModel.calendarBridgeStatus.collectAsStateWithLifecycle()
    val hausmeisterEntries by viewModel.hausmeisterEntries.collectAsStateWithLifecycle()
    val hausmeisterTroubleCount by viewModel.hausmeisterTroubleCount.collectAsStateWithLifecycle()
    val cachedTiles by viewModel.cachedTiles.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val visibleTabs = remember(settings.showDemoTab) {
        SlowSoleTab.entries.filter { settings.showDemoTab || it != SlowSoleTab.DEMO }
    }
    var selectedTab by rememberSaveable { mutableStateOf(SlowSoleTab.COCKPIT) }
    var hausmeisterOpen by rememberSaveable { mutableStateOf(false) }
    var backroomOpen by rememberSaveable { mutableStateOf(false) }
    var backroomLoginOpen by rememberSaveable { mutableStateOf(false) }
    val pagerState = rememberPagerState(pageCount = { visibleTabs.size })
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val rgbRegistry = remember { RgbFieldRegistry() }
    var rgbTarget by remember { mutableStateOf<RgbEditorTarget?>(null) }
    var showRgbPicker by remember { mutableStateOf(false) }
    var livePaletteDraft by remember { mutableStateOf<ThemePaletteConfig?>(null) }
    val rgbUndoStack = remember { androidx.compose.runtime.mutableStateListOf<ThemePaletteConfig>() }

    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }
    val effectivePalette = livePaletteDraft ?: settings.themePalettes ?: ThemePaletteConfig.defaultFor(darkTheme)

    LaunchedEffect(selectedTab) {
        rgbRegistry.activePageKey = selectedTab
    }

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
        if (!settings.rgbModeEnabled) {
            rgbTarget = null
            showRgbPicker = false
            livePaletteDraft = null
            rgbUndoStack.clear()
        }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    fun openSettings() {
        backroomOpen = false
        hausmeisterOpen = false
        selectedTab = SlowSoleTab.SETTINGS
        val index = visibleTabs.indexOf(SlowSoleTab.SETTINGS)
        if (index >= 0) scope.launch { pagerState.animateScrollToPage(index) }
    }

    BackHandler(enabled = backroomLoginOpen || backroomOpen || hausmeisterOpen) {
        when {
            backroomLoginOpen -> backroomLoginOpen = false
            hausmeisterOpen -> hausmeisterOpen = false
            else -> backroomOpen = false
        }
    }

    fun pushRgbUndoSnapshot() {
        if (rgbUndoStack.size >= 25) rgbUndoStack.removeAt(0)
        rgbUndoStack.add(effectivePalette)
    }

    SlowSoleTheme(themeMode = settings.themeMode, paletteConfig = effectivePalette) {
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
                    topBar = {
                        if (!hausmeisterOpen) {
                            SlowSoleTopBar(
                                title = if (backroomOpen) "BACKROOM // SERVICE" else selectedTab.labelDe,
                                backroom = backroomOpen,
                                onHome = {
                                    if (backroomOpen) backroomOpen = false
                                    else {
                                        selectedTab = SlowSoleTab.COCKPIT
                                        scope.launch { pagerState.animateScrollToPage(visibleTabs.indexOf(SlowSoleTab.COCKPIT).coerceAtLeast(0)) }
                                    }
                                },
                                onOpenBackroom = { backroomOpen = false; hausmeisterOpen = false; backroomLoginOpen = true },
                                onOpenSettings = ::openSettings
                            )
                        }
                    },
                    bottomBar = {
                        if (!backroomOpen && !hausmeisterOpen) {
                            SlowSoleBottomBar(
                                tabs = visibleTabs,
                                selectedTab = selectedTab,
                                onSelect = { tab ->
                                    selectedTab = tab
                                    val index = visibleTabs.indexOf(tab)
                                    if (index >= 0) scope.launch { pagerState.animateScrollToPage(index) }
                                }
                            )
                        }
                    }
                ) { innerPadding ->
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) { page ->
                        val pageTab = visibleTabs.getOrNull(page)
                        CompositionLocalProvider(LocalRgbPageKey provides pageTab) {
                        when (pageTab) {
                            SlowSoleTab.COCKPIT -> DashboardScreen(
                                drivingState = drivingState,
                                demoState = demoState,
                                settings = settings,
                                permissions = permissions,
                                onStartManualDrive = { viewModel.startManualDriving() },
                                onStopManualDrive = { viewModel.stopManualDriving() },
                                onOpenSetup = {
                                    selectedTab = SlowSoleTab.SETTINGS
                                    val targetIndex = visibleTabs.indexOf(SlowSoleTab.SETTINGS)
                                    if (targetIndex >= 0) {
                                        scope.launch { pagerState.animateScrollToPage(targetIndex) }
                                    }
                                },
                                onSetGeneralThreshold = { viewModel.setGeneralThreshold(it) },
                                onSetRadarThreshold = { viewModel.setRadarThreshold(it) }
                            )

                            SlowSoleTab.DEMO -> DemoScreen(
                                demoState = demoState,
                                trackSamples = viewModel.getTestTrackSamples(),
                                onStart = { viewModel.startDemo() },
                                onPause = { viewModel.pauseDemo() },
                                onReset = { viewModel.resetDemo() },
                                onRewind300m = { viewModel.rewindDemo300m() },
                                onToggleAutopilot = { viewModel.setDemoAutopilot(it) },
                                onManualSpeedChange = { viewModel.setDemoManualSpeed(it) },
                                onToggleRealAlerts = { viewModel.setDemoRealAlerts(it) },
                                onSubmitTextCommand = { viewModel.submitDemoTextCommand(it) }
                            )

                            SlowSoleTab.RADARS -> RadarListScreen(
                                cameras = cameras,
                                speedZones = speedZones,
                                cachedTiles = cachedTiles,
                                osmCacheStatus = osmCacheStatus,
                                allowOsmSubmission = settings.allowOsmSubmissions,
                                onRefreshOsmNow = { viewModel.refreshOsmAroundCurrentPosition() },
                                onClearOsmCache = { viewModel.clearOsmCache() },
                                onAddManualRadar = { type, limit, label ->
                                    viewModel.reportManualRadar(type, limit, label)
                                },
                                onAddManualSpeedZone = { kind, limit, lengthM, behindM, label ->
                                    viewModel.reportManualSpeedZone(kind, limit, lengthM, behindM, label)
                                },
                                onRetryOsmSync = { viewModel.retryOsmSubmission(it) },
                                onRetrySpeedZoneOsmSync = { viewModel.retrySpeedZoneOsmSubmission(it) },
                                onDeleteCamera = { viewModel.deleteCamera(it) },
                                onDeleteSpeedZone = { viewModel.deleteSpeedZone(it) }
                            )

                            SlowSoleTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                permissions = permissions,
                                pairedDevices = pairedDevices,
                                calendarBridgeStatus = calendarBridgeStatus,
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
                                onSetCalendarBridgeEnabled = { viewModel.setCalendarBridgeEnabled(it) },
                                onSetCalendarBridgeAutoDelete = { viewModel.setCalendarBridgeAutoDelete(it) },
                                onSetDefaultConstructionLength = { viewModel.setDefaultConstructionLengthMeters(it) },
                                onScanCalendarNow = { viewModel.scanCalendarBridgeNow() },
                                onShowNotice = { viewModel.showNotice(it) },
                                onSetAutoFetchOsm = { viewModel.setAutoFetchOsm(it) },
                                onSetAllowOsmSubmissions = { viewModel.setAllowOsmSubmissions(it) },
                                onSetOsmSignature = { viewModel.setOsmSignature(it) },
                                onSetShowDemoTab = { viewModel.setShowDemoTab(it) },
                                onSetRgbModeEnabled = { viewModel.setRgbModeEnabled(it) },
                                onSetHausmeisterEnabled = { viewModel.setHausmeisterEnabled(it) },
                                onExitRgbMode = { viewModel.exitRgbMode() },
                                onResetThemePalettes = { viewModel.resetThemePalettes() }
                            )

                            null -> Unit
                        }
                        }
                    }
                }

                if (backroomOpen) {
                    Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
                        BackroomScreen(
                            settings = settings,
                            permissions = permissions,
                            drivingState = drivingState,
                            osmStatus = osmCacheStatus,
                            calendarStatus = calendarBridgeStatus,
                            radarCount = cameras.size,
                            zoneCount = speedZones.size,
                            tileCount = cachedTiles.size,
                            noteCount = hausmeisterEntries.size,
                            troubleCount = hausmeisterTroubleCount,
                            onSetHausmeisterEnabled = { viewModel.setHausmeisterEnabled(it) },
                            onSetDemoVisible = { viewModel.setShowDemoTab(it) },
                            onSetCalendarEnabled = { viewModel.setCalendarBridgeEnabled(it) },
                            onSetOsmFetchEnabled = { viewModel.setAutoFetchOsm(it) },
                            onSetOsmSubmissions = { viewModel.setAllowOsmSubmissions(it) },
                            onUpdateBackroomPassword = { viewModel.updateBackroomPassword(it) },
                            onRefreshPermissions = { viewModel.refreshPermissionsAndBluetooth() },
                            onScanCalendar = { viewModel.scanCalendarBridgeNow() },
                            onRefreshOsm = { viewModel.refreshOsmAroundCurrentPosition() },
                            onClearOsmCache = { viewModel.clearOsmCache() },
                            onClearTroubles = { viewModel.clearTroubles() },
                            onPrepareHausmeisterZip = { viewModel.exportHausmeisterZip() },
                            onClose = { backroomOpen = false }
                        )
                    }
                }

                if (settings.hausmeisterEnabled && !hausmeisterOpen && !backroomOpen) {
                    androidx.compose.foundation.layout.Box(modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 16.dp, bottom = 92.dp).slowGlass(androidx.compose.foundation.shape.RoundedCornerShape(50), accent = colors.primary, elevated = true)) {
                        FloatingActionButton(onClick = { hausmeisterOpen = true }, containerColor = Color.Transparent, contentColor = colors.primary) { Icon(Icons.Default.Build, contentDescription = "Hausmeister") }
                    }
                }
                if (hausmeisterOpen) {
                    Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
                        HausmeisterScreen(
                            originScreen = selectedTab.labelDe,
                            entries = hausmeisterEntries,
                            troublesText = viewModel.hausmeisterTroublesText(),
                            troublesCount = hausmeisterTroubleCount,
                            onAdd = { screen, text, attachments -> viewModel.addHausmeisterNote(screen, text, attachments) },
                            onImportScreenshot = { stream, extension -> viewModel.importHausmeisterScreenshot(stream, extension) },
                            onUpdate = { id, text -> viewModel.updateHausmeisterNote(id, text) },
                            onDelete = { viewModel.deleteHausmeisterNote(it) },
                            onClear = { notes, screenshots, troubles -> viewModel.clearHausmeister(notes, screenshots, troubles) },
                            onExport = { viewModel.exportHausmeisterZip() },
                            onBack = { hausmeisterOpen = false }
                        )
                    }
                }

                // Pulsing highlight around all visible elements belonging to the currently edited field/group
                if (backroomLoginOpen) {
                    BackroomLoginDialog(
                        onVerify = { username, password -> viewModel.verifyBackroomLogin(username, password) },
                        onAuthenticated = { backroomLoginOpen = false; backroomOpen = true },
                        onDismiss = { backroomLoginOpen = false }
                    )
                }

                if (settings.rgbModeEnabled && !backroomOpen && !hausmeisterOpen) {
                    RgbHighlightOverlay(
                        selectedField = rgbTarget?.field,
                        config = effectivePalette
                    )
                }

                // Always active in RGB mode (even while the docked editor is open!) so tapping any other
                // visible element switches the editor directly to it without closing/reopening.
                RgbTouchOverlay(
                    enabled = settings.rgbModeEnabled && !showRgbPicker && !backroomOpen && !hausmeisterOpen,
                    onFieldTap = { hit ->
                        rgbTarget = RgbEditorTarget(
                            field = hit.field,
                            part = hit.part,
                            dockAtTop = hit.tapYFraction > 0.58f
                        )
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
                // Floating RGB Studio bar at top (hidden only while an editor sheet is docked at top)
                if (settings.rgbModeEnabled && !(editorTarget != null && editorTarget.dockAtTop)) {
                    RgbStudioTopBar(
                        activeField = editorTarget?.field,
                        canUndo = rgbUndoStack.isNotEmpty(),
                        darkTheme = darkTheme,
                        onOpenPicker = { showRgbPicker = true },
                        onUndo = {
                            if (rgbUndoStack.isNotEmpty()) {
                                val previous = rgbUndoStack.removeAt(rgbUndoStack.lastIndex)
                                livePaletteDraft = previous
                                viewModel.setThemePalettes(previous)
                            }
                        },
                        onExitAndSave = {
                            livePaletteDraft?.let { viewModel.setThemePalettes(it) }
                            viewModel.exitRgbMode()
                        }
                    )
                }

                if (settings.rgbModeEnabled && editorTarget != null) {
                    RgbFieldEditorDialog(
                        field = editorTarget.field,
                        initialPart = editorTarget.part,
                        config = effectivePalette,
                        themeMode = settings.themeMode,
                        darkTheme = darkTheme,
                        dockAtTop = editorTarget.dockAtTop,
                        onToggleDock = {
                            rgbTarget = editorTarget.copy(dockAtTop = !editorTarget.dockAtTop)
                        },
                        onBeginEdit = { pushRgbUndoSnapshot() },
                        onLiveChange = { livePaletteDraft = it },
                        onCommit = {
                            livePaletteDraft = it
                            viewModel.setThemePalettes(it)
                        },
                        onDismiss = {
                            livePaletteDraft?.let { viewModel.setThemePalettes(it) }
                            rgbTarget = null
                        }
                    )
                }

                if (settings.rgbModeEnabled && showRgbPicker) {
                    RgbFieldPickerSheet(
                        config = effectivePalette,
                        darkTheme = darkTheme,
                        onSelectField = { chosenField ->
                            showRgbPicker = false
                            rgbTarget = RgbEditorTarget(
                                field = chosenField,
                                part = RgbPart.BACKGROUND,
                                dockAtTop = false
                            )
                        },
                        onApplyTheme = { chosenConfig ->
                            pushRgbUndoSnapshot()
                            livePaletteDraft = chosenConfig
                            viewModel.setThemePalettes(chosenConfig)
                        },
                        onDismiss = { showRgbPicker = false }
                    )
                }
            }
        }
    }
}
