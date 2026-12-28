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

    @Test
    fun buildStacksUnlessThePaneIsTooLowAndWideEnoughForTwoColumns() {
        fun left(width: Float, height: Float) = leftColumnWidth(width, height, 440f, 170f, 190f, 24f)
        assertEquals("An upright phone stacks everything", 0f, left(336f, 780f))
        assertEquals("Just high enough still stacks", 0f, left(788f, 440f))
        assertEquals("Too low but too narrow stays stacked", 0f, left(383f, 275f))
        assertEquals("Exactly wide enough gets both columns", 170f, left(384f, 275f))
        assertEquals("A sideways phone gives the log the wider column", 305.6f, left(788f, 275f), 0.01f)
        assertEquals("Long stage names take their room from the left column", 136f,
            leftColumnWidth(560f, 275f, 440f, 100f, 400f, 24f))
    }

    @Test
    fun buildLogTightensItsGapsBeforeDroppingOldStages() {
        val stages = FloatArray(7) { 30f }
        assertEquals("Room to spare keeps the usual gap", 6f, fittingGap(stages, 300f, 1f, 6f))
        assertEquals("Gaps shrink just enough", 3f, fittingGap(stages, 228f, 1f, 6f), 0.001f)
        assertEquals("All seven stages stay", 0, firstVisibleStage(stages, 6, 3f, 228f))
        assertEquals("Gaps never close completely", 1f, fittingGap(stages, 150f, 1f, 6f))
    }

    @Test
    fun buildLogKeepsTheNewestStagesWhenEvenTightGapsDoNotFit() {
        val stages = FloatArray(7) { 30f }
        assertEquals("Nothing is dropped until it has to be", 0, firstVisibleStage(stages, 3, 1f, 130f))
        assertEquals(1, firstVisibleStage(stages, 4, 1f, 130f))
        assertEquals(3, firstVisibleStage(stages, 6, 1f, 130f))
        assertEquals("A finished build keeps its last stage", 3, firstVisibleStage(stages, 7, 1f, 130f))
        assertEquals("The current stage shows even in a sliver", 5, firstVisibleStage(stages, 5, 1f, 10f))
        assertEquals("No stages is not an error", 0, firstVisibleStage(FloatArray(0), 0, 1f, 130f))
    }
}
