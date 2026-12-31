package com.slowsole.app.data.osm

import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.SpeedLimitZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

data class OsmNoteResult(
    val noteId: Long,
    val noteUrl: String
)

/**
 * Submits user-reported stationary speed cameras to OpenStreetMap via the public OSM Notes API 0.6.
 * No proprietary backend server required; OSM contributors & bots pick up structured highway=speed_camera notes.
 */
class OsmNoteSubmissionClient(
    private val httpClient: OkHttpClient = OverpassApiClient.defaultClient()
) {
    suspend fun submitFixedCameraNote(
        camera: RadarCamera,
        contributorSignature: String
    ): Result<OsmNoteResult> = postNote(
        lat = camera.latitude,
        lon = camera.longitude,
        text = buildNoteText(camera, contributorSignature)
    )

    suspend fun submitSpeedLimitCorrectionNote(
        zone: SpeedLimitZone,
        contributorSignature: String
    ): Result<OsmNoteResult> = postNote(
        lat = zone.startLat,
        lon = zone.startLon,
        text = buildSpeedLimitCorrectionNoteText(zone, contributorSignature)
    )

    private suspend fun postNote(
        lat: Double,
        lon: Double,
        text: String
    ): Result<OsmNoteResult> = withContext(Dispatchers.IO) {
        try {
            val body = FormBody.Builder()
                .add("lat", String.format(Locale.US, "%.6f", lat))
                .add("lon", String.format(Locale.US, "%.6f", lon))
                .add("text", text)
                .build()

            val request = Request.Builder()
                .url("https://api.openstreetmap.org/api/0.6/notes.json")
                .header("User-Agent", OverpassApiClient.USER_AGENT)
                .header("Accept", "application/json")
                .post(body)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body.string()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("OSM API HTTP ${response.code}: ${raw.take(160)}")
                    )
                }
                val json = JSONObject(raw)
                val noteId = json.optJSONObject("properties")?.optLong("id", -1L) ?: -1L
                if (noteId <= 0L) {
                    return@withContext Result.failure(IOException("OSM Note-ID konnte nicht gelesen werden"))
                }
                Result.success(
                    OsmNoteResult(
                        noteId = noteId,
                        noteUrl = "https://www.openstreetmap.org/note/$noteId"
                    )
                )
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    companion object {
        fun buildNoteText(camera: RadarCamera, signature: String): String {
            val osmTagHint = when (camera.type) {
                RadarType.RED_LIGHT -> "highway=speed_camera / enforcement=traffic_signals"
                RadarType.SECTION_CONTROL -> "type=enforcement + enforcement=average_speed"
                else -> "highway=speed_camera"
            }
            val speedPart = camera.speedLimitKmh?.let { "\nmaxspeed=$it" } ?: ""
            val dirPart = camera.directionDegrees?.let { "\ndirection=${it.toInt()}" } ?: ""
            val labelPart = camera.label?.takeIf { it.isNotBlank() }?.let { "\nHinweis: $it" } ?: ""
            return "Stationärer Blitzer gemeldet via SlowSole ($signature)\n" +
                "Vorgeschlagene Tags: $osmTagHint$speedPart$dirPart$labelPart\n" +
                "#slowsole #speed_camera"
        }

        fun buildSpeedLimitCorrectionNoteText(zone: SpeedLimitZone, signature: String): String {
            val dirPart = zone.headingDegrees?.let { "\nFahrtrichtung: ${it.toInt()}°" } ?: ""
            val labelPart = zone.label?.takeIf { it.isNotBlank() }?.let { "\nHinweis: $it" } ?: ""
            return "Tempolimit-Korrektur gemeldet via SlowSole ($signature)\n" +
                "Vorgeschlagener Tag: maxspeed=${zone.speedLimitKmh} (Beginn an dieser Position, ca. ${zone.lengthMeters.toInt()} m)$dirPart$labelPart\n" +
                "#slowsole #maxspeed"
        }

        fun buildOsmMapUrl(lat: Double, lon: Double): String =
            String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=17/%.6f/%.6f", lat, lon, lat, lon)
    }
}
