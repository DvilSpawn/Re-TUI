package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import ohi.andre.consolelauncher.wallpaper.WallpaperScenes
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Crown Shyness: a forest canopy seen from above on the LED panel, about 45 cells across.
 *
 * Crowns are a weighted Voronoi diagram (bigger trees push their borders out). A cell is crack when its two nearest
 * crowns are almost equally near, so neighbours never touch; the cracks breathe slowly. Inside, each crown is a
 * cluster of lobes, brightest at their middles, and each crown has a tone (how densely its glyphs are lit), or in
 * "forest" its own colour. A few crowns are spiky palms. Wind sways the crowns; a finger pushes them apart and opens
 * the cracks, and they spring back.
 */
class CrownShynessView(context: Context) : PixelWallpaperView(context, (COLS * P).toFloat()), InkChoice {
    companion object {
        const val SCENE = "crown shyness"
        /** Each crown in its own colour: lime, olive, rust, silver, gold. */
        const val FOREST = "forest"
        private const val COLS = 45
        private const val P = 7
        private const val BLACK = 0xFF000000.toInt()
        private val FOREST_COLOURS = intArrayOf(
            0xFF9BC23C.toInt(), 0xFF6F8F2E.toInt(), 0xFFB8692F.toInt(), 0xFFC5D3BF.toInt(), 0xFFD8B43A.toInt(), 0xFF4F7A3A.toInt(), 0xFFA7B84A.toInt()
        )
        /** Lobe spacing, cells. */
        private const val LOBE = 2.7f
        /** Glyph per tone for a lobe's middle, inner ring, outer ring and crack (-1 = unlit). */
        private val TONES = arrayOf(intArrayOf(1, 0, 0, -1), intArrayOf(2, 1, 0, -1), intArrayOf(3, 2, 1, 0), intArrayOf(3, 3, 2, 1))
    }

    override var color: String = WallpaperScenes.ink(context, SCENE)
        set(value) { field = value; ink = inkOf(value); invalidate() }
    private var ink = inkOf(color)
    override val inkColor: Int get() = ink
    override val extraChoices: List<String> get() = WallpaperScenes.inkExtras(SCENE)
    var seed = RetuiWallpaperSettings.sceneSeed(context, SCENE)
        private set

    private fun inkOf(choice: String) = if (choice == FOREST) FOREST_COLOURS[0] else PixelInks.ink(choice)

    private class Crown(val hx: Float, val hy: Float, val weight: Float, val palm: Boolean, val tone: Int, val colour: Int,
                        val spin: Float, val phase: Float, val sway: Float) {
        var x = hx; var y = hy; var vx = 0f; var vy = 0f
    }

    private val crowns = ArrayList<Crown>()
    private var cw = 0; private var ch = 0
    private var t = 0f
    private var fingerX = Float.NaN; private var fingerY = Float.NaN

    override fun loadSettings() {
        color = WallpaperScenes.ink(context, SCENE)
        seed = RetuiWallpaperSettings.sceneSeed(context, SCENE)
        build()
    }

    /** A different canopy. */
    fun regenerate() { seed++; build(); invalidate() }

    override fun signatureColors(): IntArray =
        if (color == FOREST) intArrayOf(BLACK, FOREST_COLOURS[1], FOREST_COLOURS[0]) else intArrayOf(BLACK, PixelDither.mix(BLACK, ink, 0.5f), ink)
    override fun frameDelayMs(): Long = 66L

    override fun onGrid(width: Int, height: Int) {
        cw = max(1, gw / P); ch = max(1, gh / P)
        build()
    }

    private fun build() {
        crowns.clear()
        if (cw == 0) return
        val r = Random(seed * 7919L + 17)
        val nx = 4; val ny = max(3, (ch / 11.1f).roundToInt())
        val sx = cw.toFloat() / nx; val sy = ch.toFloat() / ny
        for (j in -1..ny) for (i in -1..nx) {
            if (r.nextFloat() < 0.12f) continue
            val hx = (i + 0.5f + (if (j and 1 == 1) 0.5f else 0f) + (r.nextFloat() - 0.5f) * 0.9f) * sx
            val hy = (j + 0.5f + (r.nextFloat() - 0.5f) * 0.9f) * sy
            crowns += Crown(hx, hy, (r.nextFloat() - 0.4f) * 3.2f, r.nextFloat() < 0.07f, r.nextInt(4),
                FOREST_COLOURS[r.nextInt(FOREST_COLOURS.size)], r.nextFloat() * 6.28f, r.nextFloat() * 6.28f, 0.75f + r.nextFloat() * 0.5f)
        }
    }

