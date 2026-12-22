package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledWidgetsRefreshTest {
    @Test
    fun uneditedCopyOfAnOlderShippedScriptIsRefreshed() {
        assertTrue(BundledWidgets.shouldRefresh(current = "old", installed = "old", shipped = "new"))
    }

    @Test
    fun editedCopyIsLeftAlone() {
        assertFalse(BundledWidgets.shouldRefresh(current = "mine", installed = "old", shipped = "new"))
    }

    @Test
    fun copyOfUnknownOriginIsLeftAlone() {
        assertFalse(BundledWidgets.shouldRefresh(current = "old", installed = null, shipped = "new"))
    }

    @Test
    fun copyAlreadyOnTheShippedScriptIsLeftAlone() {
        assertFalse(BundledWidgets.shouldRefresh(current = "new", installed = "new", shipped = "new"))
    }

    @Test
    fun unrecordedCopyMatchingAnEarlierShippedScriptIsRefreshed() {
        val installed = BundledWidgets.installedAs(recorded = null, current = "old", previous = setOf("old"))
        assertTrue(BundledWidgets.shouldRefresh(current = "old", installed = installed, shipped = "new"))
    }

    @Test
    fun unrecordedEditedCopyIsLeftAlone() {
        val installed = BundledWidgets.installedAs(recorded = null, current = "mine", previous = setOf("old"))
        assertFalse(BundledWidgets.shouldRefresh(current = "mine", installed = installed, shipped = "new"))
    }

    @Test
    fun recordedInstallWinsOverTheShippedList() {
        val installed = BundledWidgets.installedAs(recorded = "old", current = "mine", previous = setOf("mine"))
        assertFalse(BundledWidgets.shouldRefresh(current = "mine", installed = installed, shipped = "new"))
    }
}
