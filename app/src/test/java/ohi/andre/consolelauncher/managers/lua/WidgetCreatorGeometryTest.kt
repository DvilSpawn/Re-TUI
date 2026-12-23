package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetCreatorGeometryTest {
    @Test
    fun growingKeepsTheCentre() {
        // 86 wide from 85 (centre 128) grown to 172: starts at 42, centre still 128.
        assertEquals(42, WidgetCreator.recentre(85, 86, 172, 256))
        // Shrinking back returns it.
        assertEquals(85, WidgetCreator.recentre(42, 172, 86, 256))
    }

    @Test
    fun growingStaysOnTheCanvasWhenItFits() {
        // Near the right edge: pushed back so it ends at 256.
        assertEquals(84, WidgetCreator.recentre(200, 40, 172, 256))
        // Near the left edge: kept at 0.
        assertEquals(0, WidgetCreator.recentre(4, 40, 172, 256))
        // Wider than the canvas: centred, not clamped.
        assertEquals(-22, WidgetCreator.recentre(100, 56, 300, 256))
    }

    @Test
    fun besideLeavesAGap() {
        // A caption right of a picture 0..128 starts at 132; left of one at 140 that is 86 wide starts at 50.
        assertEquals(132, WidgetCreator.beside(0, 128, 86, after = true))
        assertEquals(50, WidgetCreator.beside(140, 60, 86, after = false))
    }
}
