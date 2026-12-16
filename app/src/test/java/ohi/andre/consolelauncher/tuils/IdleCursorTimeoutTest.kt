package ohi.andre.consolelauncher.tuils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleCursorTimeoutTest {
    @Test
    fun blinksForThirtySecondsAfterTheLastInteraction() {
        assertTrue(idleCursorKeepsBlinking(lastWakeMs = 1_000, nowMs = 1_000))
        assertTrue(idleCursorKeepsBlinking(lastWakeMs = 1_000, nowMs = 30_999))
        assertFalse(idleCursorKeepsBlinking(lastWakeMs = 1_000, nowMs = 31_000))
        assertFalse(idleCursorKeepsBlinking(lastWakeMs = 1_000, nowMs = 600_000))
    }
}
