package com.slowsole.app.domain.voice

import com.slowsole.app.domain.model.RadarType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GermanRadarCommandParserTest {

    @Test
    fun parsesExactNaturalUserSentence_mobileBehind100mLimit100() {
        val parsed = GermanRadarCommandParser.parse(
            "hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh"
        )
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(100.0), parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)
        assertTrue(parsed.recognizedKeywords)
        val tts = parsed.buildGermanConfirmation(parsed.speedLimitKmh)
        assertTrue(tts.contains("Mobiler Blitzer"))
        assertTrue(tts.contains("100 Meter zurück"))
        assertFalse(tts.contains("24 Stunden"))
    }

    @Test
    fun parsesDictationQuirk_grammAhaAsKmh() {
        val parsed = GermanRadarCommandParser.parse(
            "Hey Radar vor 100 Metern für 100 Gramm aha"
        )
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(100.0), parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)
    }

    @Test
    fun parsesFixedCameraAhead200mFor70() {
        val parsed = GermanRadarCommandParser.parse(
            "Hey Radar fester Blitzer in 200 Metern für 70 km/h"
        )
        assertEquals(RadarType.FIXED, parsed.radarType)
        assertEquals(RadarPlacementOffset.AheadMeters(200.0), parsed.placement)
        assertEquals(70, parsed.speedLimitKmh)
        val tts = parsed.buildGermanConfirmation(parsed.speedLimitKmh)
        assertTrue(tts.contains("OpenStreetMap"))
    }

    @Test
    fun parsesGermanNumberWordsAndHalfKilometer() {
        val parsed = GermanRadarCommandParser.parse(
            "Hey Radar mobiler Blitzer in einem halben Kilometer tempo achtzig"
        )
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.AheadMeters(500.0), parsed.placement)
        assertEquals(80, parsed.speedLimitKmh)
    }

    @Test
    fun parsesRedLightCameraHereWithoutExplicitDistance() {
        val parsed = GermanRadarCommandParser.parse("Hey Radar Ampelblitzer hier bei 50")
        assertEquals(RadarType.RED_LIGHT, parsed.radarType)
        assertEquals(RadarPlacementOffset.Here, parsed.placement)
        assertEquals(50, parsed.speedLimitKmh)
    }

    @Test
    fun parsesPassedByWithoutDistance_defaults50mBehind() {
        val parsed = GermanRadarCommandParser.parse("Hey Radar mobiler Blitzer gerade vorbeigefahren")
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(50.0), parsed.placement)
        assertEquals(null, parsed.speedLimitKmh)
    }

    @Test
    fun validCommands_areMarkedPlausible() {
        assertTrue(
            GermanRadarCommandParser.parse(
                "hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh"
            ).isPlausibleRadarReport
        )
        assertTrue(
            GermanRadarCommandParser.parse("Hey Radar fester Blitzer in 200 Metern für 70 km/h").isPlausibleRadarReport
        )
        assertTrue(GermanRadarCommandParser.parse("Hey Radar Ampelblitzer hier bei 50").isPlausibleRadarReport)
        assertTrue(GermanRadarCommandParser.parse("Neuer Blitzer vor ca. 200m für 100kmh").isPlausibleRadarReport)
        assertTrue(GermanRadarCommandParser.parse("Hey Radar mobil vor 100 m für 50").isPlausibleRadarReport)
        assertTrue(GermanRadarCommandParser.parse("Hey Radar fest 100 m zurück").isPlausibleRadarReport)
    }

    @Test
    fun noiseWakeOnlyAndChatter_areNotPlausibleReports() {
        listOf(
            "",
            "hey radar",
            "hey radar wie geht es dir",
            "hey radar der blitzer war kaputt",
            "hey radar der blitzer da war kaputt",
            "hey radar das auto ist schnell",
            "hey radar lösche",
            "das radar war kaputt",
            "guten morgen",
            "okay danke",
            "und dann sind wir nach hause gefahren"
        ).forEach { text ->
            val parsed = GermanRadarCommandParser.parse(text)
            assertFalse("Should reject: $text", parsed.isPlausibleRadarReport)
            assertFalse("Should not execute: $text", parsed.isExecutableCommand)
        }
    }

    @Test
    fun explicitWakePhrase_requiresPrefix() {
        assertTrue(GermanRadarCommandParser.isExplicitWakePhrase("Hey Radar mobiler Blitzer"))
        assertTrue(GermanRadarCommandParser.isExplicitWakePhrase("hey rada"))
        assertTrue(GermanRadarCommandParser.isExplicitWakePhrase("okay radar"))
        assertFalse(GermanRadarCommandParser.isExplicitWakePhrase("das radar war kaputt"))
        assertFalse(GermanRadarCommandParser.isExplicitWakePhrase("radar"))
    }

    @Test
    fun deleteLastCommands_areParsedAsDeleteActions() {
        listOf(
            "Hey Radar lösche den letzten Radar oder Blitzereintrag",
            "hey radar lösche den letzten rader oder blitzereintrag",
            "Hey Radar entferne den letzten Blitzer",
            "Hey Radar lösche den letzten Eintrag",
            "Hey Radar vergiss den letzten Radar"
        ).forEach { text ->
            val parsed = GermanRadarCommandParser.parse(text)
            assertEquals("Failed: $text", RadarCommandAction.DELETE_LAST, parsed.action)
            assertTrue("Executable: $text", parsed.isExecutableCommand)
            assertTrue("Not report: $text", !parsed.isPlausibleRadarReport)
        }
    }

    @Test
    fun deleteTwoCommands_areParsedAsDeleteLastTwo() {
        listOf(
            "Hey Radar lösche die letzten beiden Blitzer-Einträge",
            "hey radar lösche die letzten beiden blitzer einträge",
            "Hey Radar entferne die letzten zwei Einträge",
            "Hey Radar lösche die letzten 2 Radare"
        ).forEach { text ->
            val parsed = GermanRadarCommandParser.parse(text)
            assertEquals("Failed: $text", RadarCommandAction.DELETE_LAST_TWO, parsed.action)
            assertTrue("Executable: $text", parsed.isExecutableCommand)
        }
    }

    @Test
    fun deleteConfirmation_reportsActualDeletedCount() {
        val last = GermanRadarCommandParser.parse("Hey Radar lösche den letzten Blitzer")
        assertTrue(last.buildDeleteConfirmation(1).contains("Letzter Blitzer-Eintrag gelöscht"))
        assertTrue(last.buildDeleteConfirmation(0).contains("Kein eigener Blitzer-Eintrag"))
        val two = GermanRadarCommandParser.parse("Hey Radar lösche die letzten beiden Blitzer")
        assertTrue(two.buildDeleteConfirmation(2).contains("letzten 2 Blitzer-Einträge gelöscht"))
        assertTrue(two.buildDeleteConfirmation(1).contains("Nur ein eigener Eintrag"))
    }

    @Test
    fun fixedConfirmation_withoutOsmUpload_hasNoOsmMention() {
        val parsed = GermanRadarCommandParser.parse("Hey Radar fester Blitzer in 200 Metern für 70 km/h")
        val tts = parsed.buildGermanConfirmation(parsed.speedLimitKmh, osmUploadEnabled = false)
        assertFalse(tts.contains("OSM", ignoreCase = true))
        assertFalse(tts.contains("übermittelt"))
        assertTrue(tts.endsWith("gespeichert."))
    }
}

