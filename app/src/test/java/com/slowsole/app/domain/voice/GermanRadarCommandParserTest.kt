package com.slowsole.app.domain.voice

import com.slowsole.app.domain.model.RadarType
import org.junit.Assert.assertEquals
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
        assertTrue(tts.contains("24 Stunden"))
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
