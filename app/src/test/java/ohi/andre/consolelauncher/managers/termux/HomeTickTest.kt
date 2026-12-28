package ohi.andre.consolelauncher.managers.termux

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTickTest {
    private val minute = 29_000_000L * 60_000L

    @Test
    fun aHomeWaitsNoLongerThanTheTurnOfTheMinute() {
        assertEquals(15_000L, untilTick(15_000L, minute + 10_000L))
        assertEquals(3_050L, untilTick(15_000L, minute + 57_000L))
        assertEquals(51L, untilTick(15_000L, minute + 59_999L))
    }

    @Test
    fun aMinuteTakesNoMoreTicksThanBefore() {
        for ((most, times) in listOf(15_000L to 4, 10_000L to 6)) {
            var now = minute + 50L
            var ticks = 0
            // A few milliseconds late each time, as a handler is.
            while (now < minute + 10 * 60_000L) { ticks++; now += untilTick(most, now) + 7L }
            assertEquals(times * 10, ticks)
        }
    }
}
