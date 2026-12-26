package com.slowsole.app.domain.warning

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.WarningConfig
import com.slowsole.app.domain.model.WarningLevel
import com.slowsole.app.domain.track.GpsBreadcrumbBuffer
import com.slowsole.app.domain.voice.GermanRadarCommandParser
import com.slowsole.app.domain.voice.RadarPlacementOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end integration test simulating the core user workflow:
 * Drive along a 100 km/h road -> pass an unregistered mobile radar -> speak
 * "hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh" ->
 * verify radar is placed 100 m back along the breadcrumb trail ->
 * drive back along the same route -> verify quiet at 105 km/h (<= 5%) and Stage 2 alarm at 107 km/h (> 5%) within 500 m.
 */
class EndToEndVoiceReportAndReapproachTest {

    @Test
    fun reportMobileRadarBehind100m_thenReapproachTriggersStage2OnlyAbove5Percent() {
        val breadcrumb = GpsBreadcrumbBuffer()
        val engine = SpeedWarningEngine()
        val config = WarningConfig(
            generalThresholdPercent = 10.0,
            radarThresholdPercent = 5.0,
            radarDistanceMeters = 500.0
        )

        val startLat = 48.1351
        val startLon = 11.5820
        var tMs = 1_000_000L

        // Drive 600 m North in 20 m increments at 100 km/h
        val routePoints = ArrayList<GeoPoint>()
        for (dist in 0..600 step 20) {
            val (lat, lon) = GeoMath.projectPoint(startLat, startLon, 0.0, dist.toDouble())
            val pt = GeoPoint(lat, lon, bearingDegrees = 0f, speedKmh = 100f, timestampMs = tMs)
            routePoints.add(pt)
            breadcrumb.record(pt)
            tMs += 720L
        }

        // At 600 m, driver speaks the natural German report
        val parsed = GermanRadarCommandParser.parse(
            "hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh"
        )
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(100.0), parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)

        val backMeters = (parsed.placement as RadarPlacementOffset.BehindMeters).meters
        val placedPoint = breadcrumb.pointMetersBehind(backMeters)
        assertNotNull(placedPoint)

        // Placed point should sit at ~500 m North of start
        val distFromStart = GeoMath.haversineDistanceMeters(startLat, startLon, placedPoint!!.latitude, placedPoint.longitude)
        assertTrue("Expected radar ~500 m from start, got $distFromStart m", kotlin.math.abs(distFromStart - 500.0) < 3.0)

        val reportedCamera = RadarCamera(
            id = "mob_voice_1",
            latitude = placedPoint.latitude,
            longitude = placedPoint.longitude,
            speedLimitKmh = parsed.speedLimitKmh,
            type = parsed.radarType,
            source = RadarSource.USER_MOBILE_24H,
            directionDegrees = placedPoint.bearingDegrees,
            createdAtMs = tMs,
            expiresAtMs = tMs + RadarCamera.MOBILE_TTL_MS
        )

        // Now re-approach from 200 m (so 300 m away from radar at 500 m) at 105 km/h (+5.0% exact) -> SILENT!
        val approach200m = routePoints[10].copy(speedKmh = 105f, timestampMs = tMs + 5_000L)
        val quietEval = engine.evaluate(approach200m, roadSpeedLimitKmh = 100, radars = listOf(reportedCamera), config = config)
        assertEquals(WarningLevel.NONE, quietEval.level)

        // Accelerate to 107 km/h (+7.0%) at 220 m (280 m before radar) -> STAGE 2 RADAR ALERT!
        val approach220m = routePoints[11].copy(speedKmh = 107f, timestampMs = tMs + 6_000L)
        val alertEval = engine.evaluate(approach220m, roadSpeedLimitKmh = 100, radars = listOf(reportedCamera), config = config)
        assertEquals(WarningLevel.RADAR_ALERT, alertEval.level)
        assertTrue(alertEval.shouldTriggerAlert)
        assertNotNull(alertEval.nearestRadar)
        assertTrue(alertEval.nearestRadar!!.distanceMeters in 275.0..285.0)
    }
}
