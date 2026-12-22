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
}
