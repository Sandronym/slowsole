package com.slowsole.app.domain.warning

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarCamera
import com.slowsole.app.domain.model.RadarSource
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.WarningConfig
import com.slowsole.app.domain.model.WarningLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedWarningEngineTest {

    private val originLat = 48.1351
    private val originLon = 11.5820
    private val defaultConfig = WarningConfig(
        generalThresholdPercent = 10.0,
        radarThresholdPercent = 5.0,
        radarDistanceMeters = 500.0
    )

    private fun cameraAtBearingAndDist(
        id: String = "cam1",
        bearingDeg: Double = 0.0,
        distMeters: Double = 300.0,
        speedLimitKmh: Int? = 50,
        cameraDirectionDeg: Float? = null,
        expiresAtMs: Long? = null
    ): RadarCamera {
        val (lat, lon) = GeoMath.projectPoint(originLat, originLon, bearingDeg, distMeters)
        return RadarCamera(
            id = id,
            latitude = lat,
            longitude = lon,
            speedLimitKmh = speedLimitKmh,
            type = if (expiresAtMs != null) RadarType.MOBILE else RadarType.FIXED,
            source = if (expiresAtMs != null) RadarSource.USER_MOBILE_24H else RadarSource.OSM,
            directionDegrees = cameraDirectionDeg,
            createdAtMs = 1_000L,
            expiresAtMs = expiresAtMs
        )
    }

    @Test
    fun generalOverspeed_silentAt10Percent_triggersAbove10Percent() {
        val engine = SpeedWarningEngine()
        val at10Pct = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 55.0f, timestampMs = 10_000L)
        val res1 = engine.evaluate(at10Pct, roadSpeedLimitKmh = 50, radars = emptyList(), config = defaultConfig)
        assertEquals(WarningLevel.NONE, res1.level)
        assertFalse(res1.shouldTriggerAlert)

        val above10Pct = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 56.0f, timestampMs = 11_000L)
        val res2 = engine.evaluate(above10Pct, roadSpeedLimitKmh = 50, radars = emptyList(), config = defaultConfig)
        assertEquals(WarningLevel.GENERAL_OVERSPEED, res2.level)
        assertTrue(res2.shouldTriggerAlert)
    }

    @Test
    fun radarWithin500m_silentAt5PercentOrBelow_triggersAbove5Percent() {
        val engine = SpeedWarningEngine()
        val cam = cameraAtBearingAndDist(bearingDeg = 0.0, distMeters = 350.0, speedLimitKmh = 100)

        // +5.0% exactly (105 km/h in 100 zone) -> NO alarm!
        val at5Pct = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 105.0f, timestampMs = 10_000L)
        val resQuiet = engine.evaluate(at5Pct, roadSpeedLimitKmh = 100, radars = listOf(cam), config = defaultConfig)
        assertEquals(WarningLevel.NONE, resQuiet.level)
        assertFalse(resQuiet.shouldTriggerAlert)

        // +6.0% (106 km/h in 100 zone) -> Stage 2 RADAR_ALERT!
        val above5Pct = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 106.0f, timestampMs = 11_000L)
        val resAlert = engine.evaluate(above5Pct, roadSpeedLimitKmh = 100, radars = listOf(cam), config = defaultConfig)
        assertEquals(WarningLevel.RADAR_ALERT, resAlert.level)
        assertTrue(resAlert.shouldTriggerAlert)
    }

    @Test
    fun radarBeyond500m_doesNotTriggerStage2At8Percent() {
        val engine = SpeedWarningEngine()
        val farCam = cameraAtBearingAndDist(bearingDeg = 0.0, distMeters = 560.0, speedLimitKmh = 100)
        val loc = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 108.0f, timestampMs = 10_000L)

        val res = engine.evaluate(loc, roadSpeedLimitKmh = 100, radars = listOf(farCam), config = defaultConfig)
        assertEquals(WarningLevel.NONE, res.level)
    }

    @Test
    fun radarBehindCar_orOppositeCarriagewayDirection_isIgnored() {
        val engine = SpeedWarningEngine()
        // Radar 200 m behind us (180 deg) while heading North (0 deg)
        val behindCam = cameraAtBearingAndDist(id = "behind", bearingDeg = 180.0, distMeters = 200.0, speedLimitKmh = 50)
        // Radar 200 m ahead, but OSM direction tag says it enforces Southbound (180 deg) while we head North (0 deg)
        val oppositeLaneCam = cameraAtBearingAndDist(
            id = "opposite",
            bearingDeg = 0.0,
            distMeters = 200.0,
            speedLimitKmh = 50,
            cameraDirectionDeg = 180f
        )

        val loc = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 54.0f, timestampMs = 10_000L)
        val res = engine.evaluate(loc, roadSpeedLimitKmh = 50, radars = listOf(behindCam, oppositeLaneCam), config = defaultConfig)
        assertEquals(WarningLevel.NONE, res.level)
    }

    @Test
    fun expiredMobileRadar_isIgnoredAfter24Hours() {
        val engine = SpeedWarningEngine()
        val created = 1_000_000L
        val expiredCam = cameraAtBearingAndDist(
            id = "mob_expired",
            bearingDeg = 0.0,
            distMeters = 250.0,
            speedLimitKmh = 80,
            expiresAtMs = created + RadarCamera.MOBILE_TTL_MS
        )

        val beforeExpiry = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 86.0f, timestampMs = created + RadarCamera.MOBILE_TTL_MS - 1_000L)
        val resActive = engine.evaluate(beforeExpiry, roadSpeedLimitKmh = 80, radars = listOf(expiredCam), config = defaultConfig)
        assertEquals(WarningLevel.RADAR_ALERT, resActive.level)

        engine.reset()
        val afterExpiry = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 86.0f, timestampMs = created + RadarCamera.MOBILE_TTL_MS + 1_000L)
        val resExpired = engine.evaluate(afterExpiry, roadSpeedLimitKmh = 80, radars = listOf(expiredCam), config = defaultConfig)
        assertEquals(WarningLevel.NONE, resExpired.level)
    }

    @Test
    fun cooldownPreventsSpam_butNewRadarTriggersImmediately() {
        val engine = SpeedWarningEngine()
        val cam1 = cameraAtBearingAndDist(id = "cam1", bearingDeg = 0.0, distMeters = 300.0, speedLimitKmh = 80)
        val cam2 = cameraAtBearingAndDist(id = "cam2", bearingDeg = 0.0, distMeters = 250.0, speedLimitKmh = 80)

        val t0 = GeoPoint(originLat, originLon, bearingDegrees = 0f, speedKmh = 86.0f, timestampMs = 10_000L)
        val r0 = engine.evaluate(t0, 80, listOf(cam1), defaultConfig)
        assertTrue(r0.shouldTriggerAlert)

        // 2 seconds later on same radar -> suppressed by cooldown
        val t1 = t0.copy(timestampMs = 12_000L)
        val r1 = engine.evaluate(t1, 80, listOf(cam1), defaultConfig)
        assertEquals(WarningLevel.RADAR_ALERT, r1.level)
        assertFalse(r1.shouldTriggerAlert)

        // Different radar enters -> triggers immediately
        val r2 = engine.evaluate(t1.copy(timestampMs = 13_000L), 80, listOf(cam2), defaultConfig)
        assertTrue(r2.shouldTriggerAlert)
    }
}
