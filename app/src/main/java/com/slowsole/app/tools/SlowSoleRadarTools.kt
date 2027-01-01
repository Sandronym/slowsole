package com.slowsole.app.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.SpeedLimitZoneKind
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.voice.RadarCommandAction
import com.slowsole.app.domain.voice.RadarPlacementOffset
import com.slowsole.app.service.LiveRadarReporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Structured result returned by SlowSole's open tool-call interface
 * (Android 16 AppFunctions, Deep-Links, Broadcast Intents).
 */
data class RadarToolResult(
    val success: Boolean,
    val messageDe: String,
    val radarId: String? = null,
    val radarTypeDe: String? = null,
    val placementDe: String? = null,
    val speedLimitKmh: Int? = null,
    val zoneLengthMeters: Double? = null,
    val expiresInHours: Int? = null,
    val deletedCount: Int = 0,
    val driveMode: String = "inactive"
)

/**
 * Snapshot of current driving / demo state and latest user-reported camera so Gemini can verify
 * whether SlowSole is actively tracking and confirm the most recent saved entry.
 */
data class DrivingRadarStatusResult(
    val isActive: Boolean,
    val driveMode: String,
    val currentSpeedKmh: Int,
    val currentSpeedLimitKmh: Int?,
    val userReportedCount: Int,
    val latestReportedSummary: String?
)

/**
 * Central open tool-call facade for SlowSole.
 * Gemini (via Android 16 AppFunctions / Google Connected Apps), Deep-Links, and automation intents
 * all execute through these verified, structured methods.
 */
object SlowSoleRadarTools {

    fun canAcceptReport(app: SlowSoleApplication): Boolean {
        val hasLiveFix = app.liveBreadcrumbBuffer.latest() != null ||
            app.drivingStateHolder.state.value.currentLocation != null
        val demoRunning = app.testTrackSimulator.state.value.isRunning
        return hasLiveFix || demoRunning
    }

    /**
     * Converts structured tool parameters (supplied by Gemini AppFunctions / Deep-Links / Intents)
     * into a validated [ParsedRadarCommand].
     */
    fun buildStructuredCommand(
        radarTypeRaw: String? = null,
        distanceMeters: Int? = null,
        directionRaw: String? = null,
        speedLimitKmh: Int? = null,
        commandText: String? = null,
        defaultType: RadarType = RadarType.MOBILE
    ): ParsedRadarCommand {
        if (!commandText.isNullOrBlank()) {
            val fromText = GermanRadarCommandParser.parse(commandText, defaultType)
            if (fromText.isExecutableCommand) {
                val mergedType = parseRadarTypeOrNull(radarTypeRaw) ?: fromText.radarType
                val mergedPlacement = buildPlacementOrNull(distanceMeters, directionRaw) ?: fromText.placement
                val mergedLimit = speedLimitKmh?.takeIf { it in 10..200 } ?: fromText.speedLimitKmh
                return fromText.copy(
                    radarType = mergedType,
                    placement = mergedPlacement,
                    speedLimitKmh = mergedLimit
                )
            }
        }

        val resolvedType = parseRadarTypeOrNull(radarTypeRaw) ?: defaultType
        val resolvedPlacement = buildPlacementOrNull(distanceMeters, directionRaw) ?: RadarPlacementOffset.Here
        val resolvedLimit = speedLimitKmh?.takeIf { it in 10..200 }
        val syntheticTranscript = buildString {
            append(resolvedType.displayNameDe)
            when (resolvedPlacement) {
                is RadarPlacementOffset.BehindMeters -> append(" vor ${resolvedPlacement.meters.toInt()} m")
                is RadarPlacementOffset.AheadMeters -> append(" in ${resolvedPlacement.meters.toInt()} m")
                RadarPlacementOffset.Here -> append(" hier")
            }
            if (resolvedLimit != null) append(" für $resolvedLimit km/h")
        }
        return ParsedRadarCommand(
            rawTranscript = commandText?.takeIf { it.isNotBlank() } ?: syntheticTranscript,
            radarType = resolvedType,
            placement = resolvedPlacement,
            speedLimitKmh = resolvedLimit,
            recognizedKeywords = true,
            isPlausibleRadarReport = true,
            action = RadarCommandAction.REPORT
        )
    }

