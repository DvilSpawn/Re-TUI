package ohi.andre.consolelauncher.managers.termux

import org.junit.Assert.assertEquals
import org.junit.Test

class PowerlinePillMarksTest {
    @Test fun marksGoAroundTheNameAndKeepItsSpacesOutside() {
        assertEquals("" to " ", PowerlinePill.spaces("$ "))
        assertEquals(" " to "  ", PowerlinePill.spaces(" Shell  "))
        assertEquals("" to "", PowerlinePill.spaces("Picture"))
        assertEquals("" to "", PowerlinePill.spaces("a b"))
        assertEquals("  " to "", PowerlinePill.spaces("  "))
    }
}