class GeminiStyleCommandParserTest {

    @Test
    fun parsesNeuerBlitzerCa200mFor100() {
        val parsed = GermanRadarCommandParser.parse("Neuer Blitzer vor ca. 200m für 100kmh")
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.BehindMeters(200.0), parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)
        assertTrue(parsed.recognizedKeywords)
    }

    @Test
    fun parsesNeuerRadarCircaWithSpelledOutUnits() {
        val parsed = GermanRadarCommandParser.parse("neuer Radar vor circa zweihundert Metern für hundert Stundenkilometer")
        assertEquals(RadarPlacementOffset.BehindMeters(200.0), parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)
    }

    @Test
    fun parsesBareSpeedNumberAfterHere() {
        val parsed = GermanRadarCommandParser.parse("Hey Radar mobiler Blitzer hier 100")
        assertEquals(RadarPlacementOffset.Here, parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)
    }

    @Test
    fun distanceIsNotMistakenForSpeedLimit() {
        val parsed = GermanRadarCommandParser.parse("neuer Blitzer vor ca. 200 m")
        assertEquals(RadarPlacementOffset.BehindMeters(200.0), parsed.placement)
        assertEquals(null, parsed.speedLimitKmh)
    }

    @Test
    fun parsesNeuerRadarAheadSpokenKilometerProStunde() {
        val parsed = GermanRadarCommandParser.parse(
            "Neuer Radar in hundert Metern für hundert Kilometer pro Stunde"
        )
        assertEquals(RadarType.MOBILE, parsed.radarType)
        assertEquals(RadarPlacementOffset.AheadMeters(100.0), parsed.placement)
        assertEquals(100, parsed.speedLimitKmh)
        assertTrue(parsed.recognizedKeywords)
    }
}
