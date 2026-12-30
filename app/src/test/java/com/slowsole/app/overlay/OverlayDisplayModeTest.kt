package com.slowsole.app.overlay

import com.slowsole.app.domain.model.WarningLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayDisplayModeTest {

    private fun mode(
        isAppVisible: Boolean = false,
        level: WarningLevel = WarningLevel.NONE,
        dismissed: Boolean = false,
        trigger: Boolean = false
    ) = resolveOverlayDisplayMode(
        enabled = true,
        canDrawOverlays = true,
        isAppVisible = isAppVisible,
        level = level,
        isTemporarilyDismissed = dismissed,
        shouldTriggerAlert = trigger
    )

    @Test
    fun hidesOverlayWhileSlowSoleIsVisibleEvenDuringRadarAlert() {
        assertEquals(OverlayDisplayMode.HIDDEN, mode(isAppVisible = true, level = WarningLevel.RADAR_ALERT, trigger = true))
    }

    @Test
    fun noOverlayOverOtherAppsWhileBelowThreshold() {
        assertEquals(OverlayDisplayMode.HIDDEN, mode(level = WarningLevel.NONE))
    }

    @Test
    fun showsActiveWarningOverOtherAppsOnOverspeedOrRadar() {
        assertEquals(OverlayDisplayMode.ACTIVE_WARNING, mode(level = WarningLevel.GENERAL_OVERSPEED))
        assertEquals(OverlayDisplayMode.ACTIVE_WARNING, mode(level = WarningLevel.RADAR_ALERT))
    }

    @Test
    fun noSquareOverlayOnLockedPhoneWhenDarkLockScreenViewHandlesIt() {
        val mode = resolveOverlayDisplayMode(
            enabled = true,
            canDrawOverlays = true,
            isAppVisible = false,
            level = WarningLevel.RADAR_ALERT,
            isTemporarilyDismissed = false,
            shouldTriggerAlert = true,
            lockScreenViewHandlesWarning = true
        )
        assertEquals(OverlayDisplayMode.HIDDEN, mode)
    }

    @Test
    fun dismissedWarningHidesCompletely() {
        assertEquals(OverlayDisplayMode.HIDDEN, mode(level = WarningLevel.RADAR_ALERT, dismissed = true))
    }

    @Test
    fun retriggersActiveWarningEvenWhenPreviouslyDismissed() {
        assertEquals(
            OverlayDisplayMode.ACTIVE_WARNING,
            mode(level = WarningLevel.RADAR_ALERT, dismissed = true, trigger = true)
        )
    }

    private fun launch(
        enabled: Boolean = true,
        session: Boolean = true,
        showing: Boolean = false,
        dismissed: Boolean = false,
        locked: Boolean = true,
        screenOff: Boolean = false,
        warning: Boolean = false,
        attemptOnLockedUpdate: Boolean = false
    ) = shouldLaunchLockScreenView(
        enabled,
        session,
        showing,
        dismissed,
        locked,
        screenOff,
        warning,
        attemptOnLockedUpdate
    )

    @Test
    fun lockingThePhoneShowsDimmedLockScreenView() {
        assertTrue(launch(screenOff = true))
    }

    @Test
    fun alreadyLockedPhoneOnDriveStartOrRetryShowsDimmedViewWithoutWaitingForWarning() {
        assertTrue(launch(locked = true, screenOff = false, warning = false, attemptOnLockedUpdate = true))
        assertFalse(launch(locked = false, screenOff = false, warning = false, attemptOnLockedUpdate = true))
        assertFalse(launch(locked = true, dismissed = true, attemptOnLockedUpdate = true))
    }

    @Test
    fun lockScreenViewStaysOffAfterUserTurnedItOff() {
        assertFalse(launch(screenOff = true, dismissed = true))
    }

    @Test
    fun warningWakesLockedPhoneEvenAfterUserTurnedItOff() {
        assertTrue(launch(warning = true, dismissed = true))
    }

    @Test
    fun warningOnUnlockedPhoneUsesOverlayInsteadOfLockScreenView() {
        assertFalse(launch(warning = true, locked = false))
    }

    @Test
    fun nothingWhenAlwaysOnDisabledOrNoDriveOrAlreadyShowing() {
        assertFalse(launch(enabled = false, screenOff = true))
        assertFalse(launch(session = false, screenOff = true))
        assertFalse(launch(showing = true, warning = true))
    }
}
