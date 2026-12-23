package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPlacementTest {
    @Test
    fun onlyTheAskedHomeTakesTheWidgetAndOnlyOnce() {
        WidgetPlacement.request("clock", WidgetPlacement.MONO)
        assertNull(WidgetPlacement.take(WidgetPlacement.TERMINAL))
        assertTrue(WidgetPlacement.waiting(WidgetPlacement.MONO))
        assertEquals("clock", WidgetPlacement.take(WidgetPlacement.MONO))
        assertNull(WidgetPlacement.take(WidgetPlacement.MONO))
        assertFalse(WidgetPlacement.waiting(WidgetPlacement.MONO))
    }

    @Test
    fun aNewerRequestReplacesTheOlder() {
        WidgetPlacement.request("a", WidgetPlacement.PANE)
        WidgetPlacement.request("b", WidgetPlacement.TERMINAL)
        assertNull(WidgetPlacement.take(WidgetPlacement.PANE))
        assertEquals("b", WidgetPlacement.take(WidgetPlacement.TERMINAL))
    }

    @Test
    fun modesMapToTheirHome() {
        assertEquals(WidgetPlacement.TERMINAL, WidgetPlacement.forMode("terminal"))
        assertEquals(WidgetPlacement.MONO, WidgetPlacement.forMode(" Mono "))
        assertEquals(WidgetPlacement.PANE, WidgetPlacement.forMode("classic"))
        assertNull(WidgetPlacement.forMode("dot"))
    }

    @Test
    fun sizeComesFromTheHeader() {
        assertEquals(4 to 2, WidgetPlacement.size("-- name = \"x\"\n-- size = \"4x2\"\n"))
        assertEquals(2 to 2, WidgetPlacement.size("print(1)"))
    }
}
