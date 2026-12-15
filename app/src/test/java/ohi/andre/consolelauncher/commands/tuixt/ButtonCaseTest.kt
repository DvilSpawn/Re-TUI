package ohi.andre.consolelauncher.commands.tuixt

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonCaseTest {
    @Test fun capitalsBecomeSentenceCase() {
        assertEquals("Add reminder", TuixtTheme.buttonCase("ADD REMINDER"))
        assertEquals("Find/replace", TuixtTheme.buttonCase("FIND/REPLACE"))
        assertEquals("✓ Off", TuixtTheme.buttonCase("✓ OFF"))
    }

    @Test fun acronymsAndMixedCaseStay() {
        assertEquals("Add QR", TuixtTheme.buttonCase("ADD QR"))
        assertEquals("View & download", TuixtTheme.buttonCase("View & download"))
        assertEquals("x1", TuixtTheme.buttonCase("x1"))
        assertEquals("+", TuixtTheme.buttonCase("+"))
    }
}