    suspend fun reportRadar(
        app: SlowSoleApplication,
        radarTypeRaw: String? = null,
        distanceMeters: Int? = null,
        directionRaw: String? = null,
        speedLimitKmh: Int? = null,
        commandText: String? = null,
        speakConfirmation: Boolean = false
    ): RadarToolResult {
        val settings = app.settingsRepository.settingsFlow.first()
        val parsed = buildStructuredCommand(
            radarTypeRaw = radarTypeRaw,
            distanceMeters = distanceMeters,
            directionRaw = directionRaw,
            speedLimitKmh = speedLimitKmh,
            commandText = commandText,
            defaultType = settings.defaultReportedRadarType
        )
        return executeParsedCommand(app, parsed, speakConfirmation)
    }

    suspend fun deleteRecentRadars(
        app: SlowSoleApplication,
        count: Int = 1,
        speakConfirmation: Boolean = false
    ): RadarToolResult {
        val clamped = count.coerceIn(1, 2)
        val action = if (clamped >= 2) RadarCommandAction.DELETE_LAST_TWO else RadarCommandAction.DELETE_LAST
        val parsed = ParsedRadarCommand(
            rawTranscript = if (clamped >= 2) "Lösche die letzten $clamped Blitzer" else "Lösche den letzten Blitzer",
            radarType = RadarType.MOBILE,
            placement = RadarPlacementOffset.Here,
            speedLimitKmh = null,
            recognizedKeywords = true,
            isPlausibleRadarReport = false,
            action = action
        )
        return executeParsedCommand(app, parsed, speakConfirmation)
    }

    suspend fun executeNaturalCommand(
        app: SlowSoleApplication,
        rawText: String,
        speakConfirmation: Boolean = false,
        referenceTimestampMs: Long? = null
    ): RadarToolResult {
        val settings = app.settingsRepository.settingsFlow.first()
        val parsed = GermanRadarCommandParser.parse(rawText, settings.defaultReportedRadarType)
        if (!parsed.isExecutableCommand) {
            return RadarToolResult(
                success = false,
                messageDe = "Kein gültiger Blitzer- oder Tempolimit-Befehl erkannt."
            )
        }
        return executeParsedCommand(
            app = app,
            parsed = parsed,
            speakConfirmation = speakConfirmation,
            referenceTimestampMs = referenceTimestampMs
        )
    }

    suspend fun reportSpeedLimitZone(
        app: SlowSoleApplication,
        speedLimitKmh: Int,
        kindRaw: String? = null,
        lengthMeters: Int? = null,
        startOffsetMeters: Int? = null,
        startDirectionRaw: String? = null,
        commandText: String? = null,
        speakConfirmation: Boolean = false
    ): RadarToolResult {
        val kind = when (kindRaw?.trim()?.lowercase()) {
            "fixed", "correction", "korrektur", "schild", "fest", "permanent" -> SpeedLimitZoneKind.FIXED_CORRECTION
            else -> SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
        }
        val placement = buildPlacementOrNull(startOffsetMeters, startDirectionRaw) ?: RadarPlacementOffset.Here
        val resolvedLength = lengthMeters?.coerceIn(50, 50_000)?.toDouble() ?: when (kind) {
            SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION -> SpeedLimitZone.DEFAULT_CONSTRUCTION_LENGTH_METERS
            SpeedLimitZoneKind.FIXED_CORRECTION -> SpeedLimitZone.DEFAULT_CORRECTION_LENGTH_METERS
        }
        val parsed = ParsedRadarCommand(
            rawTranscript = commandText?.takeIf { it.isNotBlank() }
                ?: "${kind.displayNameDe} $speedLimitKmh km/h für ${resolvedLength.toInt()} m",
            radarType = RadarType.MOBILE,
            placement = placement,
            speedLimitKmh = speedLimitKmh.coerceIn(10, 200),
            recognizedKeywords = true,
            isPlausibleRadarReport = false,
            action = RadarCommandAction.REPORT_SPEED_ZONE,
            speedZoneKind = kind,
            zoneLengthMeters = resolvedLength
        )
        return executeParsedCommand(app, parsed, speakConfirmation)
    }

    suspend fun endSpeedLimitZone(
        app: SlowSoleApplication,
        kindRaw: String? = null,
        speakConfirmation: Boolean = false
    ): RadarToolResult {
        val kind = when (kindRaw?.trim()?.lowercase()) {
            "fixed", "correction", "korrektur", "schild", "fest" -> SpeedLimitZoneKind.FIXED_CORRECTION
            "temporary", "construction", "baustelle", "temporär", "temporaer" -> SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION
            else -> null
        }
        val parsed = ParsedRadarCommand(
            rawTranscript = "Baustelle Ende",
            radarType = RadarType.MOBILE,
            placement = RadarPlacementOffset.Here,
            speedLimitKmh = null,
            recognizedKeywords = true,
            isPlausibleRadarReport = false,
            action = RadarCommandAction.DELETE_SPEED_ZONE,
            speedZoneKind = kind
        )
        return executeParsedCommand(app, parsed, speakConfirmation)
    }

