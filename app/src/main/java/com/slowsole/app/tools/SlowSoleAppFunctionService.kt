package com.slowsole.app.tools

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionIntValueConstraint
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.appfunctions.AppFunctionStringValueConstraint
import com.slowsole.app.SlowSoleApplication

/**
 * Structured verification response returned to Gemini / Android 16 system AI agents.
 *
 * @property success True if the speed camera was saved or deleted in SlowSole; false if no active GPS/Demo drive or nothing to delete.
 * @property message Concise German confirmation or failure reason.
 * @property radarId Internal ID of the newly saved camera when [success] is true on a report call.
 * @property radarType German display label of the saved camera type (e.g. "Mobiler Blitzer (24h)", "Fester Blitzer").
 * @property placementDescription Relative position along the GPS track (e.g. "100 m zurück", "200 m voraus", "aktuelle Position").
 * @property speedLimitKmh Confirmed speed limit in km/h stored on the camera, if available.
 * @property expiresInHours Lifetime in hours for mobile cameras (24), or null for permanent cameras.
 * @property deletedCount Actual number of user-reported speed cameras deleted.
 * @property driveMode Active SlowSole mode used: "live", "demo", or "inactive".
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class RadarToolResponse(
    val success: Boolean,
    val message: String,
    val radarId: String? = null,
    val radarType: String? = null,
    val placementDescription: String? = null,
    val speedLimitKmh: Int? = null,
    val expiresInHours: Int? = null,
    val deletedCount: Int = 0,
    val driveMode: String
)

/**
 * Current driving and user-reported speed camera status in SlowSole for verification by Gemini.
 *
 * @property isActive True when SlowSole has an active live GPS drive or a running Demo test track.
 * @property driveMode "live", "demo", or "inactive".
 * @property currentSpeedKmh Current vehicle speed in km/h.
 * @property currentSpeedLimitKmh Current road speed limit in km/h if known.
 * @property userReportedCount Total number of active user-reported speed cameras.
 * @property latestReportedSummary Short summary of the most recently reported user camera, if any.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class DrivingStatusResponse(
    val isActive: Boolean,
    val driveMode: String,
    val currentSpeedKmh: Int,
    val currentSpeedLimitKmh: Int? = null,
    val userReportedCount: Int = 0,
    val latestReportedSummary: String? = null
)

/**
 * Official Android 16 Jetpack AppFunctions entry point for Google Play & Google Connected Apps Console.
 * Lets Gemini report, delete, and verify speed cameras directly in SlowSole without opening UI,
 * without accessibility services, and without an in-app voice model.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "SlowSoleAppFunctionService",
    appFunctionXmlFileName = "slowsole_app_functions"
)
abstract class BaseSlowSoleAppFunctionService : AppFunctionService() {

    /**
     * Reports a new speed camera (Blitzer / Radar) in SlowSole relative to the driver's current
     * GPS track (or running Demo test track). Always inspect [RadarToolResponse.success] and speak
     * a short German confirmation with the confirmed fields.
     *
     * @param radarType Camera type: "mobile" (24h local, default when unspecified), "fixed" (permanent),
     *   "red_light" (Ampelblitzer), or "section_control" (Streckenradar).
     * @param distanceMeters Optional distance in meters from current position (e.g. 100 or 200).
     * @param direction Position relative to travel direction: "behind" (passed already, e.g. "vor 100 m"),
     *   "ahead" (upcoming, e.g. "in 100 m"), or "here" (current location).
     * @param speedLimitKmh Optional speed limit in km/h (e.g. 50, 70, 80, 100, 120). Falls back to current road limit if omitted.
     * @param commandText Optional original German spoken text as fallback context.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun reportSpeedCamera(
        @AppFunctionStringValueConstraint(enumValues = ["mobile", "fixed", "red_light", "section_control"])
        radarType: String? = null,
        distanceMeters: Int? = null,
        @AppFunctionStringValueConstraint(enumValues = ["behind", "ahead", "here"])
        direction: String? = null,
        speedLimitKmh: Int? = null,
        commandText: String? = null
    ): RadarToolResponse {
        val app = application as SlowSoleApplication
        // speakConfirmation = false so Gemini itself speaks the short confirmation without audio overlap.
        val res = SlowSoleRadarTools.reportRadar(
            app = app,
            radarTypeRaw = radarType,
            distanceMeters = distanceMeters,
            directionRaw = direction,
            speedLimitKmh = speedLimitKmh,
            commandText = commandText,
            speakConfirmation = false
        )
        return RadarToolResponse(
            success = res.success,
            message = res.messageDe,
            radarId = res.radarId,
            radarType = res.radarTypeDe,
            placementDescription = res.placementDe,
            speedLimitKmh = res.speedLimitKmh,
            expiresInHours = res.expiresInHours,
            deletedCount = res.deletedCount,
            driveMode = res.driveMode
        )
    }

    /**
     * Deletes the most recently reported user speed camera (1) or the last two entries (2) in SlowSole.
     * Only deletes user-reported cameras; OpenStreetMap cameras are never deleted.
     *
     * @param count Number of recent user-reported speed cameras to delete (1 or 2).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun deleteRecentSpeedCameras(
        @AppFunctionIntValueConstraint(enumValues = [1, 2])
        count: Int = 1
    ): RadarToolResponse {
        val app = application as SlowSoleApplication
        val res = SlowSoleRadarTools.deleteRecentRadars(
            app = app,
            count = count,
            speakConfirmation = false
        )
        return RadarToolResponse(
            success = res.success,
            message = res.messageDe,
            radarId = res.radarId,
            radarType = res.radarTypeDe,
            placementDescription = res.placementDe,
            speedLimitKmh = res.speedLimitKmh,
            expiresInHours = res.expiresInHours,
            deletedCount = res.deletedCount,
            driveMode = res.driveMode
        )
    }

    /**
     * Reports a temporary construction speed limit ("Baustelle", 24h) or a permanent speed-sign
     * correction (e.g. a stationary sign starting earlier than mapped in OpenStreetMap).
     *
     * @param speedLimitKmh Active speed limit in km/h (e.g. 50, 60, 70, 80, 100).
     * @param zoneKind "temporary" for 24h construction zones (default) or "fixed" for permanent sign corrections.
     * @param lengthMeters Optional zone length in meters (default 2000 m for construction, 800 m for fixed correction).
     * @param startOffsetMeters Optional distance offset in meters where the sign starts (e.g. 200 for "200 m früher").
     * @param startDirection "here" (default), "behind" ("früher / vor X m"), or "ahead" ("in X m").
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun reportSpeedLimitZone(
        speedLimitKmh: Int,
        @AppFunctionStringValueConstraint(enumValues = ["temporary", "fixed"])
        zoneKind: String? = null,
        lengthMeters: Int? = null,
        startOffsetMeters: Int? = null,
        @AppFunctionStringValueConstraint(enumValues = ["here", "behind", "ahead"])
        startDirection: String? = null
    ): RadarToolResponse {
        val app = application as SlowSoleApplication
        val res = SlowSoleRadarTools.reportSpeedLimitZone(
            app = app,
            speedLimitKmh = speedLimitKmh,
            kindRaw = zoneKind,
            lengthMeters = lengthMeters,
            startOffsetMeters = startOffsetMeters,
            startDirectionRaw = startDirection,
            speakConfirmation = false
        )
        return RadarToolResponse(
            success = res.success,
            message = res.messageDe,
            radarId = res.radarId,
            radarType = res.radarTypeDe,
            placementDescription = res.placementDe,
            speedLimitKmh = res.speedLimitKmh,
            expiresInHours = res.expiresInHours,
            deletedCount = res.deletedCount,
            driveMode = res.driveMode
        )
    }

    /**
     * Ends and removes the currently active or most recent construction speed limit or sign correction.
     *
     * @param zoneKind Optional filter: "temporary" (Baustelle) or "fixed" (Schild-Korrektur).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun endSpeedLimitZone(
        @AppFunctionStringValueConstraint(enumValues = ["temporary", "fixed"])
        zoneKind: String? = null
    ): RadarToolResponse {
        val app = application as SlowSoleApplication
        val res = SlowSoleRadarTools.endSpeedLimitZone(
            app = app,
            kindRaw = zoneKind,
            speakConfirmation = false
        )
        return RadarToolResponse(
            success = res.success,
            message = res.messageDe,
            radarId = res.radarId,
            radarType = res.radarTypeDe,
            placementDescription = res.placementDe,
            speedLimitKmh = res.speedLimitKmh,
            expiresInHours = res.expiresInHours,
            deletedCount = res.deletedCount,
            driveMode = res.driveMode
        )
    }

    /**
     * Returns whether SlowSole currently has an active GPS drive or Demo session, current speed and
     * speed limit, and the latest user-reported speed camera so Gemini can verify saved entries.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getDrivingAndRadarStatus(): DrivingStatusResponse {
        val app = application as SlowSoleApplication
        val status = SlowSoleRadarTools.getDrivingAndRadarStatus(app)
        return DrivingStatusResponse(
            isActive = status.isActive,
            driveMode = status.driveMode,
            currentSpeedKmh = status.currentSpeedKmh,
            currentSpeedLimitKmh = status.currentSpeedLimitKmh,
            userReportedCount = status.userReportedCount,
            latestReportedSummary = status.latestReportedSummary
        )
    }
}
