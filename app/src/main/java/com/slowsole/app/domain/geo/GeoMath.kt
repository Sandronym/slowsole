package com.slowsole.app.domain.geo

import com.slowsole.app.domain.model.ActiveSpeedLimitMatch
import com.slowsole.app.domain.model.BoundingBox
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RoadSpeedSegment
import com.slowsole.app.domain.model.SpeedLimitZone
import com.slowsole.app.domain.model.TileKey
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val KM_PER_DEGREE_LAT = 111.32
    const val DEFAULT_TILE_SIZE_KM = 15.0

    fun haversineDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return EARTH_RADIUS_METERS * c
    }

    fun initialBearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(rLat2)
        val x = cos(rLat1) * sin(rLat2) - sin(rLat1) * cos(rLat2) * cos(dLon)
        val bearing = Math.toDegrees(atan2(y, x))
        return (bearing + 360.0) % 360.0
    }

    fun angularDifferenceDegrees(a: Double, b: Double): Double {
        val diff = abs(((a - b) % 360.0 + 540.0) % 360.0 - 180.0)
        return min(diff, 360.0 - diff)
    }

    fun projectPoint(
        lat: Double,
        lon: Double,
        bearingDegrees: Double,
        distanceMeters: Double
    ): Pair<Double, Double> {
        if (distanceMeters <= 0.0) return lat to lon
        val angularDistance = distanceMeters / EARTH_RADIUS_METERS
        val bearingRad = Math.toRadians(bearingDegrees)
        val latRad = Math.toRadians(lat)
        val lonRad = Math.toRadians(lon)

        val destLatRad = asin(
            sin(latRad) * cos(angularDistance) +
                cos(latRad) * sin(angularDistance) * cos(bearingRad)
        )
        val destLonRad = lonRad + atan2(
            sin(bearingRad) * sin(angularDistance) * cos(latRad),
            cos(angularDistance) - sin(latRad) * sin(destLatRad)
        )

        val normLon = ((Math.toDegrees(destLonRad) + 540.0) % 360.0) - 180.0
        return Math.toDegrees(destLatRad) to normLon
    }

    /**
     * Computes a deterministic ~15x15 km tile key. Latitude bands have fixed height (~15 km),
     * while longitude step is scaled by cos(bandCenterLat) so each tile stays roughly 15 km wide.
     */
    fun tileKeyFor(
        lat: Double,
        lon: Double,
        tileSizeKm: Double = DEFAULT_TILE_SIZE_KM
    ): TileKey {
        val latStep = tileSizeKm / KM_PER_DEGREE_LAT
        val latIndex = floor(lat / latStep).toInt()
        val bandCenterLat = (latIndex + 0.5) * latStep
        val lonStep = lonStepForLat(bandCenterLat, tileSizeKm)
        val lonIndex = floor(lon / lonStep).toInt()
        return TileKey(latIndex, lonIndex)
    }

    fun tileBoundingBox(
        tile: TileKey,
        tileSizeKm: Double = DEFAULT_TILE_SIZE_KM
    ): BoundingBox {
        val latStep = tileSizeKm / KM_PER_DEGREE_LAT
        val south = tile.latIndex * latStep
        val north = (tile.latIndex + 1) * latStep
        val bandCenterLat = (south + north) / 2.0
        val lonStep = lonStepForLat(bandCenterLat, tileSizeKm)
        val west = tile.lonIndex * lonStep
        val east = (tile.lonIndex + 1) * lonStep
        return BoundingBox(south = south, west = west, north = north, east = east)
    }

    /**
     * Returns the center tile and all surrounding tiles (~3x3 neighborhood) by sampling
     * +/- tileSizeKm around the center point so latitude band seams never create gaps.
     */
    fun neighborTileKeys(
        lat: Double,
        lon: Double,
        tileSizeKm: Double = DEFAULT_TILE_SIZE_KM
    ): Set<TileKey> {
        val result = LinkedHashSet<TileKey>()
        val center = tileKeyFor(lat, lon, tileSizeKm)
        result.add(center)
        val offsetMeters = tileSizeKm * 1000.0
        val bearings = doubleArrayOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0)
        for (b in bearings) {
            val diagScale = if (b % 90.0 != 0.0) 1.414 else 1.0
            val (nLat, nLon) = projectPoint(lat, lon, b, offsetMeters * diagScale)
            result.add(tileKeyFor(nLat, nLon, tileSizeKm))
        }
        return result
    }

    /**
     * Returns tiles within [marginMeters] of the current point (1 tile normally, 2–4 near tile borders).
     * Avoids loading 9 tiles of dense city roads into RAM when well inside a 15x15 km tile.
     */
    fun tilesWithinMargin(
        lat: Double,
        lon: Double,
        marginMeters: Double = 150.0,
        tileSizeKm: Double = DEFAULT_TILE_SIZE_KM
    ): Set<TileKey> {
        val result = LinkedHashSet<TileKey>()
        result.add(tileKeyFor(lat, lon, tileSizeKm))
        val bearings = doubleArrayOf(0.0, 90.0, 180.0, 270.0)
        for (b in bearings) {
            val (nLat, nLon) = projectPoint(lat, lon, b, marginMeters)
            result.add(tileKeyFor(nLat, nLon, tileSizeKm))
        }
        return result
    }

    /**
     * Returns adjacent tile(s) ahead within [edgeMarginMeters] so neighbor prefetching happens
     * proactively when approaching a tile boundary (e.g. before tunnels/dead zones) without
     * downloading 4 unnecessary tiles right at trip start.
     */
    fun approachingNeighborTileKeys(
        lat: Double,
        lon: Double,
        headingDegrees: Float?,
        edgeMarginMeters: Double = 3_000.0,
        tileSizeKm: Double = DEFAULT_TILE_SIZE_KM
    ): Set<TileKey> {
        val center = tileKeyFor(lat, lon, tileSizeKm)
        val result = LinkedHashSet<TileKey>()
        val probeBearings = if (headingDegrees != null) {
            doubleArrayOf(
                headingDegrees.toDouble(),
                (headingDegrees.toDouble() + 45.0) % 360.0,
                (headingDegrees.toDouble() + 315.0) % 360.0
            )
        } else {
            doubleArrayOf(0.0, 90.0, 180.0, 270.0)
        }
        for (b in probeBearings) {
            val (pLat, pLon) = projectPoint(lat, lon, b, edgeMarginMeters)
            val candidate = tileKeyFor(pLat, pLon, tileSizeKm)
            if (candidate != center) {
                result.add(candidate)
            }
        }
        return result
    }

    private fun lonStepForLat(latDegrees: Double, tileSizeKm: Double): Double {
        val cosLat = max(0.15, cos(Math.toRadians(latDegrees)))
        return tileSizeKm / (KM_PER_DEGREE_LAT * cosLat)
    }

    /**
     * Shortest planar-approximated distance from point P to line segment AB in meters.
     */
    fun pointToSegmentDistanceMeters(
        pLat: Double,
        pLon: Double,
        aLat: Double,
        aLon: Double,
        bLat: Double,
        bLon: Double
    ): Double {
        val cosLat = cos(Math.toRadians(pLat))
        val metersPerDegLat = KM_PER_DEGREE_LAT * 1000.0
        val metersPerDegLon = metersPerDegLat * cosLat

        val ax = (aLon - pLon) * metersPerDegLon
        val ay = (aLat - pLat) * metersPerDegLat
        val bx = (bLon - pLon) * metersPerDegLon
        val by = (bLat - pLat) * metersPerDegLat

        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6) {
            return sqrt(ax * ax + ay * ay)
        }
        val t = (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
        val projX = ax + t * dx
        val projY = ay + t * dy
        return sqrt(projX * projX + projY * projY)
    }

    /**
     * Resolves the most probable road segment & speed limit for a GPS fix.
     * Uses O(1) bounding-box pre-filtering and prefers segments aligned with vehicle heading.
     */
    fun findBestRoadSpeedLimit(
        lat: Double,
        lon: Double,
        headingDegrees: Float?,
        segments: List<RoadSpeedSegment>,
        maxDistanceMeters: Double = 38.0
    ): RoadSpeedSegment? {
        var bestSegment: RoadSpeedSegment? = null
        var bestScore = Double.MAX_VALUE

        val latMarginDeg = (maxDistanceMeters / (KM_PER_DEGREE_LAT * 1000.0)) + 0.0001
        val cosLat = max(0.15, cos(Math.toRadians(lat)))
        val lonMarginDeg = (maxDistanceMeters / (KM_PER_DEGREE_LAT * 1000.0 * cosLat)) + 0.0001

        for (segment in segments) {
            val pts = segment.points
            if (pts.size < 2) continue
            if (lat < segment.minLat - latMarginDeg || lat > segment.maxLat + latMarginDeg ||
                lon < segment.minLon - lonMarginDeg || lon > segment.maxLon + lonMarginDeg
            ) {
                continue
            }
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                val dist = pointToSegmentDistanceMeters(lat, lon, a.latitude, a.longitude, b.latitude, b.longitude)
                if (dist > maxDistanceMeters) continue

                var score = dist
                if (headingDegrees != null) {
                    val segBearing = initialBearingDegrees(a.latitude, a.longitude, b.latitude, b.longitude)
                    val diffForward = angularDifferenceDegrees(headingDegrees.toDouble(), segBearing)
                    val diffBackward = angularDifferenceDegrees(headingDegrees.toDouble(), (segBearing + 180.0) % 360.0)
                    val minAxisDiff = min(diffForward, diffBackward)
                    // Penalize perpendicular cross-streets so speed limit doesn't flicker at intersections
                    score += (minAxisDiff / 90.0) * 18.0
                }
                if (score < bestScore) {
                    bestScore = score
                    bestSegment = segment
                }
            }
        }
        return bestSegment
    }

    /**
     * Checks whether the vehicle is currently inside a user-reported temporary construction zone
     * or fixed speed-limit correction corridor (start -> end).
     * Prefers temporary construction overrides over fixed corrections, then newest entry.
     */
    fun findActiveSpeedLimitZone(
        lat: Double,
        lon: Double,
        headingDegrees: Float?,
        zones: List<SpeedLimitZone>,
        nowMs: Long,
        maxCorridorDistanceMeters: Double = 55.0,
        headingToleranceDegrees: Double = 70.0
    ): ActiveSpeedLimitMatch? {
        var best: ActiveSpeedLimitMatch? = null

        for (zone in zones) {
            if (zone.isExpired(nowMs)) continue

            val dist = pointToSegmentDistanceMeters(
                pLat = lat,
                pLon = lon,
                aLat = zone.startLat,
                aLon = zone.startLon,
                bLat = zone.endLat,
                bLon = zone.endLon
            )
            if (dist > maxCorridorDistanceMeters) continue

            if (headingDegrees != null && zone.headingDegrees != null) {
                val angleDiff = angularDifferenceDegrees(headingDegrees.toDouble(), zone.headingDegrees.toDouble())
                if (angleDiff > headingToleranceDegrees) continue
            }

            val distFromStart = haversineDistanceMeters(zone.startLat, zone.startLon, lat, lon)
            val remaining = (zone.lengthMeters - distFromStart).coerceAtLeast(0.0)
            val candidate = ActiveSpeedLimitMatch(
                zone = zone,
                distanceToCorridorMeters = dist,
                remainingMeters = remaining
            )

            if (best == null) {
                best = candidate
            } else {
                // Temporary construction zones take precedence over fixed corrections; ties broken by newest
                val candTemp = candidate.zone.isTemporary
                val bestTemp = best.zone.isTemporary
                val better = when {
                    candTemp != bestTemp -> candTemp
                    candidate.zone.createdAtMs != best.zone.createdAtMs ->
                        candidate.zone.createdAtMs > best.zone.createdAtMs
                    else -> candidate.distanceToCorridorMeters < best.distanceToCorridorMeters
                }
                if (better) best = candidate
            }
        }
        return best
    }
}
