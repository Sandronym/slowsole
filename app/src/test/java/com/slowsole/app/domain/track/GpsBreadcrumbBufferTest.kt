package com.slowsole.app.domain.track

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsBreadcrumbBufferTest {

    @Test
    fun backtrack100mOnCurved90DegreeRoad_placesRadarOnPreviousLeg() {
        val buffer = GpsBreadcrumbBuffer()
        var lat = 48.1351
        var lon = 11.5820
        var time = 1_000L

        // Drive North 120 m in 10 m steps
        buffer.record(GeoPoint(lat, lon, bearingDegrees = 0f, speedKmh = 50f, timestampMs = time))
        var targetExpectedLat = 0.0
        var targetExpectedLon = 0.0

        for (step in 1..12) {
            val (nLat, nLon) = GeoMath.projectPoint(lat, lon, 0.0, 10.0)
            lat = nLat
            lon = nLon
            time += 1_000L
            buffer.record(GeoPoint(lat, lon, bearingDegrees = 0f, speedKmh = 50f, timestampMs = time))
            if (step == 8) {
                // 80 m North -> after driving 40 m more North + 60 m East = 100 m back from end!
                targetExpectedLat = lat
                targetExpectedLon = lon
            }
        }

        // Turn 90 deg East and drive 60 m in 10 m steps
        for (step in 1..6) {
            val (nLat, nLon) = GeoMath.projectPoint(lat, lon, 90.0, 10.0)
            lat = nLat
            lon = nLon
            time += 1_000L
            buffer.record(GeoPoint(lat, lon, bearingDegrees = 90f, speedKmh = 50f, timestampMs = time))
        }

        val back100m = buffer.pointMetersBehind(100.0)
        assertNotNull(back100m)

        val errorMeters = GeoMath.haversineDistanceMeters(
            back100m!!.latitude, back100m.longitude,
            targetExpectedLat, targetExpectedLon
        )
        assertTrue("Expected < 3 m error on curved backtrack, got $errorMeters m", errorMeters < 3.0)
    }

    @Test
    fun projectAhead200m_matchesExpectedDistanceAndBearing() {
        val buffer = GpsBreadcrumbBuffer()
        val start = GeoPoint(48.1351, 11.5820, bearingDegrees = 90f, speedKmh = 70f, timestampMs = 1_000L)
        buffer.record(start)

        val ahead = buffer.pointMetersAhead(200.0, currentHeadingDegrees = 90f)
        assertNotNull(ahead)
        val dist = GeoMath.haversineDistanceMeters(start.latitude, start.longitude, ahead!!.latitude, ahead.longitude)
        assertTrue("Expected ~200 m ahead, got $dist", kotlin.math.abs(dist - 200.0) < 2.0)
    }
}
