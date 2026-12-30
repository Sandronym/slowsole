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
 * Structured response returned to Android 16 system AI agents (such as Google Gemini).
 *
 * @property success Whether the radar report or deletion succeeded.
 * @property message Human-readable German confirmation or error message.
 * @property speedLimitKmh Effective speed limit in km/h if known.
 * @property deletedCount Number of user-reported speed cameras deleted (for delete calls).
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class RadarToolResponse(
    val success: Boolean,
    val message: String,
    val speedLimitKmh: Int? = null,
    val deletedCount: Int = 0
)

/**
 * Official Android 16 Jetpack AppFunctions entry point so Gemini / Google Assistant can directly
 * invoke SlowSole speed-camera tools with structured arguments.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "SlowSoleAppFunctionService",
    appFunctionXmlFileName = "slowsole_app_functions"
)
abstract class BaseSlowSoleAppFunctionService : AppFunctionService() {

    /**
     * Reports a new speed camera (Blitzer / Radar) in SlowSole relative to the driver's current
     * GPS position and driving track.
     *
     * @param radarType Camera type: "mobile" (24h local), "fixed" (permanent), "red_light", or "section_control".
     * @param distanceMeters Optional distance in meters from the current position (e.g. 100 or 200).
     * @param direction Position relative to driving direction: "behind" (passed already, e.g. "vor 100 m"),
     *   "ahead" (upcoming, e.g. "in 100 m"), or "here" (current location).
     * @param speedLimitKmh Optional speed limit in km/h (e.g. 50, 70, 80, 100, 120).
     * @param commandText Optional original German spoken sentence as fallback context.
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
        val res = SlowSoleRadarTools.reportRadar(
            app = app,
            radarTypeRaw = radarType,
            distanceMeters = distanceMeters,
            directionRaw = direction,
            speedLimitKmh = speedLimitKmh,
            commandText = commandText,
            speakConfirmation = true
        )
        return RadarToolResponse(
            success = res.success,
            message = res.messageDe,
            speedLimitKmh = res.speedLimitKmh,
            deletedCount = res.deletedCount
        )
    }

    /**
     * Deletes the most recently reported user speed camera entry (or the last two entries) in SlowSole.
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
            speakConfirmation = true
        )
        return RadarToolResponse(
            success = res.success,
            message = res.messageDe,
            speedLimitKmh = res.speedLimitKmh,
            deletedCount = res.deletedCount
        )
    }
}
