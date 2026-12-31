package com.slowsole.app.simulation

import com.slowsole.app.audio.AlertAudioPlayer
import com.slowsole.app.audio.AlertVibrator
import com.slowsole.app.data.repository.RadarRepository
import com.slowsole.app.data.settings.UserSettings
import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.ActiveSpeedLimitMatch
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarMatch
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.SpeedLimitSignExtension
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.domain.service.GpsPowerMode
import com.slowsole.app.domain.service.GpsPowerPolicy
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.warning.SpeedWarningEngine
import com.slowsole.app.overlay.WarningOverlayManager
import com.slowsole.app.tools.CalendarCommandBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class DemoZone(
    val startMeters: Double,
    val endMeters: Double,
    val speedLimitKmh: Int,
    val titleDe: String
)

data class DemoTrackPoint(
    val distanceMeters: Double,
    val latitude: Double,
    val longitude: Double,
    val bearingDegrees: Float,
    val speedLimitKmh: Int,
    val zoneTitleDe: String
)

data class DemoSimulationState(
    val isRunning: Boolean = false,
    val autopilotEnabled: Boolean = true,
    val distanceMeters: Double = 0.0,
    val totalLengthMeters: Double = TestTrackSimulator.TOTAL_TRACK_METERS,
    val manualSpeedKmh: Float = 55f,
    val currentSpeedKmh: Float = 0f,
    val currentSpeedLimitKmh: Int = 50,
    val signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE,
    val activeSpeedZone: ActiveSpeedLimitMatch? = null,
    val currentZoneTitleDe: String = "Innerorts (50 km/h)",
    val currentBearingDegrees: Float = 0f,
    val currentLocation: GeoPoint = GeoPoint(48.1351, 11.5820),
    val overspeedPercent: Double = 0.0,
    val warningLevel: WarningLevel = WarningLevel.NONE,
    val warningReason: String = "Bereit – starte die Teststrecke ohne Auto",
    val nearestRadar: RadarMatch? = null,
    val gpsPowerMode: GpsPowerMode = GpsPowerMode.DRIVING,
    val trackRadars: List<RadarCamera> = emptyList(),
    val customSpeedZones: List<SpeedLimitZone> = emptyList(),
    val userAddedRadarCount: Int = 0,
    val useRealOverlayAndAlerts: Boolean = true,
    val eventLog: List<String> = emptyList()
)

/**
 * Interactive virtual test-track simulator (6.2 km curved loop) that feeds the EXACT SAME
 * [SpeedWarningEngine], [GpsBreadcrumbBuffer], [GpsPowerPolicy], [WarningOverlayManager],
 * [AlertAudioPlayer], [AlertVibrator], and [GermanRadarCommandParser] pipeline as real driving.
 */
