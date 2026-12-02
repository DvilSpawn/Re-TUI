package ohi.andre.consolelauncher.wallpaper.pixel

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class RippleRenderTest {
    private val ground = 0xFF000000.toInt()
    private val ink = 0xFFFFFFFF.toInt()

    /** The per-cell drawing the fast fill replaced. */
    private fun reference(field: RippleField, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        val palette = intArrayOf(ground, ink)
        for (y in 0 until h) for (x in 0 until w) {
            val slope = field.height(x - 1, y) - field.height(x + 1, y) + field.height(x, y - 1) - field.height(x, y + 1)
            out[y * w + x] = PixelDither.pick(abs(slope) * 0.12f, x, y, palette)
        }
        return out
    }

    @Test
    fun fastFillDrawsTheSamePixelsAsPerCellDithering() {
        val w = 37; val h = 53
        val field = RippleField(w, h)
        field.drop(5, 5, 3, 9f)          // near a corner, so edges are exercised
        field.drop(30, 40, 4, 6f)
        field.drop(18, 1, 2, 12f)        // clipped by the top edge
        val fast = IntArray(w * h)
        repeat(90) { step ->
            field.step()
            if (step % 7 == 0) {
                renderRippleSlopes(field, fast, w, h, ground, ink)
                assertArrayEquals("step $step", reference(field, w, h), fast)
            }
        }
    }

    @Test
    fun thresholdTableIsTheBayerPattern() {
        val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        for (y in 0 until 4) for (x in 0 until 4) {
            assertEquals((bayer[y * 4 + x] + 0.5f) / 16f, PixelDither.threshold(x, y), 0f)
        }
    }
}
