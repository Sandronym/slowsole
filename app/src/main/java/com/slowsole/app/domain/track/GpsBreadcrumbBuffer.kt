package com.slowsole.app.domain.track

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint

/**
 * Rolling breadcrumb trail of recent GPS points used to accurately place a radar
 * reported as "vor 100 Metern / gerade daran vorbeigefahren", even on curved roads.
 */
class GpsBreadcrumbBuffer(
    private val maxTrackLengthMeters: Double = 6_000.0,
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
     * Returns the interpolated GPS position on the recorded trail at [targetTimestampMs].
     * Enables exact retroactive placement when a voice command arrives with cloud/calendar sync delay.
     */
    @Synchronized
    fun pointAtTimestamp(targetTimestampMs: Long): GeoPoint? {
        if (points.isEmpty()) return null
        val anchor = findAnchorAtTimestampLocked(targetTimestampMs) ?: return null
        return anchor.point
    }

    /**
     * Walks backwards [distanceMeters] starting from the exact GPS position at [referenceTimestampMs]
     * (or from the latest point if [referenceTimestampMs] is null).
     */
    @Synchronized
    fun pointMetersBehindFromTimestamp(
        referenceTimestampMs: Long?,
        distanceMeters: Double,
        fallbackBearingDegrees: Float? = null
    ): GeoPoint? {
        if (referenceTimestampMs == null) {
            return pointMetersBehind(distanceMeters, fallbackBearingDegrees)
        }
        val anchor = findAnchorAtTimestampLocked(referenceTimestampMs) ?: return null
        if (distanceMeters <= 0.0) return anchor.point

        var remaining = distanceMeters
        var cursorPoint = anchor.point
        var olderIdx = anchor.olderIndex

        while (olderIdx >= 0) {
            val older = points[olderIdx]
            val segLen = GeoMath.haversineDistanceMeters(
                older.latitude, older.longitude,
                cursorPoint.latitude, cursorPoint.longitude
            )
            if (segLen > 0.01) {
                if (remaining <= segLen) {
                    val fractionBack = remaining / segLen
                    val lat = cursorPoint.latitude + (older.latitude - cursorPoint.latitude) * fractionBack
                    val lon = cursorPoint.longitude + (older.longitude - cursorPoint.longitude) * fractionBack
                    val travelBearing = GeoMath.initialBearingDegrees(
                        older.latitude, older.longitude,
                        cursorPoint.latitude, cursorPoint.longitude
                    ).toFloat()
                    return GeoPoint(
                        latitude = lat,
                        longitude = lon,
                        bearingDegrees = travelBearing,
                        speedKmh = cursorPoint.speedKmh,
                        timestampMs = cursorPoint.timestampMs
                    )
                }
                remaining -= segLen
            }
            cursorPoint = older
            olderIdx--
        }

        // Trail shorter than requested distance behind reference timestamp: extrapolate behind oldest point
        val oldest = points.first()
        val reverseBearing = when {
            points.size >= 2 -> {
                val second = points[1]
                GeoMath.initialBearingDegrees(second.latitude, second.longitude, oldest.latitude, oldest.longitude)
            }
            fallbackBearingDegrees != null -> (fallbackBearingDegrees.toDouble() + 180.0) % 360.0
            anchor.point.bearingDegrees != null -> (anchor.point.bearingDegrees.toDouble() + 180.0) % 360.0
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
     * Walks forwards [distanceMeters] starting from the exact GPS position at [referenceTimestampMs]
     * along the already-recorded trail (if the car continued moving since then), then projects ahead.
     */
    @Synchronized
    fun pointMetersAheadFromTimestamp(
        referenceTimestampMs: Long?,
        distanceMeters: Double,
        currentHeadingDegrees: Float? = null
    ): GeoPoint? {
        if (referenceTimestampMs == null) {
            return pointMetersAhead(distanceMeters, currentHeadingDegrees)
        }
        val anchor = findAnchorAtTimestampLocked(referenceTimestampMs) ?: return null
        if (distanceMeters <= 0.0) return anchor.point

        var remaining = distanceMeters
        var cursorPoint = anchor.point
        var newerIdx = anchor.newerIndex

        while (newerIdx in 0..points.lastIndex) {
            val newer = points[newerIdx]
            val segLen = GeoMath.haversineDistanceMeters(
                cursorPoint.latitude, cursorPoint.longitude,
                newer.latitude, newer.longitude
            )
            if (segLen > 0.01) {
                if (remaining <= segLen) {
                    val fractionFwd = remaining / segLen
                    val lat = cursorPoint.latitude + (newer.latitude - cursorPoint.latitude) * fractionFwd
                    val lon = cursorPoint.longitude + (newer.longitude - cursorPoint.longitude) * fractionFwd
                    val travelBearing = GeoMath.initialBearingDegrees(
                        cursorPoint.latitude, cursorPoint.longitude,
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
            cursorPoint = newer
            newerIdx++
        }

        // Remaining distance extends past latest recorded point: project ahead of latest
        val latestPoint = points.last()
        val heading = currentHeadingDegrees?.toDouble()
            ?: latestPoint.bearingDegrees?.toDouble()
            ?: anchor.point.bearingDegrees?.toDouble()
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
            remaining
        )
        return GeoPoint(
            latitude = destLat,
            longitude = destLon,
            bearingDegrees = heading.toFloat(),
            speedKmh = latestPoint.speedKmh,
            timestampMs = latestPoint.timestampMs
        )
    }

    private data class TimestampAnchor(
        val point: GeoPoint,
        val olderIndex: Int,
        val newerIndex: Int
    )

    private fun findAnchorAtTimestampLocked(targetTimestampMs: Long): TimestampAnchor? {
        if (points.isEmpty()) return null
        val latestPoint = points.last()
        if (points.size == 1 || targetTimestampMs >= latestPoint.timestampMs) {
            return TimestampAnchor(
                point = latestPoint,
                olderIndex = points.lastIndex - 1,
                newerIndex = points.size
            )
        }
        val oldestPoint = points.first()
        if (targetTimestampMs <= oldestPoint.timestampMs) {
            return TimestampAnchor(
                point = oldestPoint,
                olderIndex = -1,
                newerIndex = 1
            )
        }
        for (i in points.lastIndex downTo 1) {
            val newer = points[i]
            val older = points[i - 1]
            if (targetTimestampMs in older.timestampMs..newer.timestampMs) {
                val spanMs = (newer.timestampMs - older.timestampMs).coerceAtLeast(1L)
                val fraction = ((targetTimestampMs - older.timestampMs).toDouble() / spanMs.toDouble())
                    .coerceIn(0.0, 1.0)
                val lat = older.latitude + (newer.latitude - older.latitude) * fraction
                val lon = older.longitude + (newer.longitude - older.longitude) * fraction
                val segLen = GeoMath.haversineDistanceMeters(
                    older.latitude, older.longitude,
                    newer.latitude, newer.longitude
                )
                val bearing = if (segLen > 0.5) {
                    GeoMath.initialBearingDegrees(older.latitude, older.longitude, newer.latitude, newer.longitude).toFloat()
                } else {
                    newer.bearingDegrees ?: older.bearingDegrees
                }
                val speed = older.speedKmh + (newer.speedKmh - older.speedKmh) * fraction.toFloat()
                return TimestampAnchor(
                    point = GeoPoint(
                        latitude = lat,
                        longitude = lon,
                        bearingDegrees = bearing,
                        speedKmh = speed,
                        timestampMs = targetTimestampMs
                    ),
                    olderIndex = i - 1,
                    newerIndex = i
                )
            }
        }
        return TimestampAnchor(
            point = latestPoint,
            olderIndex = points.lastIndex - 1,
            newerIndex = points.size
        )
    }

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
