package com.slowsole.app.tools

import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.voice.RadarCommandAction
import com.slowsole.app.domain.voice.RadarPlacementOffset
import com.slowsole.app.service.GeminiRadarAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun geminiMatcherAcceptsNaturalReportAndHeyBlitzerPhrases() {
        val report1 = GeminiRadarAccessibilityService.matchGeminiCommand("Neuer Blitzer vor 100 Metern für 100 km/h")
        assertNotNull(report1)
        assertEquals(RadarPlacementOffset.BehindMeters(100.0), report1!!.placement)
        assertEquals(100, report1.speedLimitKmh)

        val report2 = GeminiRadarAccessibilityService.matchGeminiCommand("Hey Blitzer vor 200 m für 80")
        assertNotNull(report2)
        assertEquals(RadarPlacementOffset.BehindMeters(200.0), report2!!.placement)
        assertEquals(80, report2.speedLimitKmh)

        val report3 = GeminiRadarAccessibilityService.matchGeminiCommand("Fester Blitzer in 300 Metern für 70 km/h")
        assertNotNull(report3)
        assertEquals(RadarType.FIXED, report3!!.radarType)
        assertEquals(RadarPlacementOffset.AheadMeters(300.0), report3.placement)
        assertEquals(70, report3.speedLimitKmh)
    }

    @Test
    fun geminiMatcherAcceptsDeleteCommands() {
        val del1 = GeminiRadarAccessibilityService.matchGeminiCommand("Lösche den letzten Blitzer")
        assertNotNull(del1)
        assertEquals(RadarCommandAction.DELETE_LAST, del1!!.action)

        val del2 = GeminiRadarAccessibilityService.matchGeminiCommand("Hey Blitzer lösche die letzten beiden Einträge")
        assertNotNull(del2)
        assertEquals(RadarCommandAction.DELETE_LAST_TWO, del2!!.action)
    }

    @Test
    fun geminiMatcherIgnoresQuestionsRefusalsAndNormalChat() {
        assertNull(GeminiRadarAccessibilityService.matchGeminiCommand("Wie funktioniert ein Blitzer in 100 m?"))
        assertNull(GeminiRadarAccessibilityService.matchGeminiCommand("Ich kann leider keine Blitzer in SlowSole eintragen."))
        assertNull(GeminiRadarAccessibilityService.matchGeminiCommand("Als KI habe ich keinen Zugriff auf SlowSole Blitzer vor 100 m."))
        assertNull(GeminiRadarAccessibilityService.matchGeminiCommand("Wir fahren heute Abend noch einkaufen und tanken"))
    }

    @Test
    fun pickBestGeminiCommandSelectsNewestBottomMessageOverOlderHistory() {
        val screenTexts = listOf(
            "Neuer mobiler Blitzer vor 100 m für 50 km/h",
            "Gemerkt.",
            "Ich bin gerade an einem Kasten vorbeigefahren",
            "Neuer fester Blitzer vor 200 m für 80 km/h"
        )
        val picked = GeminiRadarAccessibilityService.pickBestGeminiCommand(screenTexts)
        assertNotNull(picked)
        assertEquals("Neuer fester Blitzer vor 200 m für 80 km/h", picked!!.first)
        assertEquals(RadarType.FIXED, picked.second.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(200.0), picked.second.placement)
        assertEquals(80, picked.second.speedLimitKmh)
    }
}
