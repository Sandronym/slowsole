package com.slowsole.app.domain.osm

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.OsmSyncStatus
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.RoadSpeedSegment
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class OverpassTilePayload(
    val cameras: List<RadarCamera>,
    val roadSegments: List<RoadSpeedSegment>
)

/**
 * Pure Kotlin parser for OpenStreetMap Overpass API JSON responses.
 * Extracts:
 * - Fixed speed cameras (`node["highway"="speed_camera"]`)
 * - Enforcement relations (`relation["type"="enforcement"]`) with automatic direction derivation
 * - Road ways with `maxspeed` geometry (`way["highway"]["maxspeed"]`)
 */
object OverpassResponseParser {

    fun parse(jsonString: String, fetchedAtMs: Long): OverpassTilePayload {
        val root = JSONObject(jsonString)
        val elements = root.optJSONArray("elements") ?: return OverpassTilePayload(emptyList(), emptyList())

        val nodeCoords = HashMap<Long, Pair<Double, Double>>()
        val nodeTags = HashMap<Long, JSONObject>()
        val cameraById = LinkedHashMap<String, RadarCamera>()
        val roads = ArrayList<RoadSpeedSegment>()
        val enforcementRelations = ArrayList<JSONObject>()

        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val type = el.optString("type")
            val id = el.optLong("id", -1L)
            val tags = el.optJSONObject("tags")

            when (type) {
                "node" -> {
                    if (el.has("lat") && el.has("lon")) {
                        val lat = el.getDouble("lat")
                        val lon = el.getDouble("lon")
                        nodeCoords[id] = lat to lon
                        if (tags != null) nodeTags[id] = tags

                        if (tags != null && tags.optString("highway") == "speed_camera") {
                            val cameraId = "osm_node_$id"
                            val camKind = when {
                                tags.optString("speed_camera").contains("traffic_signals", ignoreCase = true) ||
                                    tags.optString("note").contains("rotlicht", ignoreCase = true) -> RadarType.RED_LIGHT
                                else -> RadarType.FIXED
                            }
                            cameraById[cameraId] = RadarCamera(
                                id = cameraId,
                                latitude = lat,
                                longitude = lon,
                                speedLimitKmh = parseMaxSpeedKmh(tags.optString("maxspeed")),
                                type = camKind,
                                source = RadarSource.OSM,
                                directionDegrees = parseDirectionDegrees(tags.optString("direction")),
                                label = tags.optString("name").ifBlank { tags.optString("ref").ifBlank { null } },
                                createdAtMs = fetchedAtMs,
                                expiresAtMs = null,
                                osmSyncStatus = OsmSyncStatus.SYNCED
                            )
                        }
                    }
                }

                "way" -> {
                    if (tags != null) {
                        val rawSpeed = tags.optString("maxspeed")
                            .ifBlank { tags.optString("maxspeed:forward") }
                            .ifBlank { tags.optString("maxspeed:backward") }
                        val parsedLimit = parseMaxSpeedKmh(rawSpeed)
                        val geometry = el.optJSONArray("geometry")
                        if (parsedLimit != null && geometry != null && geometry.length() >= 2) {
                            val pts = parseGeometry(geometry)
                            if (pts.size >= 2) {
                                roads.add(
                                    RoadSpeedSegment(
                                        id = "osm_way_$id",
                                        points = pts,
                                        speedLimitKmh = parsedLimit,
                                        roadName = tags.optString("name").ifBlank { tags.optString("ref").ifBlank { null } },
                                        maxSpeedRaw = rawSpeed
                                    )
                                )
                            }
                        }
                    }
                }

                "relation" -> {
                    if (tags != null && tags.optString("type") == "enforcement") {
                        enforcementRelations.add(el)
                    }
                }
            }
        }

