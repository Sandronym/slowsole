package com.slowsole.app.data.osm

import com.slowsole.app.domain.model.BoundingBox
import com.slowsole.app.domain.osm.OverpassResponseParser
import com.slowsole.app.domain.osm.OverpassTilePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class OverpassApiClient(
    private val httpClient: OkHttpClient = defaultClient()
) {
    private val endpoints = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.openstreetmap.fr/api/interpreter"
    )

    suspend fun fetchTile(bbox: BoundingBox, fetchedAtMs: Long = System.currentTimeMillis()): Result<OverpassTilePayload> =
        withContext(Dispatchers.IO) {
            val query = buildTileQuery(bbox)
            var lastError: Throwable? = null

            for (endpoint in endpoints) {
                try {
                    val body = FormBody.Builder().add("data", query).build()
                    val request = Request.Builder()
                        .url(endpoint)
                        .header("User-Agent", USER_AGENT)
                        .header("Accept", "application/json")
                        .post(body)
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = IOException("Overpass HTTP ${response.code} ($endpoint)")
                            return@use
                        }
                        val payloadStr = response.body.string()
                        if (payloadStr.isBlank()) {
                            lastError = IOException("Leere Overpass-Antwort ($endpoint)")
                            return@use
                        }
                        val parsed = OverpassResponseParser.parse(payloadStr, fetchedAtMs)
                        return@withContext Result.success(parsed)
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            Result.failure(lastError ?: IOException("Overpass API nicht erreichbar"))
        }

    companion object {
        const val USER_AGENT = "SlowSole/1.0 (Android; OSM Speed & Radar Assistant)"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        fun buildTileQuery(bbox: BoundingBox): String {
            val box = String.format(
                Locale.US,
                "%.5f,%.5f,%.5f,%.5f",
                bbox.south,
                bbox.west,
                bbox.north,
                bbox.east
            )
            return """
                [out:json][timeout:25];
                (
                  node["highway"="speed_camera"]($box);
                  relation["type"="enforcement"]["enforcement"~"^(maxspeed|average_speed|traffic_signals)$"]($box);
                );
                out body geom qt;
                way["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|motorway_link|trunk_link|primary_link|secondary_link)$"]["maxspeed"]($box);
                out geom qt;
            """.trimIndent()
        }
    }
}
