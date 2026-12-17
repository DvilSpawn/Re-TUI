package ohi.andre.consolelauncher.managers.modes

import ohi.andre.consolelauncher.wallpaper.pixel.DotTaps
import ohi.andre.consolelauncher.wallpaper.pixel.DotTaps.TapResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDoubleTapTest {
    private fun rule() = HomeDoubleTap.Rule(timeout = 300, holdAfter = 500, touchSlop = 8f, pairSlop = 100f)

    private fun HomeDoubleTap.Rule.tap(x: Float, at: Long, free: Boolean = true, lift: Long = 50, move: Float = 0f): Boolean {
        down(x, 100f, at, free)
        return up(x + move, 100f, at + lift)
    }

    @Test fun twoQuickTapsOnFreeSurfaceAreADoubleTap() {
        val r = rule()
        assertFalse(r.tap(100f, 0))
        assertTrue(r.tap(110f, 200))
        // The pair is used up: a third tap starts over.
        assertFalse(r.tap(110f, 400))
    }

    @Test fun aTapOnAControlBreaksThePair() {
        val r = rule()
        assertFalse(r.tap(100f, 0))
        assertFalse(r.tap(100f, 200, free = false))
        val s = rule()
        assertFalse(s.tap(100f, 0, free = false))
        assertFalse(s.tap(100f, 200))
    }

    @Test fun slowFarDraggedOrHeldTapsDoNotPair() {
        rule().let { assertFalse(it.tap(100f, 0)); assertFalse(it.tap(100f, 700)) }
        rule().let { assertFalse(it.tap(100f, 0)); assertFalse(it.tap(400f, 200)) }
        rule().let { assertFalse(it.tap(100f, 0)); assertFalse(it.tap(100f, 200, move = 40f)) }
        rule().let { assertFalse(it.tap(100f, 0, lift = 600)); assertFalse(it.tap(100f, 700)) }
    }

    @Test fun aSecondFingerOrCancelBreaksThePair() {
        val r = rule()
        assertFalse(r.tap(100f, 0))
        r.cancel()
        assertFalse(r.tap(100f, 200))
    }

    @Test fun dotDoubleTapIsTheLaunchersDoubleTap() {
        assertEquals(TapResult.WAIT, DotTaps.tapResult(true, null, 0, 300, doubleTapWanted = true))
        assertEquals(TapResult.LOCK, DotTaps.tapResult(true, true, 200, 300, doubleTapWanted = true))
        assertEquals(TapResult.TOGGLE, DotTaps.tapResult(true, true, 200, 300, doubleTapWanted = false))
    }

    @Test fun blackTogglesAtOnceWithoutDoubleTap() {
        assertEquals(TapResult.TOGGLE, DotTaps.tapResult(false, null, 0, 300, doubleTapWanted = false))
        assertEquals(TapResult.TOGGLE, DotTaps.tapResult(false, false, 100, 300, doubleTapWanted = false))
    }

    @Test fun blackDoubleTapLocksWhenWanted() {
        assertEquals(TapResult.WAIT, DotTaps.tapResult(false, null, 0, 300, doubleTapWanted = true))
        assertEquals(TapResult.LOCK, DotTaps.tapResult(false, false, 200, 300, doubleTapWanted = true))
        // Too late, or after a tap on the dot: a new wait, not a lock.
        assertEquals(TapResult.WAIT, DotTaps.tapResult(false, false, 400, 300, doubleTapWanted = true))
        assertEquals(TapResult.WAIT, DotTaps.tapResult(false, true, 200, 300, doubleTapWanted = true))
        assertEquals(TapResult.WAIT, DotTaps.tapResult(true, false, 200, 300, doubleTapWanted = true))
    }
}
