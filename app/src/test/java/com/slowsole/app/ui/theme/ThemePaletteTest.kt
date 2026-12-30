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
    fun groupFieldsSharePaletteAndEditingPropagatesToAllMembers() {
        val dark = true
        var config = ThemePaletteConfig.defaultFor(dark)
        // A field linked to the Primär group resolves to the shared primary palette.
        val linked = config.applyPreset(ThemeField.INFO, ButtonPreset.PRIMARY, dark)
        assertEquals(ButtonPreset.PRIMARY, linked.detectPreset(ThemeField.INFO, dark))
        assertEquals(linked.palette(ThemeField.PRIMARY), linked.palette(ThemeField.INFO))

        // Changing the linked field updates the shared Primary palette; group label stays Primär.
        val edited = linked.updateField(ThemeField.INFO) { it.withHue(123f) }
        assertEquals(123f, edited.palette(ThemeField.INFO).hue, 0.001f)
        assertEquals(123f, edited.palette(ThemeField.PRIMARY).hue, 0.001f)
        assertEquals(ButtonPreset.PRIMARY, edited.detectPreset(ThemeField.INFO, dark))

        // Detaching keeps current colours independent and stays Custom after editing.
        val custom = edited.applyPreset(ThemeField.INFO, ButtonPreset.CUSTOM, dark)
        assertEquals(ButtonPreset.CUSTOM, custom.detectPreset(ThemeField.INFO, dark))
        assertEquals(123f, custom.palette(ThemeField.INFO).hue, 0.001f)
        val customEdited = custom.updateField(ThemeField.INFO) { it.withHue(40f) }
        assertEquals(40f, customEdited.palette(ThemeField.INFO).hue, 0.001f)
        assertEquals(123f, customEdited.palette(ThemeField.PRIMARY).hue, 0.001f)

        // Canonical button groups cannot be detached; editing stays in their group.
        assertEquals(ButtonPreset.PRIMARY, customEdited.detectPreset(ThemeField.PRIMARY, dark))
        val afterPrimaryEdit = customEdited.updateField(ThemeField.PRIMARY) { it.withHue(77f) }
        assertEquals(77f, afterPrimaryEdit.palette(ThemeField.PRIMARY).hue, 0.001f)
        assertEquals(ButtonPreset.PRIMARY, afterPrimaryEdit.detectPreset(ThemeField.PRIMARY, dark))
    }

    @Test
    fun groupAssignmentsSurviveJsonRoundTrip() {
        val dark = true
        val config = ThemePaletteConfig.defaultFor(dark)
            .applyPreset(ThemeField.INFO, ButtonPreset.SECONDARY, dark)
            .updateField(ThemeField.SECONDARY) { it.withHue(88f) }
        val decoded = ThemePaletteConfig.decode(config.toJson(), dark)
        assertEquals(ButtonPreset.SECONDARY, decoded.detectPreset(ThemeField.INFO, dark))
        assertEquals(88f, decoded.palette(ThemeField.INFO).hue, 0.001f)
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

    @Test
    fun autoContrastGuaranteesReadableTextAndIconLuminance() {
        // Dark background -> light text/icon; light background -> dark text/icon, keeping fixed hue.
        val darkBg = ThemePaletteConfig.defaultFor(dark = true)
            .updateField(ThemeField.PRIMARY) {
                it.withHue(210f)
                    .withTone(RgbPart.BACKGROUND, PartTone(0.7f, 0.15f))
                    .withTone(RgbPart.TEXT, PartTone(0.7f, 0.16f))
            }
        val fixedDark = darkBg.autoContrast(ThemeField.PRIMARY)
        assertEquals(210f, fixedDark.palette(ThemeField.PRIMARY).hue, 0.001f)
        assertTrue(fixedDark.palette(ThemeField.PRIMARY).text.luminance > 0.85f)
        assertTrue(fixedDark.palette(ThemeField.PRIMARY).icon.luminance > 0.85f)

        val lightBg = darkBg.updateField(ThemeField.PRIMARY) {
            it.withTone(RgbPart.BACKGROUND, PartTone(0.4f, 0.88f))
                .withTone(RgbPart.TEXT, PartTone(0.4f, 0.86f))
        }
        val fixedLight = lightBg.autoContrast(ThemeField.PRIMARY)
        assertTrue(fixedLight.palette(ThemeField.PRIMARY).text.luminance < 0.2f)
    }

    @Test
    fun resetFieldRestoresOnlyTargetFieldAndCuratedThemesRoundTrip() {
        val edited = ThemePaletteConfig.defaultFor(dark = true)
            .updateField(ThemeField.PRIMARY) { it.withHue(140f) }
            .updateField(ThemeField.SURFACE) { it.withHue(300f) }
        val resetPrimary = edited.resetField(ThemeField.PRIMARY, dark = true)
        assertEquals(ThemeField.PRIMARY.defaultPalette(true).hue, resetPrimary.palette(ThemeField.PRIMARY).hue, 0.001f)
        assertEquals(300f, resetPrimary.palette(ThemeField.SURFACE).hue, 0.001f)

        val themes = ThemePaletteConfig.curatedThemes(dark = true)
        assertTrue(themes.size >= 5)
        themes.forEach { preset ->
            val decoded = ThemePaletteConfig.decode(preset.config.toJson(), dark = true)
            assertEquals(preset.config.palette(ThemeField.PRIMARY).hue, decoded.palette(ThemeField.PRIMARY).hue, 0.001f)
        }
    }
}