    suspend fun getDrivingAndRadarStatus(app: SlowSoleApplication): DrivingRadarStatusResult =
        withContext(Dispatchers.IO) {
            val driving = app.drivingStateHolder.state.value
            val demo = app.testTrackSimulator.state.value
            val hasLiveFix = app.liveBreadcrumbBuffer.latest() != null || driving.currentLocation != null

            when {
                hasLiveFix -> {
                    val userCameras = app.radarRepository.allCamerasFlow.first()
                        .filter { it.source == RadarSource.USER_MOBILE_24H || it.source == RadarSource.USER_FIXED_OSM }
                    val latest = userCameras.maxByOrNull { it.createdAtMs }
                    DrivingRadarStatusResult(
                        isActive = true,
                        driveMode = "live",
                        currentSpeedKmh = driving.currentSpeedKmh.roundToInt(),
                        currentSpeedLimitKmh = driving.currentSpeedLimitKmh,
                        userReportedCount = userCameras.size,
                        latestReportedSummary = latest?.let { cam ->
                            val limit = cam.speedLimitKmh?.let { "Tempo $it" } ?: "ohne Tempolimit"
                            "${cam.type.displayNameDe} ($limit)"
                        }
                    )
                }

                demo.isRunning -> {
                    val latestDemo = demo.trackRadars.lastOrNull { it.source != RadarSource.DEMO }
                    DrivingRadarStatusResult(
                        isActive = true,
                        driveMode = "demo",
                        currentSpeedKmh = demo.currentSpeedKmh.roundToInt(),
                        currentSpeedLimitKmh = demo.currentSpeedLimitKmh,
                        userReportedCount = demo.userAddedRadarCount,
                        latestReportedSummary = latestDemo?.let { cam ->
                            val limit = cam.speedLimitKmh?.let { "Tempo $it" } ?: "ohne Tempolimit"
                            "${cam.type.displayNameDe} ($limit)"
                        }
                    )
                }

                else -> {
                    val userCameras = app.radarRepository.allCamerasFlow.first()
                        .filter { it.source == RadarSource.USER_MOBILE_24H || it.source == RadarSource.USER_FIXED_OSM }
                    val latest = userCameras.maxByOrNull { it.createdAtMs }
                    DrivingRadarStatusResult(
                        isActive = false,
                        driveMode = "inactive",
                        currentSpeedKmh = 0,
                        currentSpeedLimitKmh = null,
                        userReportedCount = userCameras.size,
                        latestReportedSummary = latest?.let { cam ->
                            val limit = cam.speedLimitKmh?.let { "Tempo $it" } ?: "ohne Tempolimit"
                            "${cam.type.displayNameDe} ($limit)"
                        }
                    )
                }
            }
        }

