package ohi.andre.consolelauncher.wallpaper.pixel

import ohi.andre.consolelauncher.wallpaper.astro.AstroChartView
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class NewWallpapersTest {
    // ---- BZ ----

    /** Ticks until a wave first reaches (x, y), in seconds, or null if none did within [limit] seconds. */
    private fun arrival(dish: BzDish, x: Int, y: Int, limit: Float): Float? {
        while (dish.time < limit) {
            dish.tick(refill = false)
            if (dish.age(x, y) < BzDish.TICK * 1.5f) return dish.time
        }
        return null
    }

    @Test
    fun aCentresRingsStopAtItsReach() {
        val dish = BzDish(45, 45, 1, busy = false).apply { flood = 0f }
        dish.addCentre(22f, 22f, life = 1000f, reach = 6f, now = true)
        repeat((3f / BzDish.TICK).toInt()) { dish.tick(refill = false) }
        assertTrue("inside the reach the ring passed", dish.age(22 + 5, 22) < 3f)
        assertTrue("beyond the reach nothing fired", dish.age(22 + 10, 22) > 1e6f)
    }

    @Test
    fun ringsAreRoundNotDiamonds() {
        val straight = arrival(BzDish(45, 45, 1, false).apply { flood = 0f; addCentre(22f, 22f, 1000f, 20f, true) }, 22 + 8, 22, 5f)!!
        val diagonal = arrival(BzDish(45, 45, 1, false).apply { flood = 0f; addCentre(22f, 22f, 1000f, 20f, true) }, 22 + 6, 22 + 6, 5f)!!
        // Same distance (8 vs 8.5 cells) should arrive at nearly the same time at 4 cells a second.
        assertEquals(8f / BzDish.SPEED, straight, 0.2f)
        assertEquals(hypot(6f, 6f) / BzDish.SPEED, diagonal, 0.2f)
    }

    @Test
    fun theDishFloodsThenClears() {
        val dish = BzDish(45, 100, 3, busy = false).apply { populate() }
        var most = 0f; var least = 1f
        repeat((20f / BzDish.TICK).toInt()) {
            dish.tick()
            var lit = 0
            for (y in 0 until 100) for (x in 0 until 45) if (dish.age(x, y) < 0.9f) lit++
            val share = lit / 4500f
            most = maxOf(most, share); least = minOf(least, share)
        }
        assertTrue("a flood lights most of the dish ($most)", most > 0.5f)
        assertTrue("between floods it clears ($least)", least < 0.35f)
    }

    // ---- Storm ----

    @Test
    fun aSmallLowCirclesTheBigOneThenMerges() {
        val storm = StormSystem(45, 100, 9, fronts = false)
        val big = storm.lows.single()
        val startStrength = big.strength
        // Spin up a small low a little east of the cyclone, then let go.
        repeat(20) { storm.step(0.05f, big.x + 12, big.y) }
        storm.step(0.05f, Float.NaN, Float.NaN)
        assertEquals(2, storm.lows.size)
        val small = storm.lows.first { it !== big }
        val startAngle = atan2(small.y - big.y, small.x - big.x)
        var turned = 0f; var last = startAngle
        var steps = 0
        while (storm.lows.size > 1 && steps < 4000) {
            storm.step(0.05f, Float.NaN, Float.NaN)
            if (storm.lows.size > 1) {
                val a = atan2(small.y - big.y, small.x - big.x)
                var d = a - last; if (d > Math.PI) d -= (2 * Math.PI).toFloat(); if (d < -Math.PI) d += (2 * Math.PI).toFloat()
                turned += d; last = a
            }
            steps++
        }
        assertEquals("they merged", 1, storm.lows.size)
        assertTrue("it swung round the big one first ($turned rad)", abs(turned) > 0.5f)
        assertTrue("the survivor grew", storm.lows.single().strength > startStrength - 0.1f)
    }

    @Test
    fun atMostFiveLowsStayLive() {
        val storm = StormSystem(400, 400, 2, fronts = false)
        for (i in 0 until 7) {
            repeat(5) { storm.step(0.05f, 30f + i * 50f, 300f) }
            storm.step(0.05f, Float.NaN, Float.NaN)
        }
        repeat(5) { storm.step(0.05f, 380f, 380f) }
        assertTrue(storm.lows.count { !it.fading } <= StormSystem.MAX_LOWS)
    }

    // ---- inks ----

    @Test
    fun worldInksHalftoneInTheChosenColour() {
        val frame = IntArray(64) { 0xFF000000.toInt() or (it * 4 shl 16) or (it * 4 shl 8) or it * 4 }
        val world = frame.copyOf().also { WorldInks.apply(it, 8, 8, WorldInks.WORLD) }
        assertTrue(world.contentEquals(frame))
        val mono = frame.copyOf().also { WorldInks.apply(it, 8, 8, WorldInks.MONO) }
        assertTrue(mono.all { it == 0xFF000000.toInt() || it == 0xFFFFFFFF.toInt() })
        val amber = frame.copyOf().also { WorldInks.apply(it, 8, 8, "amber") }
        assertTrue(amber.all { it == 0xFF000000.toInt() || it == PixelInks.PRESETS.getValue("amber") })
    }

    @Test
    fun astrosOldMonochromeSwitchBecomesTheMonoInk() {
        assertEquals(WorldInks.MONO, AstroChartView.inkBeforeInks(true))
        assertEquals(WorldInks.WORLD, AstroChartView.inkBeforeInks(false))
    }

    @Test
    fun noiseCanTileDownAsWellAsAcross() {
        for (i in 0 until 20) {
            val x = i * 0.37f; val y = i * 0.53f
            assertEquals(AstroPixels.fbm(x, y, 5, 8, 4, 8), AstroPixels.fbm(x + 8, y + 8, 5, 8, 4, 8), 1e-5f)
        }
    }
}
