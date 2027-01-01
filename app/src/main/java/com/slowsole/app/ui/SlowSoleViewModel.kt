package com.slowsole.app.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.data.db.TileCacheEntity
import com.slowsole.app.data.hausmeister.HausmeisterEntry
import com.slowsole.app.data.hausmeister.HausmeisterStore
import com.slowsole.app.data.repository.OsmCacheStatus
import com.slowsole.app.data.settings.BackroomAuthStore
import com.slowsole.app.data.settings.AudioOutputMode
import com.slowsole.app.data.settings.ThemeMode
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.model.CarBluetoothDevice
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.voice.RadarCommandAction
import com.slowsole.app.domain.voice.RadarPlacementOffset
import com.slowsole.app.service.LiveDrivingState
import com.slowsole.app.service.LocationService
import com.slowsole.app.simulation.DemoSimulationState
import com.slowsole.app.tools.CalendarBridgeStatus
import com.slowsole.app.ui.theme.ThemePaletteConfig
import com.slowsole.app.ui.util.PermissionAndSystemHelper
import com.slowsole.app.ui.util.S24PermissionChecklist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SlowSoleViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SlowSoleApplication
    private val backroomAuthStore = BackroomAuthStore(application)
    val hausmeisterStore = app.hausmeisterStore
    val hausmeisterEntries: StateFlow<List<HausmeisterEntry>> = hausmeisterStore.entries
    val hausmeisterTroubleCount: StateFlow<Int> = hausmeisterStore.troublesCount

    val settings: StateFlow<UserSettings> = app.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val drivingState: StateFlow<LiveDrivingState> = app.drivingStateHolder.state
    val demoState: StateFlow<DemoSimulationState> = app.testTrackSimulator.state
    val osmCacheStatus: StateFlow<OsmCacheStatus> = app.radarRepository.cacheStatus

    val cameras: StateFlow<List<RadarCamera>> = app.radarRepository.allCamerasFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val speedZones: StateFlow<List<SpeedLimitZone>> = app.radarRepository.allSpeedZonesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val calendarBridgeStatus: StateFlow<CalendarBridgeStatus> = app.calendarCommandBridge.status

    val cachedTiles: StateFlow<List<TileCacheEntity>> = app.radarRepository.cachedTilesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private val _permissions = MutableStateFlow(PermissionAndSystemHelper.checkPermissions(app))
    val permissions: StateFlow<S24PermissionChecklist> = _permissions.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<CarBluetoothDevice>>(emptyList())
    val pairedDevices: StateFlow<List<CarBluetoothDevice>> = _pairedDevices.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
        viewModelScope.launch { hausmeisterStore.preload() }
        refreshPermissionsAndBluetooth()
        viewModelScope.launch {
            settings.collect { s ->
                app.testTrackSimulator.updateSettings(s)
            }
        }
        viewModelScope.launch {
            val initial = app.settingsRepository.settingsFlow.first()
            if (!initial.allowOsmSubmissions) {
                // Upgrade safety: old test-phase queue entries must never be uploaded accidentally.
                app.radarRepository.discardPendingOsmSubmissions()
            }
        }
    }

    fun refreshPermissionsAndBluetooth() {
        _permissions.value = PermissionAndSystemHelper.checkPermissions(app)
        _pairedDevices.value = PermissionAndSystemHelper.getPairedBluetoothDevices(app)
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    // --- Live Driving Service Controls ---
    fun startManualDriving(carName: String = "Manuelle Fahrt") {
        val intent = Intent(app, LocationService::class.java).apply {
            action = LocationService.ACTION_START_DRIVING
            putExtra(LocationService.EXTRA_CAR_NAME, carName)
        }
        runCatching { ContextCompat.startForegroundService(app, intent) }
            .onFailure { _snackbarMessage.value = "Fahrt-Dienst konnte nicht gestartet werden: ${it.message}" }
    }

    fun stopManualDriving() {
        val intent = Intent(app, LocationService::class.java).apply {
            action = LocationService.ACTION_STOP_DRIVING
        }
        runCatching { app.startService(intent) }
            .onFailure { app.stopService(Intent(app, LocationService::class.java)) }
    }

    // --- Demo Test Track Controls ---
    fun startDemo() = app.testTrackSimulator.start(settings.value)
    fun pauseDemo() = app.testTrackSimulator.pause()
    fun resetDemo() = app.testTrackSimulator.reset()
    fun setDemoAutopilot(enabled: Boolean) = app.testTrackSimulator.setAutopilot(enabled)
    fun setDemoManualSpeed(kmh: Float) = app.testTrackSimulator.setManualSpeed(kmh)
    fun setDemoRealAlerts(enabled: Boolean) = app.testTrackSimulator.setUseRealOverlayAndAlerts(enabled)
    fun rewindDemo300m() = app.testTrackSimulator.rewindMeters(300.0)

    fun submitDemoTextCommand(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val confirmation = app.testTrackSimulator.reportRadarOnDemoTrack(text, settings.value)
            _snackbarMessage.value = confirmation
        }
    }

    // --- Manual Radar Reporting ---

    fun reportManualRadar(type: RadarType, speedLimitKmh: Int?, label: String) {
        viewModelScope.launch {
            val loc = drivingState.value.currentLocation
                ?: demoState.value.currentLocation
            val parsed = ParsedRadarCommand(
                rawTranscript = label.ifBlank { type.displayNameDe },
                radarType = type,
                placement = RadarPlacementOffset.Here,
                speedLimitKmh = speedLimitKmh,
                recognizedKeywords = true
            )
            val buffer = if (app.liveBreadcrumbBuffer.latest() != null) {
                app.liveBreadcrumbBuffer
            } else {
                GpsBreadcrumbBuffer().apply { record(loc) }
            }
            val result = app.radarRepository.reportRadar(
                command = parsed,
                breadcrumbBuffer = buffer,
                fallbackLocation = loc,
                currentRoadSpeedLimitKmh = speedLimitKmh ?: drivingState.value.currentSpeedLimitKmh,
                contributorSignature = settings.value.osmContributorSignature,
                allowOsmSubmission = settings.value.allowOsmSubmissions,
                isDemoMode = false
            )
            _snackbarMessage.value = result.confirmationSpeechDe
        }
    }

    private suspend fun saveLiveReportedRadar(parsed: ParsedRadarCommand): String {
        val message = com.slowsole.app.service.LiveRadarReporter.report(app, parsed)
        _snackbarMessage.value = message
        return message
    }

    fun deleteCamera(id: String) {
        viewModelScope.launch { app.radarRepository.deleteCamera(id) }
    }

    fun reportManualSpeedZone(
        kind: SpeedLimitZoneKind,
        speedLimitKmh: Int,
        lengthMeters: Double,
        startBehindMeters: Double,
        label: String
    ) {
        viewModelScope.launch {
            val loc = drivingState.value.currentLocation
                ?: demoState.value.currentLocation
            val placement = if (startBehindMeters >= 10.0) {
                RadarPlacementOffset.BehindMeters(startBehindMeters)
            } else {
                RadarPlacementOffset.Here
            }
            val parsed = ParsedRadarCommand(
                rawTranscript = label.ifBlank { "${kind.displayNameDe} $speedLimitKmh km/h" },
                radarType = RadarType.MOBILE,
                placement = placement,
                speedLimitKmh = speedLimitKmh.coerceIn(10, 200),
                recognizedKeywords = true,
                isPlausibleRadarReport = false,
                action = RadarCommandAction.REPORT_SPEED_ZONE,
                speedZoneKind = kind,
                zoneLengthMeters = lengthMeters.coerceIn(50.0, 50_000.0)
            )
            val buffer = if (app.liveBreadcrumbBuffer.latest() != null) {
                app.liveBreadcrumbBuffer
            } else {
                GpsBreadcrumbBuffer().apply { record(loc) }
            }
            val result = app.radarRepository.reportSpeedLimitZone(
                command = parsed,
                breadcrumbBuffer = buffer,
                fallbackLocation = loc,
                contributorSignature = settings.value.osmContributorSignature,
                allowOsmSubmission = settings.value.allowOsmSubmissions,
                isDemoMode = false,
                defaultConstructionLengthMeters = settings.value.defaultConstructionLengthMeters
            )
            _snackbarMessage.value = result.confirmationSpeechDe
        }
    }

    fun deleteSpeedZone(id: String) {
        viewModelScope.launch { app.radarRepository.deleteSpeedZone(id) }
    }

    fun retrySpeedZoneOsmSubmission(zone: SpeedLimitZone) {
        viewModelScope.launch {
            if (!settings.value.allowOsmSubmissions) {
                _snackbarMessage.value = "OSM-Upload ist in Optionen → OpenStreetMap ausgeschaltet"
                return@launch
            }
            val res = app.radarRepository.submitSpeedZoneToOsm(zone, settings.value.osmContributorSignature)
            _snackbarMessage.value = res.fold(
                onSuccess = { "Schild-Korrektur an OpenStreetMap gemeldet (Hinweis #$it)" },
                onFailure = { "OSM-Upload fehlgeschlagen: ${it.message}" }
            )
        }
    }

    fun scanCalendarBridgeNow() {
        viewModelScope.launch {
            val handled = app.calendarCommandBridge.scanAndConsumePendingEvents(
                includeFallbackSweep = true,
                manualTrigger = true
            )
            val diag = app.calendarCommandBridge.status.value.lastDiagnostic
            _snackbarMessage.value = if (handled > 0) {
                "$handled [SlowSole]-Kalenderbefehl(e) verarbeitet"
            } else {
                diag ?: "Keine neuen [SlowSole]-Termine im Kalender gefunden"
            }
        }
    }

    fun showNotice(message: String) {
        _snackbarMessage.value = message
    }

    fun retryOsmSubmission(camera: RadarCamera) {
        viewModelScope.launch {
            if (!settings.value.allowOsmSubmissions) {
                _snackbarMessage.value = "OSM-Upload ist in Optionen → OpenStreetMap ausgeschaltet"
                return@launch
            }
            val res = app.radarRepository.submitFixedCameraToOsm(camera, settings.value.osmContributorSignature)
            _snackbarMessage.value = res.fold(
                onSuccess = { "Erfolgreich an OpenStreetMap gemeldet (Hinweis #$it)" },
                onFailure = { "OSM-Upload fehlgeschlagen: ${it.message}" }
            )
        }
    }

    fun refreshOsmAroundCurrentPosition() {
        viewModelScope.launch {
            val loc = drivingState.value.currentLocation ?: demoState.value.currentLocation
            val res = app.radarRepository.forceRefreshAround(loc.latitude, loc.longitude)
            _snackbarMessage.value = res.fold(
                onSuccess = { "OpenStreetMap Kachel (15×15 km) aktualisiert ($it Blitzer)" },
                onFailure = { "OSM-Abruf fehlgeschlagen: ${it.message}" }
            )
        }
    }

    fun clearOsmCache() {
        viewModelScope.launch {
            app.radarRepository.clearOsmCache()
            _snackbarMessage.value = "OSM-Cache geleert"
        }
    }

    // --- Settings & Audio Previews ---
    fun toggleCarDevice(device: CarBluetoothDevice) {
        viewModelScope.launch {
            app.settingsRepository.toggleCarDevice(device, settings.value.savedCarDevices)
        }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { app.settingsRepository.setThemeMode(mode) }
    fun setAutoStartOnBluetoothEnabled(enabled: Boolean) =
        viewModelScope.launch { app.settingsRepository.setAutoStartOnBluetoothEnabled(enabled) }
    fun setGeneralThreshold(pct: Double) = viewModelScope.launch { app.settingsRepository.setGeneralThresholdPercent(pct) }
    fun setRadarThreshold(pct: Double) = viewModelScope.launch { app.settingsRepository.setRadarThresholdPercent(pct) }
    fun setRadarDistance(meters: Double) = viewModelScope.launch { app.settingsRepository.setRadarDistanceMeters(meters) }
    fun setEnableOverlay(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setEnableOverlay(enabled) }
    fun setAlwaysOnDimmedSignOverlay(enabled: Boolean) =
        viewModelScope.launch { app.settingsRepository.setAlwaysOnDimmedSignOverlay(enabled) }
    fun setEnableVibration(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setEnableVibration(enabled) }
    fun setEnableSound(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setEnableSound(enabled) }
    fun setStage1Sound(id: String) = viewModelScope.launch { app.settingsRepository.setStage1SoundId(id) }
    fun setStage2Sound(id: String) = viewModelScope.launch { app.settingsRepository.setStage2SoundId(id) }
    fun setAudioOutput(mode: AudioOutputMode) = viewModelScope.launch { app.settingsRepository.setAudioOutputMode(mode) }
    fun setCalendarBridgeEnabled(enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setCalendarBridgeEnabled(enabled)
        if (enabled) app.calendarCommandBridge.triggerScan()
    }
    fun setCalendarBridgeAutoDelete(enabled: Boolean) =
        viewModelScope.launch { app.settingsRepository.setCalendarBridgeAutoDelete(enabled) }
    fun setDefaultConstructionLengthMeters(meters: Double) =
        viewModelScope.launch { app.settingsRepository.setDefaultConstructionLengthMeters(meters) }
    fun setDefaultReportedRadarType(type: RadarType) = viewModelScope.launch { app.settingsRepository.setDefaultReportedRadarType(type) }
    fun setAutoFetchOsm(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setAutoFetchOsmEnabled(enabled) }
    fun setAllowOsmSubmissions(enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setAllowOsmSubmissions(enabled)
        if (!enabled) {
            val discarded = app.radarRepository.discardPendingOsmSubmissions()
            _snackbarMessage.value = if (discarded > 0) {
                "OSM-Upload aus – $discarded offene Meldungen bleiben lokal"
            } else {
                "OSM-Upload aus – feste Blitzer bleiben nur lokal"
            }
        } else {
            _snackbarMessage.value = "OSM-Upload an – feste Blitzer werden an OpenStreetMap gemeldet"
        }
    }
    fun setOsmSignature(sig: String) = viewModelScope.launch { app.settingsRepository.setOsmContributorSignature(sig) }
    fun setShowDemoTab(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setShowDemoTab(enabled) }
    fun setHausmeisterEnabled(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setHausmeisterEnabled(enabled) }
    fun verifyBackroomLogin(username: String, password: String): Boolean = backroomAuthStore.verify(username, password)
    fun updateBackroomPassword(password: String): Boolean {
        val updated = backroomAuthStore.updatePassword(password)
        _snackbarMessage.value = if (updated) "Backroom-Passwort geändert" else "Das Passwort muss mindestens vier Zeichen haben"
        return updated
    }
    fun addHausmeisterNote(screen: String, text: String, attachments: List<String> = emptyList()) = viewModelScope.launch { hausmeisterStore.add(screen, text, attachments) }
    fun updateHausmeisterNote(id: Long, text: String) = viewModelScope.launch { hausmeisterStore.update(id, text) }
    fun deleteHausmeisterNote(id: Long) = viewModelScope.launch { hausmeisterStore.delete(id) }
    fun clearHausmeister(clearNotes: Boolean, clearScreenshots: Boolean, clearTroubles: Boolean) = viewModelScope.launch { hausmeisterStore.clear(clearNotes, clearScreenshots, clearTroubles) }
    fun clearTroubles() = viewModelScope.launch { hausmeisterStore.clear(clearNotes = false, clearScreenshots = false, clearTroubles = true) }
    suspend fun exportHausmeisterZip(): java.io.File = hausmeisterStore.exportZip()
    suspend fun importHausmeisterScreenshot(stream: java.io.InputStream, extension: String): String? = hausmeisterStore.importScreenshot(stream, extension)
    fun hausmeisterTroublesText(): String = hausmeisterStore.troublesText()
    fun setRgbModeEnabled(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setRgbModeEnabled(enabled) }

    fun setThemePalettes(config: ThemePaletteConfig) = viewModelScope.launch {
        app.settingsRepository.setThemePalettes(config)
        app.testTrackSimulator.updateSettings(settings.value)
    }

    fun resetThemePalettes() = viewModelScope.launch {
        app.settingsRepository.setThemePalettes(null)
        _snackbarMessage.value = "Farben auf Standard zurückgesetzt"
    }

    fun exitRgbMode() = viewModelScope.launch {
        app.settingsRepository.setRgbModeEnabled(false)
        _snackbarMessage.value = "RGB-Modus beendet – Einstellungen gespeichert"
    }

    fun previewSound(soundId: String) {
        app.alertAudioPlayer.playAlertSound(
            soundId = soundId,
            outputMode = settings.value.audioOutputMode,
            speedLimitKmh = 80,
            radarDistanceMeters = 350
        )
    }

    fun testAudioRouting() {
        val mode = settings.value.audioOutputMode
        val label = if (mode == AudioOutputMode.PHONE_SPEAKER) {
            "Test über den Handy-Lautsprecher"
        } else {
            "Test über das Bluetooth-Autoradio"
        }
        app.alertAudioPlayer.speakGerman(label, mode)
    }

    fun getTestTrackSamples() = app.testTrackSimulator.trackSamples
    fun getTestTrackZones() = app.testTrackSimulator.zones
}