    suspend fun executeParsedCommand(
        app: SlowSoleApplication,
        parsed: ParsedRadarCommand,
        speakConfirmation: Boolean = false,
        referenceTimestampMs: Long? = null
    ): RadarToolResult {
        val settings = app.settingsRepository.settingsFlow.first()
        val hasLiveFix = app.liveBreadcrumbBuffer.latest() != null ||
            app.drivingStateHolder.state.value.currentLocation != null
        val useDemo = !hasLiveFix && app.testTrackSimulator.state.value.isRunning

        val placementLabel = formatPlacementDe(parsed.placement)
        val expiresHours = when {
            parsed.isDeleteCommand || parsed.isSpeedZoneDelete -> null
            parsed.isSpeedZoneReport ->
                if (parsed.speedZoneKind == SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION) 24 else null
            parsed.radarType == RadarType.MOBILE -> 24
            else -> null
        }

        val result = withContext(Dispatchers.IO) {
            if (useDemo) {
                val beforeCount = app.testTrackSimulator.state.value.userAddedRadarCount
                val beforeZoneCount = app.testTrackSimulator.state.value.customSpeedZones.size
                val msg = app.testTrackSimulator.reportRadarOnDemoTrack(parsed.rawTranscript, settings, preParsed = parsed)
                val afterState = app.testTrackSimulator.state.value
                when {
                    parsed.isSpeedZoneDelete -> {
                        val deletedZones = (beforeZoneCount - afterState.customSpeedZones.size).coerceAtLeast(0)
                        RadarToolResult(
                            success = deletedZones > 0,
                            messageDe = msg,
                            deletedCount = deletedZones,
                            driveMode = "demo"
                        )
                    }
                    parsed.isSpeedZoneReport -> {
                        val newestZone = afterState.customSpeedZones.lastOrNull()
                        RadarToolResult(
                            success = newestZone != null,
                            messageDe = msg,
                            radarId = newestZone?.id,
                            radarTypeDe = newestZone?.kind?.displayNameDe,
                            placementDe = placementLabel,
                            speedLimitKmh = newestZone?.speedLimitKmh ?: parsed.speedLimitKmh,
                            zoneLengthMeters = newestZone?.lengthMeters ?: parsed.zoneLengthMeters,
                            expiresInHours = expiresHours,
                            deletedCount = 0,
                            driveMode = "demo"
                        )
                    }
                    else -> {
                        val deleted = if (parsed.isDeleteCommand) (beforeCount - afterState.userAddedRadarCount).coerceAtLeast(0) else 0
                        val newestDemoCam = afterState.trackRadars.lastOrNull { it.source != RadarSource.DEMO }
                        val ok = if (parsed.isDeleteCommand) deleted > 0 else true
                        RadarToolResult(
                            success = ok,
                            messageDe = msg,
                            radarId = if (!parsed.isDeleteCommand) newestDemoCam?.id else null,
                            radarTypeDe = if (!parsed.isDeleteCommand) parsed.radarType.displayNameDe else null,
                            placementDe = if (!parsed.isDeleteCommand) placementLabel else null,
                            speedLimitKmh = if (!parsed.isDeleteCommand) {
                                parsed.speedLimitKmh ?: afterState.currentSpeedLimitKmh
                            } else {
                                null
                            },
                            expiresInHours = expiresHours,
                            deletedCount = deleted,
                            driveMode = "demo"
                        )
                    }
                }
            } else {
                when {
                    parsed.isSpeedZoneDelete -> {
                        val latest = app.liveBreadcrumbBuffer.latest()
                            ?: app.drivingStateHolder.state.value.currentLocation
                        val deletedZones = app.radarRepository.deleteActiveOrRecentSpeedZone(
                            currentLocation = latest,
                            preferredKind = parsed.speedZoneKind
                        )
                        RadarToolResult(
                            success = deletedZones.isNotEmpty(),
                            messageDe = parsed.buildSpeedZoneDeleteConfirmation(deletedZones.size),
                            deletedCount = deletedZones.size,
                            driveMode = if (hasLiveFix) "live" else "inactive"
                        )
                    }

                    parsed.isSpeedZoneReport -> {
                        val latest = resolveLiveOrLastKnownLocation(app)
                        if (latest == null) {
                            RadarToolResult(
                                success = false,
                                messageDe = LiveRadarReporter.NO_FIX_MESSAGE,
                                driveMode = "inactive"
                            )
                        } else {
                            val zoneRes = app.radarRepository.reportSpeedLimitZone(
                                command = parsed,
                                breadcrumbBuffer = app.liveBreadcrumbBuffer,
                                fallbackLocation = latest,
                                contributorSignature = settings.osmContributorSignature,
                                allowOsmSubmission = settings.allowOsmSubmissions,
                                isDemoMode = false,
                                defaultConstructionLengthMeters = settings.defaultConstructionLengthMeters,
                                referenceTimestampMs = referenceTimestampMs
                            )
                            RadarToolResult(
                                success = true,
                                messageDe = zoneRes.confirmationSpeechDe,
                                radarId = zoneRes.zone.id,
                                radarTypeDe = zoneRes.zone.kind.displayNameDe,
                                placementDe = placementLabel,
                                speedLimitKmh = zoneRes.zone.speedLimitKmh,
                                zoneLengthMeters = zoneRes.zone.lengthMeters,
                                expiresInHours = expiresHours,
                                deletedCount = 0,
                                driveMode = "live"
                            )
                        }
                    }

                    parsed.isDeleteCommand -> {
                        val deletedCameras = app.radarRepository.deleteMostRecentUserRadars(parsed.action.deleteCount)
                        val msg = parsed.buildDeleteConfirmation(deletedCameras.size)
                        RadarToolResult(
                            success = deletedCameras.isNotEmpty(),
                            messageDe = msg,
                            deletedCount = deletedCameras.size,
                            driveMode = if (hasLiveFix) "live" else "inactive"
                        )
                    }

                    else -> {
                        val latest = resolveLiveOrLastKnownLocation(app)
                        if (latest == null) {
                            RadarToolResult(
                                success = false,
                                messageDe = LiveRadarReporter.NO_FIX_MESSAGE,
                                driveMode = "inactive"
                            )
                        } else {
                            val reportRes = app.radarRepository.reportRadar(
                                command = parsed,
                                breadcrumbBuffer = app.liveBreadcrumbBuffer,
                                fallbackLocation = latest,
                                currentRoadSpeedLimitKmh = app.drivingStateHolder.state.value.currentSpeedLimitKmh,
                                contributorSignature = settings.osmContributorSignature,
                                allowOsmSubmission = settings.allowOsmSubmissions,
                                isDemoMode = false,
                                referenceTimestampMs = referenceTimestampMs
                            )
                            RadarToolResult(
                                success = true,
                                messageDe = reportRes.confirmationSpeechDe,
                                radarId = reportRes.camera.id,
                                radarTypeDe = reportRes.camera.type.displayNameDe,
                                placementDe = placementLabel,
                                speedLimitKmh = reportRes.camera.speedLimitKmh,
                                expiresInHours = expiresHours,
                                deletedCount = 0,
                                driveMode = "live"
                            )
                        }
                    }
                }
            }
        }

        if (speakConfirmation && settings.enableSound) {
            app.alertAudioPlayer.speakGerman(result.messageDe, settings.audioOutputMode)
        }
        return result
    }

