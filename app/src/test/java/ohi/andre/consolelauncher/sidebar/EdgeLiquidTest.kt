package ohi.andre.consolelauncher.sidebar

import ohi.andre.consolelauncher.sidebar.EdgeLiquid.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** On a screen of 384 x 853 dp, with the tab 7 x 84 dp at its middle. */
class EdgeLiquidTest {
    private val screen = EdgeLiquid.Raster(384f, 853f)
    private val frame = 1f / 90
    private fun liquid(right: Boolean = false, y: Float = 400f) = EdgeLiquid(screen, 7f, 84f, right, y)
    private fun EdgeLiquid.frames(count: Int, each: () -> Unit = {}) = repeat(count) { advance(frame); trace(1.25f); each() }
    /** With the tab gone in and the liquid on its way out. */
    private fun out(right: Boolean = false, y: Float = 400f) = liquid(right, y).apply { ready = true; while (phase == Phase.IN) frames(1); swellOut() }

    /** The outline's loops that stand clear of the screen's edges. */
    private fun EdgeLiquid.free(): Int {
        var free = 0; var start = 0
        for (l in 0 until loops) {
            if ((start until loopEnds[l] step 2).all { points[it] > 1 && points[it] < 383 }) free++
            start = loopEnds[l]
        }
        return free
    }

    @Test fun whileItStandsOnTheEdgeItIsOneShape() {
        for (right in listOf(false, true)) for (dy in listOf(-90f, 0f, 90f)) {
            val it = out(right)
            it.move(if (right) 384 - 90f else 90f, 400 + dy)
            it.frames(90) { assertEquals("right $right, $dy", 1, it.loops) }
        }
    }

    @Test fun pulledTooFarTheNeckSnapsAndNothingStaysBehind() {
        val it = out()
        it.move(190f, 400f)
        var most = 0; var frames = 0
        while (it.free() == 0 && frames++ < 90) it.frames(1)
        assertTrue("never let go of the edge", it.free() == 1)
        it.frames(16) { most = maxOf(most, it.loops) }
        assertTrue("$most pieces", most <= 2)
        it.frames(30)
        assertEquals(1, it.loops)
        assertTrue("something is left at the edge", it.minX > 100)
    }

    @Test fun letGoItSinksInAtTheFingersHeightAndTheTabComesOutThere() {
        for (x in listOf(20f, 90f, 185f, 200f, 300f, 380f)) for (held in listOf(1, 6, 20, 90)) {
            val it = out()
            it.move(x, 600f); it.frames(held)
            val right = x > 192
            it.release(right, 600f)
            var frames = 0
            while (it.phase != Phase.GONE && frames++ < 180) it.frames(1)
            assertEquals("from $x after $held", Phase.GONE, it.phase)
            assertEquals(0, it.loops)
            assertEquals(right, it.onRight)
            it.frames(20); assertEquals("shows while its window moves", 0, it.loops)
            it.comeOut(7f)
            frames = 0
            while (it.phase != Phase.REST && frames++ < 180) it.frames(1) { assertEquals(0, it.loops) }
            assertEquals(Phase.REST, it.phase)
        }
    }

    @Test fun itStartsAndSinksInWithoutAHop() {
        val it = liquid().apply { ready = true }
        fun depths(count: Int) = (0 until count).map { _ -> it.advance(1f / 900); it.trace(1.25f); it.maxX }
        fun tab() = generateSequence { it.advance(1f / 900); if (it.phase == Phase.GONE) null else it.tabOut }
        it.move(90f, 400f)
        fun List<Float>.hop() = zipWithNext { a, b -> abs(a - b) }.maxOrNull()!!
        val into = (sequenceOf(7f) + tab()).toList()
        assertTrue("${into.last()} dp of the tab still show", into.last() < 0)
        assertTrue("${into.hop()} dp in a tenth of a frame, going in", into.hop() < 1)
        it.swellOut()
        val out = listOf(0f) + depths(600)
        assertTrue("${out.hop()} dp in a tenth of a frame, going out", out.hop() < 2)
        assertTrue("nothing to be seen for ${out.indexOfFirst { d -> d > 0 }} tenths of a frame", out.indexOfFirst { d -> d > 0 } <= 10)
        it.release(false, 400f)
        val home = generateSequence { if (it.phase == Phase.GONE) null else depths(1).first() }.toList()
        assertTrue("${home.hop()} dp in a tenth of a frame, sinking in", home.hop() < 3)
        assertTrue("${home[home.size - 2]} dp gone at once", home[home.size - 2] < 2)
    }

    @Test fun anyTabGoesInWholeAndSwingsNoFurtherThanTheSlimOne() {
        for (width in listOf(3.5f, 7f, 21f, 30f, 90f)) for (height in listOf(42f, 84f, 560f)) {
            val it = EdgeLiquid(screen, width, height, true, 400f)
            it.frames(9); assertTrue("gone without a window for the liquid", it.phase == Phase.IN && it.tabOut > 0)
            it.ready = true
            var frames = 0
            while (it.phase == Phase.IN && frames++ < 20) it.frames(1)
            assertTrue("$width dp wide, in after $frames frames", frames <= 4 && it.tabOut < 0)
            it.comeOut(width)
            var wide = 0f; var long = 0f; frames = 0
            while (it.phase != Phase.REST && frames++ < 120) it.frames(1) { wide = maxOf(wide, it.tabOut); long = maxOf(long, it.tabLength) }
            assertEquals(Phase.REST, it.phase)
            assertTrue("$wide of $width dp", wide < width + 6)
            assertTrue("${height * long} of $height dp", height * long < height + 14)
        }
    }

    @Test fun anyDragStaysTraceable() {
        val random = java.util.Random(35)
        repeat(60) {
            val drop = out(random.nextBoolean(), 60 + random.nextFloat() * 733)
            repeat(12) { drop.move(random.nextFloat() * 384, random.nextFloat() * 853); drop.frames(1 + random.nextInt(25)) { assertTrue("${drop.loops}", drop.loops <= 3) } }
            drop.release(random.nextBoolean(), 60 + random.nextFloat() * 733)
            var frames = 0
            while (drop.phase != Phase.GONE && frames++ < 270) drop.frames(1)
            assertEquals(Phase.GONE, drop.phase)
        }
    }

    @Test fun theOutlineHoldsStillWhereNothingMoves() {
        val it = out(); it.move(60f, 400f); it.frames(240)
        val x = it.maxX; it.frames(1)
        assertTrue(abs(it.maxX - x) < .05f)
    }
}
