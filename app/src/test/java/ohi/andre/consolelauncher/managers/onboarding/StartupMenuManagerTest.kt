package ohi.andre.consolelauncher.managers.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupMenuManagerTest {
    @Test
    fun heldHomeRoleDoesNotHideADifferentLauncher() {
        assertTrue(StartupMenuManager.needsHomePicker("com.dvil.tui_renewed", "com.android.launcher3", true))
        assertFalse(StartupMenuManager.needsHomePicker("launcher", "launcher", true))
        assertFalse(StartupMenuManager.needsHomePicker("launcher", null, true))
        assertFalse(StartupMenuManager.needsHomePicker("launcher", "android", true))
    }

    @Test
    fun withoutRoleSupportOnlyOurOwnHomeTargetSkipsThePicker() {
        assertTrue(StartupMenuManager.needsHomePicker("launcher", "other", false))
        assertTrue(StartupMenuManager.needsHomePicker("launcher", null, false))
        assertTrue(StartupMenuManager.needsHomePicker("launcher", "android", false))
        assertFalse(StartupMenuManager.needsHomePicker("launcher", "launcher", false))
    }

    @Test
    fun borderChoicesMapToTheExpectedStroke() {
        assertEquals(true to 4, StartupMenuManager.borderValues(StartupMenuManager.BORDER_DASHED))
        assertEquals(true to 0, StartupMenuManager.borderValues(StartupMenuManager.BORDER_SOLID))
        assertEquals(false to 4, StartupMenuManager.borderValues(StartupMenuManager.BORDER_NONE))
        assertEquals(true to 9, StartupMenuManager.borderValues(StartupMenuManager.BORDER_DASHED, 9))
        assertEquals(true to 0, StartupMenuManager.borderValues(StartupMenuManager.BORDER_SOLID, 9))
        assertEquals(false to 9, StartupMenuManager.borderValues(StartupMenuManager.BORDER_NONE, 9))
        assertEquals(true to 1, StartupMenuManager.borderValues(StartupMenuManager.BORDER_DASHED, 0))
        assertEquals(true to 24, StartupMenuManager.borderValues(StartupMenuManager.BORDER_DASHED, 99))
    }

    @Test
    fun basicKeepsNavigationAndLockWhileAdvancedHonorsTheDraft() {
        assertTrue(StartupMenuManager.selectedFeature(StartupMenuManager.BASIC, StartupMenuManager.APP_DRAWER, false))
        assertTrue(StartupMenuManager.selectedFeature(StartupMenuManager.BASIC, StartupMenuManager.MODULE_DOCK, false))
        assertTrue(StartupMenuManager.selectedFeature(StartupMenuManager.BASIC, StartupMenuManager.WIDGETS, false))
        assertFalse(StartupMenuManager.selectedFeature(StartupMenuManager.BASIC, StartupMenuManager.STATUS, true))
        assertTrue(StartupMenuManager.selectedFeature(StartupMenuManager.BASIC, StartupMenuManager.LOCK, false))
        assertFalse(StartupMenuManager.selectedFeature(StartupMenuManager.BASIC, StartupMenuManager.NOTIFICATIONS, true))
        assertFalse(StartupMenuManager.selectedFeature(StartupMenuManager.ADVANCED, StartupMenuManager.APP_DRAWER, false))
        assertTrue(StartupMenuManager.selectedFeature(StartupMenuManager.ADVANCED, StartupMenuManager.APP_DRAWER, true))
        assertTrue(StartupMenuManager.selectedFeature(StartupMenuManager.ADVANCED, StartupMenuManager.STATUS, true))
    }

    @Test
    fun advancedVisualEffectsRemainIndependent() {
        assertEquals(true to true, StartupMenuManager.effectValues(StartupMenuManager.ADVANCED, true, true))
        assertEquals(false to true, StartupMenuManager.effectValues(StartupMenuManager.ADVANCED, false, true))
        assertEquals(false to false, StartupMenuManager.effectValues(StartupMenuManager.BASIC, true, true))
    }
}
