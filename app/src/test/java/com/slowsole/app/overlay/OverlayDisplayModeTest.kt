package com.slowsole.app.overlay

import com.slowsole.app.domain.model.WarningLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayDisplayModeTest {

    @Test
    fun hidesOverlayWhileSlowSoleIsVisibleEvenDuringRadarAlert() {
        val mode = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = true,
            alwaysOnDimmed = true,
            level = WarningLevel.RADAR_ALERT,
            isTemporarilyDismissed = false,
            shouldTriggerAlert = true
        )
        assertEquals(OverlayDisplayMode.HIDDEN, mode)
    }

    @Test
    fun showsDimmedSignWhenAlwaysOnEnabledAndSpeedBelowThreshold() {
        val mode = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            alwaysOnDimmed = true,
            level = WarningLevel.NONE,
            isTemporarilyDismissed = false,
            shouldTriggerAlert = false
        )
        assertEquals(OverlayDisplayMode.DIMMED_ALWAYS_ON, mode)
    }

    @Test
    fun hidesWhenAlwaysOnDisabledAndSpeedBelowThreshold() {
        val mode = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            alwaysOnDimmed = false,
            level = WarningLevel.NONE,
            isTemporarilyDismissed = false,
            shouldTriggerAlert = false
        )
        assertEquals(OverlayDisplayMode.HIDDEN, mode)
    }

    @Test
    fun showsActiveWarningOverOtherAppsOnOverspeedOrRadar() {
        val general = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            alwaysOnDimmed = true,
            level = WarningLevel.GENERAL_OVERSPEED,
            isTemporarilyDismissed = false,
            shouldTriggerAlert = false
        )
        val radar = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            alwaysOnDimmed = false,
            level = WarningLevel.RADAR_ALERT,
            isTemporarilyDismissed = false,
            shouldTriggerAlert = false
        )
        assertEquals(OverlayDisplayMode.ACTIVE_WARNING, general)
        assertEquals(OverlayDisplayMode.ACTIVE_WARNING, radar)
    }

    @Test
    fun fallsBackToDimmedWhenWarningDismissedAndAlwaysOnEnabled() {
        val mode = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            alwaysOnDimmed = true,
            level = WarningLevel.RADAR_ALERT,
            isTemporarilyDismissed = true,
            shouldTriggerAlert = false
        )
        assertEquals(OverlayDisplayMode.DIMMED_ALWAYS_ON, mode)
    }

    @Test
    fun retriggersActiveWarningEvenWhenPreviouslyDismissed() {
        val mode = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            alwaysOnDimmed = true,
            level = WarningLevel.RADAR_ALERT,
            isTemporarilyDismissed = true,
            shouldTriggerAlert = true
        )
        assertEquals(OverlayDisplayMode.ACTIVE_WARNING, mode)
    }
}
