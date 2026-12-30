package com.slowsole.app.tools

import com.slowsole.app.SlowSoleApplication
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.ParsedRadarCommand
import com.slowsole.app.domain.voice.RadarCommandAction
import com.slowsole.app.domain.voice.RadarPlacementOffset
import com.slowsole.app.service.LiveRadarReporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Structured result returned by SlowSole's open tool-call interface
 * (Android 16 AppFunctions, Deep-Links, Broadcast Intents, Gemini-Automatik).
 */
data class RadarToolResult(
    val success: Boolean,
    val messageDe: String,
    val speedLimitKmh: Int? = null,
    val deletedCount: Int = 0
)

/**
 * Central open tool-call facade for SlowSole.
 * Any external caller (Gemini AppFunctions, Google Assistant / Deep-Link, Bixby, Tasker,
 * Gemini-Automatik, or the in-app mic button) routes through these structured methods.
 */
object SlowSoleRadarTools {

    fun canAcceptReport(app: SlowSoleApplication): Boolean {
        val hasLiveFix = app.liveBreadcrumbBuffer.latest() != null ||
            app.drivingStateHolder.state.value.currentLocation != null
        val demoRunning = app.testTrackSimulator.state.value.isRunning
        return hasLiveFix || demoRunning
    }

    /**
     * Converts structured tool parameters (as supplied by Gemini / AppFunctions / Intent extras)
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
        speakConfirmation: Boolean = true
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
        speakConfirmation: Boolean = true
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
        speakConfirmation: Boolean = true
    ): RadarToolResult {
        val settings = app.settingsRepository.settingsFlow.first()
        val parsed = GermanRadarCommandParser.parse(rawText, settings.defaultReportedRadarType)
        if (!parsed.isExecutableCommand) {
            return RadarToolResult(
                success = false,
                messageDe = "Kein gültiger Blitzer-Befehl erkannt."
            )
        }
        return executeParsedCommand(app, parsed, speakConfirmation)
    }

    suspend fun executeParsedCommand(
        app: SlowSoleApplication,
        parsed: ParsedRadarCommand,
        speakConfirmation: Boolean = true
    ): RadarToolResult {
        val settings = app.settingsRepository.settingsFlow.first()
        val hasLiveFix = app.liveBreadcrumbBuffer.latest() != null ||
            app.drivingStateHolder.state.value.currentLocation != null
        val useDemo = !hasLiveFix && app.testTrackSimulator.state.value.isRunning

        val result = withContext(Dispatchers.IO) {
            if (useDemo) {
                val msg = app.testTrackSimulator.reportRadarOnDemoTrack(parsed.rawTranscript, settings)
                RadarToolResult(
                    success = true,
                    messageDe = msg,
                    speedLimitKmh = parsed.speedLimitKmh ?: app.testTrackSimulator.state.value.currentSpeedLimitKmh,
                    deletedCount = if (parsed.isDeleteCommand) parsed.action.deleteCount else 0
                )
            } else {
                val msg = LiveRadarReporter.report(app, parsed)
                val ok = msg != LiveRadarReporter.NO_FIX_MESSAGE
                RadarToolResult(
                    success = ok,
                    messageDe = msg,
                    speedLimitKmh = parsed.speedLimitKmh ?: app.drivingStateHolder.state.value.currentSpeedLimitKmh,
                    deletedCount = if (parsed.isDeleteCommand && ok) parsed.action.deleteCount else 0
                )
            }
        }

        if (speakConfirmation && settings.enableSound) {
            app.alertAudioPlayer.speakGerman(result.messageDe, settings.audioOutputMode)
        }
        return result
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