class TestTrackSimulator(
    private val radarRepository: RadarRepository,
    private val overlayManager: WarningOverlayManager,
    private val audioPlayer: AlertAudioPlayer,
    private val vibrator: AlertVibrator,
    private val calendarCommandBridge: CalendarCommandBridge? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null

    private val warningEngine = SpeedWarningEngine()
    private val powerPolicy = GpsPowerPolicy()
    private val breadcrumbBuffer = GpsBreadcrumbBuffer()

    val zones: List<DemoZone> = listOf(
        DemoZone(0.0, 900.0, 50, "Innerorts · Wohngebiet (50)"),
        DemoZone(900.0, 2_100.0, 70, "Ausfallstraße · Kurve (70)"),
        DemoZone(2_100.0, 3_900.0, 100, "Schnellstraße · Landstraße (100)"),
        DemoZone(3_900.0, 5_200.0, 80, "Baustelle · Gefälle (80)"),
        DemoZone(5_200.0, TOTAL_TRACK_METERS, 50, "Ortseinfahrt · Ampel (50)")
    )

    val trackSamples: List<DemoTrackPoint> = generateCurvedTrackSamples()

    private var customRadars: MutableList<RadarCamera> = mutableListOf()
    private var customSpeedZones: MutableList<SpeedLimitZone> = mutableListOf()
    private val baseRadars: List<RadarCamera> = createBaseTrackRadars()
    private var latestSettings: UserSettings = UserSettings()
    private var simTimeMs: Long = 0L

    private val _state = MutableStateFlow(
        DemoSimulationState(
            currentLocation = sampleAt(0.0).toGeoPoint(0f, 0L),
            trackRadars = baseRadars
        )
    )
    val state: StateFlow<DemoSimulationState> = _state.asStateFlow()

    fun updateSettings(settings: UserSettings) {
        latestSettings = settings
        overlayManager.updateSignPalette(settings.themePalettes?.sign ?: com.slowsole.app.ui.theme.SignPalette.Default)
        if (_state.value.useRealOverlayAndAlerts && _state.value.isRunning) {
            overlayManager.updateSettings(
                enabled = settings.enableOverlay,
                alwaysOnDimmed = settings.alwaysOnDimmedSignOverlay
            )
        }
    }

    fun start(settings: UserSettings) {
        latestSettings = settings
        if (_state.value.isRunning) return
        if (simTimeMs == 0L) {
            simTimeMs = System.currentTimeMillis()
            seedInitialBreadcrumb(sampleAt(_state.value.distanceMeters))
        }
        _state.value = _state.value.copy(isRunning = true)
        calendarCommandBridge?.start("demo")
        if (_state.value.useRealOverlayAndAlerts) {
            overlayManager.startSession(alwaysOnDimmed = settings.alwaysOnDimmedSignOverlay)
        }
        appendLog("Testfahrt gestartet (${if (_state.value.autopilotEnabled) "Autopilot" else "Manuell"})")

        loopJob?.cancel()
        loopJob = scope.launch {
            while (isActive && _state.value.isRunning) {
                stepSimulation(TICK_MS)
                delay(TICK_MS)
            }
        }
    }

    fun pause() {
        loopJob?.cancel()
        loopJob = null
        calendarCommandBridge?.stop("demo")
        overlayManager.hide()
        vibrator.cancel()
        _state.value = _state.value.copy(isRunning = false)
        appendLog("Testfahrt pausiert")
    }

    fun reset() {
        loopJob?.cancel()
        loopJob = null
        calendarCommandBridge?.stop("demo")
        overlayManager.hide()
        vibrator.cancel()
        warningEngine.reset()
        powerPolicy.reset()
        breadcrumbBuffer.clear()
        customRadars.clear()
        customSpeedZones.clear()
        simTimeMs = 0L
        val startSample = sampleAt(0.0)
        _state.value = DemoSimulationState(
            isRunning = false,
            autopilotEnabled = _state.value.autopilotEnabled,
            useRealOverlayAndAlerts = _state.value.useRealOverlayAndAlerts,
            currentLocation = startSample.toGeoPoint(0f, 0L),
            trackRadars = baseRadars,
            customSpeedZones = emptyList(),
            eventLog = listOf("Teststrecke zurückgesetzt (6,2 km · 4 voreingestellte Radare)")
        )
    }

    fun setAutopilot(enabled: Boolean) {
        _state.value = _state.value.copy(autopilotEnabled = enabled)
        appendLog(if (enabled) "Autopilot aktiviert" else "Manuelle Geschwindigkeitssteuerung aktiv")
    }

    fun setManualSpeed(speedKmh: Float) {
        _state.value = _state.value.copy(
            autopilotEnabled = false,
            manualSpeedKmh = speedKmh.coerceIn(0f, 160f)
        )
    }

    fun setUseRealOverlayAndAlerts(enabled: Boolean) {
        _state.value = _state.value.copy(useRealOverlayAndAlerts = enabled)
        if (!enabled) {
            overlayManager.hide()
            vibrator.cancel()
        }
    }

    /**
     * Rewinds 300 m along the test track so after reporting a new radar ("vor 100 Metern")
     * the user can immediately drive towards it and verify Stage 2 Radar Alert triggers!
     */
    fun rewindMeters(meters: Double = 300.0) {
        val currentDist = _state.value.distanceMeters
        val newDist = (currentDist - meters).coerceAtLeast(0.0)
        warningEngine.reset()
        breadcrumbBuffer.clear()
        // Rebuild short breadcrumb trail leading up to newDist so subsequent "vor X m" works cleanly
        val trailStart = (newDist - 250.0).coerceAtLeast(0.0)
        var d = trailStart
        while (d <= newDist) {
            val s = sampleAt(d)
            breadcrumbBuffer.record(s.toGeoPoint(_state.value.currentSpeedKmh, simTimeMs))
            d += 15.0
        }
        val sample = sampleAt(newDist)
        _state.value = _state.value.copy(
            distanceMeters = newDist,
            currentSpeedLimitKmh = sample.speedLimitKmh,
            currentZoneTitleDe = sample.zoneTitleDe,
            currentLocation = sample.toGeoPoint(_state.value.currentSpeedKmh, simTimeMs),
            warningLevel = WarningLevel.NONE
        )
        appendLog("300 m zurückgespult → Position ${newDist.toInt()} m (ideal zum Prüfen neu gemeldeter Blitzer)")
    }

    /**
     * Processes a spoken, calendar-bridged, or typed German command directly on the test track using
     * the exact same parser, GPS breadcrumb backtracking, and confirmation text as live driving.
     */
    suspend fun reportRadarOnDemoTrack(
        rawCommand: String,
        settings: UserSettings,
        preParsed: ParsedRadarCommand? = null
    ): String {
        latestSettings = settings
        val parsed = preParsed ?: GermanRadarCommandParser.parse(rawCommand, settings.defaultReportedRadarType)
        val currentSample = sampleAt(_state.value.distanceMeters)
        val fallbackLoc = currentSample.toGeoPoint(_state.value.currentSpeedKmh, System.currentTimeMillis())

        if (parsed.isSpeedZoneDelete) {
            val active = GeoMath.findActiveSpeedLimitZone(
                lat = fallbackLoc.latitude,
                lon = fallbackLoc.longitude,
                headingDegrees = fallbackLoc.bearingDegrees,
                zones = customSpeedZones,
                nowMs = System.currentTimeMillis()
            )?.zone
            val target = active
                ?: parsed.speedZoneKind?.let { k -> customSpeedZones.lastOrNull { it.kind == k } }
                ?: customSpeedZones.lastOrNull()
            val deletedCount = if (target != null && customSpeedZones.remove(target)) 1 else 0
            _state.value = _state.value.copy(
                customSpeedZones = customSpeedZones.toList(),
                signExtension = SpeedLimitSignExtension.NONE,
                activeSpeedZone = null
            )
            val confirmation = parsed.buildSpeedZoneDeleteConfirmation(deletedCount)
            appendLog("Tempolimit: $confirmation")
            return confirmation
        }

        if (parsed.isSpeedZoneReport) {
            val res = radarRepository.reportSpeedLimitZone(
                command = parsed,
                breadcrumbBuffer = breadcrumbBuffer,
                fallbackLocation = fallbackLoc,
                contributorSignature = settings.osmContributorSignature,
                allowOsmSubmission = false,
                isDemoMode = true,
                defaultConstructionLengthMeters = settings.defaultConstructionLengthMeters
            )
            customSpeedZones.add(res.zone)
            val matchNow = GeoMath.findActiveSpeedLimitZone(
                lat = fallbackLoc.latitude,
                lon = fallbackLoc.longitude,
                headingDegrees = fallbackLoc.bearingDegrees,
                zones = customSpeedZones,
                nowMs = System.currentTimeMillis()
            )
            _state.value = _state.value.copy(
                customSpeedZones = customSpeedZones.toList(),
                currentSpeedLimitKmh = matchNow?.zone?.speedLimitKmh ?: _state.value.currentSpeedLimitKmh,
                signExtension = matchNow?.zone?.toSignExtension() ?: _state.value.signExtension,
                activeSpeedZone = matchNow
            )
            appendLog("Tempolimit: ${res.confirmationSpeechDe}")
            return res.confirmationSpeechDe
        }

        if (parsed.isDeleteCommand) {
            val deleted = ArrayList<RadarCamera>()
            repeat(parsed.action.deleteCount) {
                if (customRadars.isNotEmpty()) {
                    deleted.add(customRadars.removeAt(customRadars.lastIndex))
                }
            }
            _state.value = _state.value.copy(
                trackRadars = baseRadars + customRadars,
                userAddedRadarCount = customRadars.size
            )
            val confirmation = parsed.buildDeleteConfirmation(deleted.size)
            appendLog("Gelöscht: $confirmation")
            return confirmation
        }

        val result = radarRepository.reportRadar(
            command = parsed,
            breadcrumbBuffer = breadcrumbBuffer,
            fallbackLocation = fallbackLoc,
            currentRoadSpeedLimitKmh = currentSample.speedLimitKmh,
            contributorSignature = settings.osmContributorSignature,
            allowOsmSubmission = false,
            isDemoMode = true
        )

        customRadars.add(result.camera)
        val allRadars = baseRadars + customRadars
        _state.value = _state.value.copy(
            trackRadars = allRadars,
            userAddedRadarCount = customRadars.size
        )
        appendLog("Gemeldet: ${result.confirmationSpeechDe}")
        return result.confirmationSpeechDe
    }

    private fun stepSimulation(dtMs: Long) {
        simTimeMs += dtMs
        val current = _state.value
        val sampleBefore = sampleAt(current.distanceMeters)
        val targetSpeedKmh = if (current.autopilotEnabled) {
            autopilotSpeedProfileKmh(current.distanceMeters, sampleBefore.speedLimitKmh)
        } else {
            current.manualSpeedKmh
        }

        val metersDelta = (targetSpeedKmh / 3.6) * (dtMs / 1000.0)
        var nextDist = current.distanceMeters + metersDelta
        if (nextDist >= TOTAL_TRACK_METERS) {
            nextDist -= TOTAL_TRACK_METERS
            warningEngine.reset()
            appendLog("Neue Testrunde gestartet (inkl. deiner selbst gemeldeten Blitzer)")
        }

        val sample = sampleAt(nextDist)
        val geoPoint = sample.toGeoPoint(targetSpeedKmh, simTimeMs)
        breadcrumbBuffer.record(geoPoint)

        val powerChanged = powerPolicy.onLocationUpdate(geoPoint)
        if (powerChanged != null) {
            appendLog("GPS-Modus gewechselt: ${powerChanged.displayNameDe}")
        }

        val allRadars = baseRadars + customRadars
        val customActiveZone = GeoMath.findActiveSpeedLimitZone(
            lat = geoPoint.latitude,
            lon = geoPoint.longitude,
            headingDegrees = geoPoint.bearingDegrees,
            zones = customSpeedZones,
            nowMs = simTimeMs
        )
        // Built-in demo construction stretch (3900..5200 m) also displays the construction sign extension
        val builtInConstructionMatch = if (customActiveZone == null && nextDist in 3_900.0..5_200.0) {
            ActiveSpeedLimitMatch(
                zone = SpeedLimitZone(
                    id = "demo_builtin_construction",
                    startLat = geoPoint.latitude,
                    startLon = geoPoint.longitude,
                    endLat = geoPoint.latitude,
                    endLon = geoPoint.longitude,
                    headingDegrees = geoPoint.bearingDegrees,
                    lengthMeters = 1_300.0,
                    speedLimitKmh = 80,
                    kind = SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION,
                    source = RadarSource.DEMO,
                    label = "Demo-Baustelle (80)",
                    createdAtMs = simTimeMs
                ),
                distanceToCorridorMeters = 0.0,
                remainingMeters = (5_200.0 - nextDist).coerceAtLeast(0.0)
            )
        } else {
            null
        }
        val activeSpeedZone = customActiveZone ?: builtInConstructionMatch

        val evaluation = warningEngine.evaluate(
            location = geoPoint,
            roadSpeedLimitKmh = sample.speedLimitKmh,
            radars = allRadars,
            config = latestSettings.toWarningConfig(),
            nowMs = simTimeMs,
            activeSpeedZone = activeSpeedZone
        )

        if (current.useRealOverlayAndAlerts) {
            overlayManager.update(
                evaluation = evaluation,
                enabled = latestSettings.enableOverlay,
                alwaysOnDimmed = latestSettings.alwaysOnDimmedSignOverlay
            )
            if (evaluation.shouldTriggerAlert) {
                if (latestSettings.enableVibration) {
                    vibrator.vibrateFor(evaluation.level)
                }
                if (latestSettings.enableSound) {
                    val soundId = if (evaluation.level == WarningLevel.RADAR_ALERT) {
                        latestSettings.stage2SoundId
                    } else {
                        latestSettings.stage1SoundId
                    }
                    audioPlayer.playAlertSound(
                        soundId = soundId,
                        outputMode = latestSettings.audioOutputMode,
                        speedLimitKmh = evaluation.speedLimitKmh,
                        radarDistanceMeters = evaluation.nearestRadar?.distanceMeters?.roundToInt()
                    )
                }
            }
        }

        if (evaluation.shouldTriggerAlert) {
            val tag = if (evaluation.level == WarningLevel.RADAR_ALERT) "STUFE 2 RADAR" else "STUFE 1 TEMPO"
            appendLog("[$tag] ${evaluation.reason}")
        }

        _state.value = _state.value.copy(
            distanceMeters = nextDist,
            currentSpeedKmh = targetSpeedKmh,
            currentSpeedLimitKmh = evaluation.speedLimitKmh ?: sample.speedLimitKmh,
            signExtension = evaluation.signExtension,
            activeSpeedZone = evaluation.activeSpeedZone,
            currentZoneTitleDe = customActiveZone?.zone?.label ?: sample.zoneTitleDe,
            currentBearingDegrees = sample.bearingDegrees,
            currentLocation = geoPoint,
            overspeedPercent = evaluation.overspeedPercent,
            warningLevel = evaluation.level,
            warningReason = evaluation.reason,
            nearestRadar = evaluation.nearestRadar,
            gpsPowerMode = powerPolicy.mode(),
            trackRadars = allRadars,
            customSpeedZones = customSpeedZones.toList()
        )
    }

    /**
     * Realistic autopilot speed script showcasing every feature automatically:
     * - 0..220 m: normal 50 km/h
     * - 220..700 m: 57 km/h (+14% -> triggers Stage 1, then Stage 2 approaching Radar #1 at 650 m!)
     * - 900..1900 m: 72 km/h (+2.8% -> approaches Radar #2 at 1850 m SILENTLY because <= 5%!)
     * - 2100..3150 m: 108 km/h (+8% -> Stage 2 triggers <= 500 m before Mobile Radar #3 at 3100 m!)
     * - 3150..3900 m: 114 km/h (+14% -> Stage 1 general overspeed on open stretch, ideal to add a new radar!)
     * - 3900..4850 m: 87 km/h (+8.7% -> Stage 2 for Fixed Radar #4 at 4800 m!)
     * - 5400..5520 m: brief stop at traffic light (0 km/h) then 48 km/h back to start.
     */
    private fun autopilotSpeedProfileKmh(distMeters: Double, limitKmh: Int): Float = when {
        distMeters < 180.0 -> 48f
        distMeters < 720.0 -> 57f // +14% over 50 -> Stage 1 & Stage 2 on Radar 1
        distMeters < 900.0 -> 50f
        distMeters < 1_920.0 -> 72f // +2.8% over 70 -> passes Radar 2 SILENTLY (<= 5%!)
        distMeters < 2_100.0 -> 79f // +12.8% over 70 -> Stage 1 subtle warning
        distMeters < 3_180.0 -> 108f // +8% over 100 -> Stage 2 on Mobile Radar 3
        distMeters < 3_900.0 -> 114f // +14% over 100 -> Stage 1 + open stretch to add new radar
        distMeters < 4_880.0 -> 87f // +8.75% over 80 -> Stage 2 on Fixed Radar 4
        distMeters < 5_400.0 -> 52f
        else -> limitKmh.toFloat()
    }

    private fun seedInitialBreadcrumb(start: DemoTrackPoint) {
        breadcrumbBuffer.clear()
        breadcrumbBuffer.record(start.toGeoPoint(0f, simTimeMs))
    }

    private fun appendLog(entry: String) {
        val current = _state.value.eventLog
        _state.value = _state.value.copy(
            eventLog = (listOf(entry) + current).take(20)
        )
    }

    fun sampleAt(distanceMeters: Double): DemoTrackPoint {
        val clamped = ((distanceMeters % TOTAL_TRACK_METERS) + TOTAL_TRACK_METERS) % TOTAL_TRACK_METERS
        val idx = ((clamped / SAMPLE_STEP_METERS).toInt()).coerceIn(0, trackSamples.lastIndex)
        return trackSamples[idx]
    }

    private fun createBaseTrackRadars(): List<RadarCamera> {
        val now = System.currentTimeMillis()
        fun cameraAt(
            id: String,
            distM: Double,
            limit: Int,
            type: RadarType,
            source: RadarSource,
            label: String,
            ttlMs: Long? = null
        ): RadarCamera {
            val pt = sampleAt(distM)
            return RadarCamera(
                id = id,
                latitude = pt.latitude,
                longitude = pt.longitude,
                speedLimitKmh = limit,
                type = type,
                source = source,
                directionDegrees = pt.bearingDegrees,
                label = label,
                createdAtMs = now,
                expiresAtMs = ttlMs?.let { now + it },
                osmSyncStatus = OsmSyncStatus.NOT_APPLICABLE
            )
        }
        return listOf(
            cameraAt("demo_fixed_1", 650.0, 50, RadarType.FIXED, RadarSource.DEMO, "Stationär Innerorts (650 m)"),
            cameraAt("demo_redlight_2", 1_850.0, 70, RadarType.RED_LIGHT, RadarSource.DEMO, "Ampel-/Tempo-Blitzer (1.850 m)"),
            cameraAt(
                "demo_mobile_3",
                3_100.0,
                100,
                RadarType.MOBILE,
                RadarSource.DEMO,
                "Mobiler Anhänger 24h (3.100 m)",
                ttlMs = RadarCamera.MOBILE_TTL_MS
            ),
            cameraAt("demo_fixed_4", 4_800.0, 80, RadarType.FIXED, RadarSource.DEMO, "Baustellen-Blitzer (4.800 m)")
        )
    }

    private fun generateCurvedTrackSamples(): List<DemoTrackPoint> {
        // Closed smooth oval/kidney loop (~6.2 km perimeter) centered near Munich (48.1351, 11.5820)
        val centerLat = 48.1351
        val centerLon = 11.5820
        val count = (TOTAL_TRACK_METERS / SAMPLE_STEP_METERS).toInt()
        val rawCoords = ArrayList<Pair<Double, Double>>(count)

        val metersPerDegLat = 111_320.0
        val metersPerDegLon = 111_320.0 * cos(Math.toRadians(centerLat))

        for (i in 0 until count) {
            val theta = (2.0 * PI * i) / count
            // Smooth curvy driving track (~1.1 km x 0.85 km with gentle S-bend indentation)
            val rx = 1_050.0 + 140.0 * sin(2.0 * theta)
            val ry = 820.0 + 90.0 * cos(3.0 * theta)
            val eastM = rx * sin(theta)
            val northM = ry * cos(theta)
            rawCoords.add((centerLat + northM / metersPerDegLat) to (centerLon + eastM / metersPerDegLon))
        }

        val samples = ArrayList<DemoTrackPoint>(count)
        for (i in 0 until count) {
            val curr = rawCoords[i]
            val next = rawCoords[(i + 1) % count]
            val distM = i * SAMPLE_STEP_METERS
            val bearing = GeoMath.initialBearingDegrees(curr.first, curr.second, next.first, next.second).toFloat()
            val zone = zones.firstOrNull { distM >= it.startMeters && distM < it.endMeters } ?: zones.last()
            samples.add(
                DemoTrackPoint(
                    distanceMeters = distM,
                    latitude = curr.first,
                    longitude = curr.second,
                    bearingDegrees = bearing,
                    speedLimitKmh = zone.speedLimitKmh,
                    zoneTitleDe = zone.titleDe
                )
            )
        }
        return samples
    }

    private fun DemoTrackPoint.toGeoPoint(speedKmh: Float, timestampMs: Long): GeoPoint = GeoPoint(
        latitude = latitude,
        longitude = longitude,
        bearingDegrees = bearingDegrees,
        speedKmh = speedKmh,
        timestampMs = timestampMs
    )

    companion object {
        const val TOTAL_TRACK_METERS = 6_200.0
        private const val SAMPLE_STEP_METERS = 10.0
        private const val TICK_MS = 350L
    }
}
