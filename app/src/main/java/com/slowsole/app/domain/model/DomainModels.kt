package com.slowsole.app.domain.model

data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
    val bearingDegrees: Float? = null,
    val speedKmh: Float = 0f,
    val timestampMs: Long = 0L
)

data class TileKey(
    val latIndex: Int,
    val lonIndex: Int
) {
    val key: String get() = "${latIndex}_${lonIndex}"

    companion object {
        fun parse(raw: String): TileKey? {
            val parts = raw.split("_")
            if (parts.size != 2) return null
            val lat = parts[0].toIntOrNull() ?: return null
            val lon = parts[1].toIntOrNull() ?: return null
            return TileKey(lat, lon)
        }
    }
}

data class BoundingBox(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
)

enum class RadarType(val displayNameDe: String) {
    FIXED("Fester Blitzer"),
    MOBILE("Mobiler Blitzer (24h)"),
    RED_LIGHT("Ampelblitzer"),
    SECTION_CONTROL("Streckenradar")
}

enum class RadarSource(val displayNameDe: String) {
    OSM("OpenStreetMap"),
    USER_FIXED_OSM("Eigenmeldung (fest)"),
    USER_MOBILE_24H("Lokal (24h)"),
    DEMO("Teststrecke")
}

enum class OsmSyncStatus(val displayNameDe: String) {
    NOT_APPLICABLE("Lokal"),
    PENDING("Wartet auf OSM-Upload"),
    SYNCED("An OpenStreetMap gemeldet"),
    FAILED("OSM-Upload fehlgeschlagen")
}

data class RadarCamera(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val speedLimitKmh: Int?,
    val type: RadarType,
    val source: RadarSource,
    val directionDegrees: Float? = null,
    val label: String? = null,
    val createdAtMs: Long,
    val expiresAtMs: Long? = null,
    val osmSyncStatus: OsmSyncStatus = OsmSyncStatus.NOT_APPLICABLE,
    val osmNoteId: Long? = null,
    val osmSyncMessage: String? = null
) {
    fun isExpired(nowMs: Long): Boolean = expiresAtMs != null && nowMs >= expiresAtMs

    fun remainingLifetimeMs(nowMs: Long): Long? =
        expiresAtMs?.let { (it - nowMs).coerceAtLeast(0L) }

    companion object {
        const val MOBILE_TTL_MS: Long = 24L * 60L * 60L * 1000L
    }
}

data class RoadSpeedSegment(
    val id: String,
    val points: List<GeoPoint>,
    val speedLimitKmh: Int,
    val roadName: String? = null,
    val maxSpeedRaw: String? = null
) {
    val minLat: Double = points.minOfOrNull { it.latitude } ?: 0.0
    val maxLat: Double = points.maxOfOrNull { it.latitude } ?: 0.0
    val minLon: Double = points.minOfOrNull { it.longitude } ?: 0.0
    val maxLon: Double = points.maxOfOrNull { it.longitude } ?: 0.0
}

data class CarBluetoothDevice(
    val name: String,
    val address: String
)

enum class WarningLevel {
    NONE,
    GENERAL_OVERSPEED,
    RADAR_ALERT
}

data class WarningConfig(
    val generalThresholdPercent: Double = 10.0,
    val radarThresholdPercent: Double = 5.0,
    val radarDistanceMeters: Double = 500.0,
    val radarHeadingToleranceDegrees: Double = 55.0,
    val radarCameraDirectionToleranceDegrees: Double = 60.0,
    val radarMaxLateralOffsetMeters: Double = 65.0,
    val radarCooldownMs: Long = 10_000L,
    val generalCooldownMs: Long = 15_000L,
    val hysteresisPercent: Double = 2.0
)

data class RadarMatch(
    val camera: RadarCamera,
    val distanceMeters: Double,
    val bearingToCameraDegrees: Double,
    val lateralOffsetMeters: Double,
    val isAhead: Boolean
)

enum class SpeedLimitZoneKind(val displayNameDe: String, val badgeLabelDe: String) {
    TEMPORARY_CONSTRUCTION("Baustelle / Temporär (24h)", "BAUSTELLE"),
    FIXED_CORRECTION("Schild-Korrektur (fest)", "KORREKTUR")
}

enum class SpeedLimitSignExtension(val shortBadgeDe: String) {
    NONE(""),
    CONSTRUCTION("BAUSTELLE"),
    CORRECTION("KORREKTUR")
}

data class SpeedLimitZone(
    val id: String,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    val headingDegrees: Float?,
    val lengthMeters: Double,
    val speedLimitKmh: Int,
    val kind: SpeedLimitZoneKind,
    val source: RadarSource,
    val label: String? = null,
    val createdAtMs: Long,
    val expiresAtMs: Long? = null,
    val osmSyncStatus: OsmSyncStatus = OsmSyncStatus.NOT_APPLICABLE,
    val osmNoteId: Long? = null,
    val osmSyncMessage: String? = null
) {
    val isTemporary: Boolean get() = kind == SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION

    fun isExpired(nowMs: Long): Boolean = expiresAtMs != null && nowMs >= expiresAtMs

    fun remainingLifetimeMs(nowMs: Long): Long? =
        expiresAtMs?.let { (it - nowMs).coerceAtLeast(0L) }

    fun toSignExtension(): SpeedLimitSignExtension = when (kind) {
        SpeedLimitZoneKind.TEMPORARY_CONSTRUCTION -> SpeedLimitSignExtension.CONSTRUCTION
        SpeedLimitZoneKind.FIXED_CORRECTION -> SpeedLimitSignExtension.CORRECTION
    }

    companion object {
        const val TEMPORARY_TTL_MS: Long = 24L * 60L * 60L * 1000L
        const val DEFAULT_CONSTRUCTION_LENGTH_METERS: Double = 2_000.0
        const val DEFAULT_CORRECTION_LENGTH_METERS: Double = 800.0
    }
}

data class ActiveSpeedLimitMatch(
    val zone: SpeedLimitZone,
    val distanceToCorridorMeters: Double,
    val remainingMeters: Double
)

data class WarningEvaluation(
    val level: WarningLevel,
    val currentSpeedKmh: Float,
    val speedLimitKmh: Int?,
    val overspeedPercent: Double,
    val nearestRadar: RadarMatch?,
    val shouldTriggerAlert: Boolean,
    val reason: String,
    val signExtension: SpeedLimitSignExtension = SpeedLimitSignExtension.NONE,
    val activeSpeedZone: ActiveSpeedLimitMatch? = null
)
