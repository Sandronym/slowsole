package com.slowsole.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteTest {

    @Test
    fun hueControlsColorAndPartsDifferOnlyInSaturationAndLuminance() {
        val base = ThemeField.SURFACE.defaultPalette(dark = true)
        val red = base.withHue(0f)
        assertEquals(0f, red.hue, 0.001f)
        // Same part definition yields identical ARGB after only changing hue.
        assertEquals(
            hslToArgb(0f, red.background.saturation, red.background.luminance),
            hslToArgb(red.hue, red.background.saturation, red.background.luminance)
        )
        // Changing saturation alone keeps the field hue intact.
        val edited = red.withTone(RgbPart.TEXT, red.text.copy(saturation = 0.1f))
        assertEquals(red.hue, edited.hue, 0.001f)
        assertNotEquals(red.text.saturation, edited.text.saturation)
        assertEquals(red.text.luminance, edited.text.luminance, 0.001f)
    }

    @Test
    fun paletteConfigJsonRoundTripKeepsFieldsAndSignColors() {
        var config = ThemePaletteConfig.defaultFor(dark = true)
        config = config.updateField(ThemeField.PRIMARY) { it.withHue(123f) }
        config = config.copy(
            sign = SignPalette(
                background = SignPartColor(200f, 0.4f, 0.2f),
                border = SignPartColor(10f, 0.8f, 0.5f),
                text = SignPartColor(55f, 0.9f, 0.7f)
            )
        )
        val decoded = ThemePaletteConfig.decode(config.toJson(), dark = true)
        assertEquals(123f, decoded.palette(ThemeField.PRIMARY).hue, 0.001f)
        assertEquals(200f, decoded.sign.background.hue, 0.001f)
        assertEquals(0.8f, decoded.sign.border.saturation, 0.001f)
        assertEquals(0.7f, decoded.sign.text.luminance, 0.001f)
        // Unwritten fields still fall back to complete defaults.
        assertEquals(ThemeField.OK.defaultPalette(true), decoded.palette(ThemeField.OK))
    }

    @Test
    fun presetsCopyNamedGroupsAndCustomStaysIndependent() {
        val dark = true
        var config = ThemePaletteConfig.defaultFor(dark)
        config = config.updateField(ThemeField.PRIMARY) { it.withHue(310f) }
        val withPreset = config.applyPreset(ThemeField.INFO, ButtonPreset.PRIMARY, dark)
        assertEquals(310f, withPreset.palette(ThemeField.INFO).hue, 0.001f)
        assertEquals(ButtonPreset.PRIMARY, withPreset.detectPreset(ThemeField.INFO, dark))

        val custom = withPreset.applyPreset(ThemeField.INFO, ButtonPreset.CUSTOM, dark)
        assertEquals(ThemeField.INFO.defaultPalette(dark), custom.palette(ThemeField.INFO))
        assertEquals(ButtonPreset.CUSTOM, custom.detectPreset(ThemeField.INFO, dark))
        // Editing one field does not mutate the primary group palette.
        assertEquals(310f, custom.palette(ThemeField.PRIMARY).hue, 0.001f)
    }

    @Test
    fun hslConversionProducesExpectedPrimaryAndGreyscale() {
        assertEquals(0xFFFF0000.toInt(), hslToArgb(0f, 1f, 0.5f))
        assertEquals(0xFFFFFFFF.toInt(), hslToArgb(200f, 0f, 1f))
        assertEquals(0xFF000000.toInt(), hslToArgb(200f, 0f, 0f))
        assertEquals(0xFF00FF00.toInt(), hslToArgb(120f, 1f, 0.5f))
        // Invalid hue values wrap around.
        assertEquals(hslToArgb(0f, 0.8f, 0.5f), hslToArgb(360f, 0.8f, 0.5f))
        assertTrue(normalizeHue(-30f) == 330f)
    }

    @Test
    fun decodeMalformedJsonFallsBackToDefaults() {
        val decoded = ThemePaletteConfig.decode("{not-json", dark = false)
        assertEquals(ThemeField.PRIMARY.defaultPalette(false), decoded.palette(ThemeField.PRIMARY))
        assertEquals(SignPalette.Default, decoded.sign)
    }
}
