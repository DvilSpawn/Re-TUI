/*
 * Re:TUI adaptation of topowall's contour-wallpaper idea, redrawn on the pixel grid.
 * Source: https://github.com/gonzalezerik/topowall
 * Upstream license: MIT. See THIRD_PARTY_NOTICES.md.
 */
package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * Topo Noise: a height map printed on an LED panel, about 45 cells across. High ground is solid squares edged with a
 * band of hollow squares; lower down, contour lines are rings of dots in the dark. "Contours" draws outlines only.
 * The land slowly reshapes itself unless the look is a still one. A finger on low ground raises a hill, on high ground
 * sinks a hollow; a stroke keeps the way it started, and the land settles back once let go.
 */
class TopoView(context: Context) : PixelWallpaperView(context, (COLS * P).toFloat()), InkChoice {
    companion object {
        const val SCENE = "topo noise"
        const val TERRAIN = "terrain"
        const val CONTOURS = "contours"
        const val STILL_TERRAIN = "still terrain"
        const val STILL_CONTOURS = "still contours"
        val LOOKS = listOf(TERRAIN, CONTOURS, STILL_TERRAIN, STILL_CONTOURS)
        const val YELLOW = "yellow"
        private const val YELLOW_INK = 0xFFFAD21E.toInt()
        private const val COLS = 45
        /** Pixels per cell. */
        private const val P = 7
        private const val BLACK = 0xFF000000.toInt()
        private const val SOLID = 0.6f
        private const val RING = 0.46f
        private val LINES = floatArrayOf(RING - 0.14f, RING - 0.28f)
        private const val MAX_BUMPS = 40
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: TERRAIN
        set(value) { field = value; wake(); invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE, YELLOW)
        set(value) { field = value; ink = inkOf(value); invalidate() }
    private var ink = inkOf(color)
    override val inkColor: Int get() = ink
    override val extraChoices: List<String> get() = listOf(YELLOW)
    var seed = RetuiWallpaperSettings.topoSeed(context)
        private set

    private fun inkOf(choice: String) = if (choice == YELLOW) YELLOW_INK else PixelInks.ink(choice)
    private val drifting get() = look == TERRAIN || look == CONTOURS
    private val contours get() = look == CONTOURS || look == STILL_CONTOURS

    private class Bump(val x: Float, val y: Float, var amp: Float) { var held = true }
    private val bumps = ArrayList<Bump>()
    private var cw = 0; private var ch = 0
    private var height = FloatArray(0)
    private var time = 0f
    private var fingerX = Float.NaN; private var fingerY = Float.NaN; private var fingerDir = 0f

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: TERRAIN
        color = RetuiWallpaperSettings.inkColor(context, SCENE, YELLOW)
        seed = RetuiWallpaperSettings.topoSeed(context)
    }

    /** Different land. */
    fun regenerate() { seed++; invalidate() }

    override fun signatureColors(): IntArray = intArrayOf(BLACK, PixelDither.mix(BLACK, ink, 0.5f), ink)
    override val animated: Boolean get() = drifting || bumps.isNotEmpty() || !fingerX.isNaN()
    override fun frameDelayMs(): Long = if (animated) 66L else 60_000L
    override fun onGrid(width: Int, height: Int) {
        cw = max(1, gw / P); ch = max(1, gh / P)
        this.height = FloatArray(cw * ch)
    }

    // ---- the land ----