        // Enrich or add cameras from `type=enforcement` relations (provides accurate direction & red-light/section type)
        for (rel in enforcementRelations) {
            val relId = rel.optLong("id", -1L)
            val tags = rel.optJSONObject("tags") ?: continue
            val enforcementKind = tags.optString("enforcement")
            val radarType = when (enforcementKind) {
                "maxspeed" -> RadarType.FIXED
                "average_speed" -> RadarType.SECTION_CONTROL
                "traffic_signals" -> RadarType.RED_LIGHT
                else -> continue
            }

            val members = rel.optJSONArray("members") ?: continue
            var deviceNodeId: Long? = null
            var fromCoords: Pair<Double, Double>? = null
            var toCoords: Pair<Double, Double>? = null
            var deviceCoords: Pair<Double, Double>? = null

            for (m in 0 until members.length()) {
                val member = members.optJSONObject(m) ?: continue
                val role = member.optString("role")
                val ref = member.optLong("ref", -1L)
                val memberCoords = extractMemberCoords(member, nodeCoords)
                when (role) {
                    "device" -> {
                        deviceNodeId = ref
                        deviceCoords = memberCoords
                    }
                    "from" -> if (fromCoords == null) fromCoords = memberCoords
                    "to" -> if (toCoords == null) toCoords = memberCoords
                }
            }

            val anchor = deviceCoords ?: toCoords ?: fromCoords ?: continue
            val derivedDirection: Float? = when {
                fromCoords != null && toCoords != null ->
                    GeoMath.initialBearingDegrees(fromCoords.first, fromCoords.second, toCoords.first, toCoords.second).toFloat()
                fromCoords != null && deviceCoords != null ->
                    GeoMath.initialBearingDegrees(fromCoords.first, fromCoords.second, deviceCoords.first, deviceCoords.second).toFloat()
                else -> parseDirectionDegrees(tags.optString("direction"))
            }

            val speedLimit = parseMaxSpeedKmh(tags.optString("maxspeed"))
                ?: deviceNodeId?.let { nodeTags[it]?.optString("maxspeed")?.let(::parseMaxSpeedKmh) }

            val cameraId = if (deviceNodeId != null && cameraById.containsKey("osm_node_$deviceNodeId")) {
                "osm_node_$deviceNodeId"
            } else {
                "osm_rel_$relId"
            }

            val existing = cameraById[cameraId]
            cameraById[cameraId] = RadarCamera(
                id = cameraId,
                latitude = existing?.latitude ?: anchor.first,
                longitude = existing?.longitude ?: anchor.second,
                speedLimitKmh = speedLimit ?: existing?.speedLimitKmh,
                type = radarType,
                source = RadarSource.OSM,
                directionDegrees = derivedDirection ?: existing?.directionDegrees,
                label = tags.optString("name").ifBlank { existing?.label },
                createdAtMs = fetchedAtMs,
                expiresAtMs = null,
                osmSyncStatus = OsmSyncStatus.SYNCED
            )
        }

        return OverpassTilePayload(
            cameras = cameraById.values.toList(),
            roadSegments = roads
        )
    }

    private fun extractMemberCoords(
        member: JSONObject,
        nodeCoords: Map<Long, Pair<Double, Double>>
    ): Pair<Double, Double>? {
        if (member.has("lat") && member.has("lon")) {
            return member.getDouble("lat") to member.getDouble("lon")
        }
        val ref = member.optLong("ref", -1L)
        nodeCoords[ref]?.let { return it }
        val geom = member.optJSONArray("geometry")
        if (geom != null && geom.length() > 0) {
            val first = geom.optJSONObject(0)
            if (first != null && first.has("lat") && first.has("lon")) {
                return first.getDouble("lat") to first.getDouble("lon")
            }
        }
        return null
    }

    private fun parseGeometry(geometry: JSONArray): List<GeoPoint> {
        val points = ArrayList<GeoPoint>(geometry.length())
        for (i in 0 until geometry.length()) {
            val pt = geometry.optJSONObject(i) ?: continue
            if (pt.has("lat") && pt.has("lon")) {
                points.add(GeoPoint(pt.getDouble("lat"), pt.getDouble("lon")))
            }
        }
        return points
    }

    fun parseMaxSpeedKmh(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().lowercase()
        if (cleaned == "none" || cleaned == "signals" || cleaned == "variable") return null

        // Handle semicolon-delimited conditional values by taking the primary first entry
        val primary = cleaned.substringBefore(';').trim()

        return when (primary) {
            "de:urban", "at:urban", "ch:urban", "urban" -> 50
            "de:rural", "at:rural", "rural" -> 100
            "ch:rural" -> 80
            "de:zone:30", "de:zone30", "zone:30" -> 30
            "de:zone:20", "zone:20" -> 20
            "de:living_street", "walk", "walking" -> 7
            "de:bicycle_road" -> 30
            "at:motorway" -> 130
            "ch:motorway" -> 120
            else -> {
                val mphMatch = Regex("""^(\d+(?:\.\d+)?)\s*mph$""").matchEntire(primary)
                if (mphMatch != null) {
                    val mph = mphMatch.groupValues[1].toDoubleOrNull() ?: return null
                    (mph * 1.60934).roundToInt().takeIf { it in 5..250 }
                } else {
                    val kmhMatch = Regex("""^(\d{1,3})(?:\s*km/?h)?$""").matchEntire(primary)
                    kmhMatch?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 5..250 }
                }
            }
        }
    }

    fun parseDirectionDegrees(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(";").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        // Multi-direction speed cameras (e.g. "0;180" or "130;170" or "both") -> warn omnidirectionally
        if (parts.size > 1) return null
        val primary = parts.firstOrNull() ?: return null
        if (primary == "BOTH" || primary == "ALL" || primary == "0-360") return null
        primary.toFloatOrNull()?.let { deg ->
            return ((deg % 360f) + 360f) % 360f
        }
        return when (primary) {
            "N" -> 0f
            "NNE" -> 22.5f
            "NE" -> 45f
            "ENE" -> 67.5f
            "E" -> 90f
            "ESE" -> 112.5f
            "SE" -> 135f
            "SSE" -> 157.5f
            "S" -> 180f
            "SSW" -> 202.5f
            "SW" -> 225f
            "WSW" -> 247.5f
            "W" -> 270f
            "WNW" -> 292.5f
            "NW" -> 315f
            "NNW" -> 337.5f
            else -> null
        }
    }
}
