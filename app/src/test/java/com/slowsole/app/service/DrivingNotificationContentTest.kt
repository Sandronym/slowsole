package com.slowsole.app.service

import com.slowsole.app.domain.model.WarningLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingNotificationContentTest {

    @Test
    fun normalDriveWithoutRadarShowsSpeedAndSignOnly() {
        val content = buildDrivingNotificationContent(
            speedKmh = 78.6f,
            speedLimitKmh = 80,
            warningLevel = WarningLevel.NONE,
            radarDistanceMeters = null
        )

        assertEquals("79 km/h", content.speedText)
        assertEquals("80", content.signLabel)
        assertNull(content.radarText)
        assertFalse(content.isWarning)
        assertFalse(content.isRadarAlert)
    }

    @Test
    fun radarAheadShowsDistanceOnRightSide() {
        val content = buildDrivingNotificationContent(
            speedKmh = 108.2f,
            speedLimitKmh = 100,
            warningLevel = WarningLevel.RADAR_ALERT,
            radarDistanceMeters = 320
        )

        assertEquals("108 km/h", content.speedText)
        assertEquals("100", content.signLabel)
        assertEquals("Blitzer\nin 320\u00A0m", content.radarText)
        assertTrue(content.isWarning)
        assertTrue(content.isRadarAlert)
    }

    @Test
    fun unknownLimitUsesPlaceholderInSignAndNoTargetSpeedText() {
        val content = buildDrivingNotificationContent(
            speedKmh = 52.1f,
            speedLimitKmh = null,
            warningLevel = WarningLevel.NONE,
            radarDistanceMeters = null
        )

        assertEquals("52 km/h", content.speedText)
        assertEquals("--", content.signLabel)
        assertNull(content.radarText)
    }
}