    private fun hash(x: Int, y: Int, z: Int): Float {
        var n = x * 374761393 + y * 668265263 + z * 1442695041 + seed * 974711
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)).toLong() and 0xFFFFFFFFL) / 4294967296f
    }
    private fun smooth(v: Float) = v * v * (3 - 2 * v)
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun noise(x: Float, y: Float, z: Float): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt(); val zi = floor(z).toInt()
        val xf = smooth(x - xi); val yf = smooth(y - yi); val zf = smooth(z - zi)
        fun plane(k: Int) = lerp(lerp(hash(xi, yi, k), hash(xi + 1, yi, k), xf), lerp(hash(xi, yi + 1, k), hash(xi + 1, yi + 1, k), xf), yf)
        return lerp(plane(zi), plane(zi + 1), zf)
    }
    private fun field(x: Float, y: Float): Float {
        var v = 0f; var amp = 1f; var f = 1f / 8f; var norm = 0f
        for (o in 0 until 2) {
            v += noise(x * f + o * 17, y * f - o * 9, time * 0.1f * (o + 1) + o * 5) * amp
            norm += amp; amp *= 0.35f; f *= 2.1f
        }
        v = (v / norm - 0.5f) * 2.4f + 0.5f
        for (b in bumps) { val dx = x - b.x; val dy = y - b.y; v += b.amp * exp(-(dx * dx + dy * dy) / 14f) }
        return v
    }

    override fun step(seconds: Float) {
        val dt = min(seconds, 0.1f)
        if (drifting) time += dt
        if (!fingerX.isNaN()) {
            // High ground under the finger sinks, low ground rises; a stroke keeps the way it started.
            if (fingerDir == 0f) fingerDir = if (field(fingerX, fingerY) >= 0.5f) -1f else 1f
            val near = bumps.firstOrNull { hypot(it.x - fingerX, it.y - fingerY) < 1.5f && sign(it.amp) == fingerDir }
            if (near != null) { near.amp = fingerDir * min(0.7f, abs(near.amp) + dt * 1.2f); near.held = true }
            else bumps += Bump(fingerX, fingerY, 0.15f * fingerDir)
        }
        val it = bumps.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (b.held) b.held = false else b.amp *= exp(-dt * 0.6f)
            if (abs(b.amp) < 0.01f) it.remove()
        }
        while (bumps.size > MAX_BUMPS) bumps.removeAt(0)
    }

    // ---- drawing ----

    private fun plot(x: Int, y: Int) { if (x in 0 until gw && y in 0 until gh) px[y * gw + x] = ink }

    private fun glyph(kind: Int, x0: Int, y0: Int) {
        when (kind) {
            // a 2x2 dot
            0 -> for (y in 2..3) for (x in 2..3) plot(x0 + x, y0 + y)
            // a hollow square
            1 -> for (k in 1..5) { plot(x0 + k, y0 + 1); plot(x0 + k, y0 + 5); plot(x0 + 1, y0 + k); plot(x0 + 5, y0 + k) }
            // a thick ring
            2 -> for (y in 0 until 6) for (x in 0 until 6) if (x < 2 || y < 2 || x > 3 || y > 3) plot(x0 + x, y0 + y)
            // solid
            else -> for (y in 0 until 6) for (x in 0 until 6) plot(x0 + x, y0 + y)
        }
    }

    private fun crosses(x: Int, y: Int, level: Float): Boolean {
        if (height[y * cw + x] < level) return false
        if (x > 0 && height[y * cw + x - 1] < level) return true
        if (x < cw - 1 && height[y * cw + x + 1] < level) return true
        if (y > 0 && height[(y - 1) * cw + x] < level) return true
        return y < ch - 1 && height[(y + 1) * cw + x] < level
    }

    override fun render() {
        px.fill(BLACK)
        if (cw * ch != height.size) return
        for (y in 0 until ch) for (x in 0 until cw) height[y * cw + x] = field(x.toFloat(), y.toFloat())
        val ox = (gw - cw * P) / 2; val oy = (gh - ch * P) / 2
        for (y in 0 until ch) for (x in 0 until cw) {
            val v = height[y * cw + x]; val gx = ox + x * P; val gy = oy + y * P
            if (!contours) {
                if (v >= SOLID) { glyph(3, gx, gy); continue }
                if (v >= RING) { glyph(if ((x + y) % 2 == 1) 1 else 2, gx, gy); continue }
            } else {
                if (crosses(x, y, SOLID) || crosses(x, y, RING)) { glyph(1, gx, gy); continue }
                if (v >= RING) continue
            }
            for (level in LINES) if (crosses(x, y, level)) { glyph(0, gx, gy); break }
        }
    }

    override fun handleTouch(event: MotionEvent) {
        val ox = (gw - cw * P) / 2f; val oy = (gh - ch * P) / 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) fingerDir = 0f
                fingerX = ((event.x - screenX(0f)) / cell - ox) / P - 0.5f
                fingerY = ((event.y - screenY(0f)) / cell - oy) / P - 0.5f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerX = Float.NaN; fingerY = Float.NaN }
        }
        wake(); invalidate()
    }
}