    override fun step(seconds: Float) {
        val dt = min(seconds, 0.1f)
        t += dt
        if (t > 10_000f) t -= 10_000f
        val gust = sin(t * 0.45f) * 0.7f + sin(t * 1.2f + 1) * 0.3f
        for (c in crowns) {
            val lag = sin(t * 0.9f - c.hx * 0.12f - c.hy * 0.03f + c.phase * 0.3f)
            val tx = c.hx + gust * 0.5f * c.sway + lag * 0.25f
            val ty = c.hy + cos(t * 0.7f + c.phase) * 0.2f
            var ax = (tx - c.x) * 3 - c.vx * 2.2f
            var ay = (ty - c.y) * 3 - c.vy * 2.2f
            if (!fingerX.isNaN()) {
                val dx = c.x - fingerX; val dy = c.y - fingerY
                val d = sqrt(dx * dx + dy * dy) + 0.5f
                val push = 60 * exp(-d * d / 90) / d
                ax += dx * push; ay += dy * push
            }
            c.vx += ax * dt; c.vy += ay * dt
            c.x += c.vx * dt; c.y += c.vy * dt
        }
    }

    private fun glyph(level: Int, x: Int, y: Int, ox: Int, oy: Int, colour: Int) {
        if (level < 0) return
        LedGlyphs.draw(px, gw, gh, min(level, LedGlyphs.SOLID), ox + x * P, oy + y * P, colour)
    }

    override fun render() {
        px.fill(BLACK)
        if (cw == 0 || crowns.isEmpty()) return
        val forest = color == FOREST
        val ox = (gw - cw * P) / 2; val oy = (gh - ch * P) / 2
        val fingerDown = !fingerX.isNaN()
        for (y in 0 until ch) for (x in 0 until cw) {
            var d1 = Float.MAX_VALUE; var d2 = Float.MAX_VALUE; var near = crowns[0]
            for (c in crowns) {
                val dx = x - c.x; val dy = y - c.y
                val d = sqrt(dx * dx + dy * dy) - c.weight
                if (d < d1) { d2 = d1; d1 = d; near = c } else if (d < d2) d2 = d
            }
            val edge = d2 - d1
            var gap = 0.55f + 0.25f * sin(t * 0.6f + AstroPixels.noise(x * 0.15f, y * 0.15f, 3) * 9) +
                (AstroPixels.noise(x * 0.6f, y * 0.6f, seed) - 0.5f) * 0.9f
            if (fingerDown) { val fx = x - fingerX; val fy = y - fingerY; gap += 2.4f * exp(-(fx * fx + fy * fy) / 50) }
            if (edge < gap) continue
            val colour = if (forest) near.colour else ink
            val lx = x - near.x; val ly = y - near.y
            if (near.palm) {
                val rr = sqrt(lx * lx + ly * ly)
                val ray = cos((atan2(ly, lx) + near.spin) * 7) > 0.55f - rr * 0.02f
                glyph(if (rr < 1.2f) 3 else if (ray && rr < 5 + near.weight) (if (rr < 3) 2 else 1) else -1, x, y, ox, oy, colour)
                continue
            }
            // The lobes ride with their crown as it sways.
            val qx = x - (near.x - near.hx); val qy = y - (near.y - near.hy)
            val gx = floor(qx / LOBE).toInt(); val gy = floor(qy / LOBE).toInt()
            var l1 = Float.MAX_VALUE; var l2 = Float.MAX_VALUE
            for (j in gy - 1..gy + 1) for (i in gx - 1..gx + 1) {
                val cx = (i + 0.15f + AstroPixels.noise(i.toFloat(), j.toFloat(), seed + 7) * 0.7f) * LOBE
                val cy = (j + 0.15f + AstroPixels.noise(i.toFloat(), j.toFloat(), seed + 8) * 0.7f) * LOBE
                val dx = qx - cx; val dy = qy - cy
                val d = sqrt(dx * dx + dy * dy)
                if (d < l1) { l2 = l1; l1 = d } else if (d < l2) l2 = d
            }
            val crack = l2 - l1 < 0.45f + (AstroPixels.noise(x * 0.9f, y * 0.9f, seed + 5) - 0.5f) * 0.5f
            var level = TONES[near.tone][if (crack) 3 else if (l1 < 0.9f) 0 else if (l1 < 1.6f) 1 else 2]
            if (edge < gap + 0.8f) level = min(level, 1)
            glyph(level, x, y, ox, oy, colour)
        }
    }

    override fun handleTouch(event: MotionEvent) {
        val ox = (gw - cw * P) / 2f; val oy = (gh - ch * P) / 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                fingerX = ((event.x - screenX(0f)) / cell - ox) / P - 0.5f
                fingerY = ((event.y - screenY(0f)) / cell - oy) / P - 0.5f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerX = Float.NaN; fingerY = Float.NaN }
        }
        invalidate()
    }
}