    /**
     * Resolves the freshest live GPS fix, falling back to Android's cached FusedLocation lastLocation
     * (fast, < 20 ms) so reports right after drive start or while SlowSole is open never stall.
     */
    @SuppressLint("MissingPermission")
    private suspend fun resolveLiveOrLastKnownLocation(app: SlowSoleApplication): GeoPoint? {
        app.liveBreadcrumbBuffer.latest()?.let { return it }
        app.drivingStateHolder.state.value.currentLocation?.let { return it }
        val hasPerm = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return null
        return withTimeoutOrNull(1_200L) {
            suspendCancellableCoroutine<GeoPoint?> { cont ->
                runCatching {
                    LocationServices.getFusedLocationProviderClient(app).lastLocation
                        .addOnSuccessListener { loc ->
                            val pt = loc?.let {
                                GeoPoint(
                                    latitude = it.latitude,
                                    longitude = it.longitude,
                                    bearingDegrees = if (it.hasBearing()) it.bearing else null,
                                    speedKmh = if (it.hasSpeed()) (it.speed * 3.6f).coerceAtLeast(0f) else 0f,
                                    timestampMs = it.time.takeIf { t -> t > 0L } ?: System.currentTimeMillis()
                                )
                            }
                            if (cont.isActive) cont.resume(pt)
                        }
                        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    private fun formatPlacementDe(placement: RadarPlacementOffset): String = when (placement) {
        RadarPlacementOffset.Here -> "aktuelle Position"
        is RadarPlacementOffset.BehindMeters -> "${placement.meters.toInt()} m zurück"
        is RadarPlacementOffset.AheadMeters -> "${placement.meters.toInt()} m voraus"
    }

    private fun parseRadarTypeOrNull(raw: String?): RadarType? = when (raw?.trim()?.lowercase()) {
        "mobile", "mobil", "mobiler", "anhänger", "anhaenger", "stativ" -> RadarType.MOBILE
        "fixed", "fest", "fester", "stationär", "stationaer" -> RadarType.FIXED
        "red_light", "redlight", "ampel", "ampelblitzer", "rotlicht" -> RadarType.RED_LIGHT
        "section_control", "section", "streckenradar", "abschnittskontrolle" -> RadarType.SECTION_CONTROL
        else -> null
    }

    private fun buildPlacementOrNull(distanceMeters: Int?, directionRaw: String?): RadarPlacementOffset? {
        val dir = directionRaw?.trim()?.lowercase()
        val dist = distanceMeters?.coerceIn(5, 2_000)?.toDouble()
        return when {
            dir == "here" || dir == "hier" -> RadarPlacementOffset.Here
            dir == "ahead" || dir == "voraus" || dir == "in" -> {
                if (dist != null) RadarPlacementOffset.AheadMeters(dist) else RadarPlacementOffset.Here
            }
            dir == "behind" || dir == "zurück" || dir == "zurueck" || dir == "vor" || dir == "vorbei" -> {
                RadarPlacementOffset.BehindMeters(dist ?: 50.0)
            }
            dist != null -> RadarPlacementOffset.BehindMeters(dist)
            else -> null
        }
    }
}
