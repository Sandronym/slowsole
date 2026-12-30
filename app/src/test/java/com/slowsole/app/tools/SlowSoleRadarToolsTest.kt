package com.slowsole.app.tools

import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.voice.RadarPlacementOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlowSoleRadarToolsTest {

    @Test
    fun structuredToolParamsBuildAccurateRadarCommand() {
        val cmd = SlowSoleRadarTools.buildStructuredCommand(
            radarTypeRaw = "fixed",
            distanceMeters = 150,
            directionRaw = "ahead",
            speedLimitKmh = 80
        )

        assertEquals(RadarType.FIXED, cmd.radarType)
        assertEquals(RadarPlacementOffset.AheadMeters(150.0), cmd.placement)
        assertEquals(80, cmd.speedLimitKmh)
        assertTrue(cmd.isPlausibleRadarReport)
    }

    @Test
    fun structuredParamsOverrideNaturalCommandFallback() {
        val cmd = SlowSoleRadarTools.buildStructuredCommand(
            radarTypeRaw = "mobile",
            distanceMeters = 200,
            directionRaw = "behind",
            speedLimitKmh = 100,
            commandText = "Hey Blitzer vor 100 Metern für 80"
        )

        assertEquals(RadarType.MOBILE, cmd.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(200.0), cmd.placement)
        assertEquals(100, cmd.speedLimitKmh)
    }

    @Test
    fun defaultsToMobileHereWhenOnlyMinimalParamsGiven() {
        val cmd = SlowSoleRadarTools.buildStructuredCommand(
            radarTypeRaw = null,
            distanceMeters = null,
            directionRaw = "here",
            speedLimitKmh = 50
        )

        assertEquals(RadarType.MOBILE, cmd.radarType)
        assertEquals(RadarPlacementOffset.Here, cmd.placement)
        assertEquals(50, cmd.speedLimitKmh)
        assertTrue(cmd.isPlausibleRadarReport)
    }

    @Test
    fun redLightAndSectionControlTypesMapCleanly() {
        val redLight = SlowSoleRadarTools.buildStructuredCommand(radarTypeRaw = "red_light", speedLimitKmh = 50)
        assertEquals(RadarType.RED_LIGHT, redLight.radarType)

        val section = SlowSoleRadarTools.buildStructuredCommand(
            radarTypeRaw = "section_control",
            distanceMeters = 300,
            directionRaw = "ahead",
            speedLimitKmh = 100
        )
        assertEquals(RadarType.SECTION_CONTROL, section.radarType)
        assertEquals(RadarPlacementOffset.AheadMeters(300.0), section.placement)
    }
}
