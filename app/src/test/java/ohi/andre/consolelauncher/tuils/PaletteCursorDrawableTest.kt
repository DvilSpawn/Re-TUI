package ohi.andre.consolelauncher.tuils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class PaletteCursorDrawableTest {
    @Test fun aCopyKeepsTheWidthAndFollowsTheColour() {
        val cursor = PaletteCursorDrawable(3).apply { colour = { 1 } }
        val copy = cursor.constantState.newDrawable() as PaletteCursorDrawable
        assertNotSame(cursor, copy)
        assertEquals(3, copy.intrinsicWidth)
        assertEquals(1, copy.colour())
        cursor.colour = { 2 }
        assertEquals(2, copy.colour())
        // A copy of the copy too, and its own colour is not the cursor's.
        assertEquals(2, (copy.constantState.newDrawable() as PaletteCursorDrawable).colour())
        copy.colour = { 3 }
        assertEquals(2, cursor.colour())
    }
}
