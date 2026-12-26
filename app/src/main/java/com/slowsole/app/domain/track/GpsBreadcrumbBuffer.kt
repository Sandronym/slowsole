package com.slowsole.app.domain.track

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint

/**
 * Rolling breadcrumb trail of recent GPS points used to accurately place a radar
 * reported as "vor 100 Metern / gerade daran vorbeigefahren", even on curved roads.
 */
class GpsBreadcrumbBuffer(
    private val maxTrackLengthMeters: Double = 3_000.0,
    private val minSampleDistanceMeters: Double = 2.0,
    private val maxAgeMs: Long = 10L * 60L * 1000L
) {
    private val points = ArrayDeque<GeoPoint>()
    private var totalTrackLengthMeters: Double = 0.0

    @Synchronized
    fun record(point: GeoPoint) {
        val last = points.lastOrNull()
        if (last != null) {
            val dist = GeoMath.haversineDistanceMeters(
                last.latitude, last.longitude,
                point.latitude, point.longitude
            )
            if (dist < minSampleDistanceMeters) {
                // Keep fresh speed/bearing metadata on the latest point without adding clutter
                points[points.lastIndex] = point
                return
            }
            totalTrackLengthMeters += dist
        }
        points.addLast(point)
        trim(point.timestampMs)
    }

    @Synchronized
    fun clear() {
        points.clear()
        totalTrackLengthMeters = 0.0
    }

    @Synchronized
    fun snapshot(): List<GeoPoint> = points.toList()

    @Synchronized
    fun latest(): GeoPoint? = points.lastOrNull()

    /**
     * Walks backwards along the recorded breadcrumb trail by [distanceMeters] and interpolates
     * the exact coordinates along the curve. Falls back to extrapolating behind the oldest segment
     * or inverse [fallbackBearingDegrees] if the trail is shorter than [distanceMeters].
     */
    @Synchronized
    fun pointMetersBehind(
        distanceMeters: Double,
        fallbackBearingDegrees: Float? = null
    ): GeoPoint? {
        val latestPoint = points.lastOrNull() ?: return null
        if (distanceMeters <= 0.0) return latestPoint

        var remaining = distanceMeters
        for (i in points.lastIndex downTo 1) {
            val newer = points[i]
            val older = points[i - 1]
            val segLen = GeoMath.haversineDistanceMeters(
                older.latitude, older.longitude,
                newer.latitude, newer.longitude
            )
            if (segLen <= 0.01) continue

            if (remaining <= segLen) {
                val fractionBack = remaining / segLen
                val lat = newer.latitude + (older.latitude - newer.latitude) * fractionBack
                val lon = newer.longitude + (older.longitude - newer.longitude) * fractionBack
                val travelBearing = GeoMath.initialBearingDegrees(
                    older.latitude, older.longitude,
                    newer.latitude, newer.longitude
                ).toFloat()
                return GeoPoint(
                    latitude = lat,
                    longitude = lon,
                    bearingDegrees = travelBearing,
                    speedKmh = newer.speedKmh,
                    timestampMs = newer.timestampMs
                )
            }
            remaining -= segLen
        }

        // Trail shorter than requested distance: extrapolate behind oldest point
        val oldest = points.first()
        val reverseBearing = when {
            points.size >= 2 -> {
                val second = points[1]
                GeoMath.initialBearingDegrees(second.latitude, second.longitude, oldest.latitude, oldest.longitude)
            }
            fallbackBearingDegrees != null -> (fallbackBearingDegrees.toDouble() + 180.0) % 360.0
            latestPoint.bearingDegrees != null -> (latestPoint.bearingDegrees.toDouble() + 180.0) % 360.0
            else -> return oldest
        }

        val (extLat, extLon) = GeoMath.projectPoint(oldest.latitude, oldest.longitude, reverseBearing, remaining)
        val travelBearing = ((reverseBearing + 180.0) % 360.0).toFloat()
        return GeoPoint(
            latitude = extLat,
            longitude = extLon,
            bearingDegrees = travelBearing,
            speedKmh = oldest.speedKmh,
            timestampMs = oldest.timestampMs
        )
    }

    /**
     * Projects [distanceMeters] ahead of the latest point along travel heading.
     */
    @Synchronized
    fun pointMetersAhead(
        distanceMeters: Double,
        currentHeadingDegrees: Float? = null
    ): GeoPoint? {
        val latestPoint = points.lastOrNull() ?: return null
        if (distanceMeters <= 0.0) return latestPoint

        val heading = currentHeadingDegrees?.toDouble()
            ?: latestPoint.bearingDegrees?.toDouble()
            ?: if (points.size >= 2) {
                val prev = points[points.lastIndex - 1]
                GeoMath.initialBearingDegrees(
                    prev.latitude, prev.longitude,
                    latestPoint.latitude, latestPoint.longitude
                )
            } else {
                return latestPoint
            }

        val (destLat, destLon) = GeoMath.projectPoint(
            latestPoint.latitude,
            latestPoint.longitude,
            heading,
            distanceMeters
        )
        return GeoPoint(
            latitude = destLat,
            longitude = destLon,
            bearingDegrees = heading.toFloat(),
            speedKmh = latestPoint.speedKmh,
            timestampMs = latestPoint.timestampMs
        )
    }

    private fun trim(nowMs: Long) {
        while (points.size > 2 && totalTrackLengthMeters > maxTrackLengthMeters) {
            val first = points.removeFirst()
            val next = points.first()
            totalTrackLengthMeters = (totalTrackLengthMeters - GeoMath.haversineDistanceMeters(
                first.latitude, first.longitude,
                next.latitude, next.longitude
            )).coerceAtLeast(0.0)
        }
        if (nowMs > 0L) {
            while (points.size > 2 && nowMs - points.first().timestampMs > maxAgeMs) {
                val first = points.removeFirst()
                val next = points.first()
                totalTrackLengthMeters = (totalTrackLengthMeters - GeoMath.haversineDistanceMeters(
                    first.latitude, first.longitude,
                    next.latitude, next.longitude
                )).coerceAtLeast(0.0)
            }
        }
    }
}
