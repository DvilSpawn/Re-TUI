package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Fluid: a small fluid simulation (stable fluids, about 40 cells across) printed like an LED panel. Each fluid cell is
 * a 7x7 block of pixels showing how much dye is in it: nothing, a faint dot, a ring, a wider ring, then a solid square.
 * A finger stirs the fluid and pours dye; the dye rises like smoke, curls, and fades to black, and once it is gone the
 * screen stops drawing. The "gentle" and "lively" looks add puffs on their own. Colour is rainbow (each puff a new hue,
 * speckled) or one ink.
 */
class FluidView(context: Context) : PixelWallpaperView(context, (COLS * P).toFloat()), InkChoice {
    companion object {
        const val SCENE = "fluid"
        const val STILL = "still"
        const val GENTLE = "gentle"
        const val LIVELY = "lively"
        val LOOKS = listOf(STILL, GENTLE, LIVELY)
        const val RAINBOW = "rainbow"
        private const val COLS = 40
        /** Pixels per fluid cell. */
        private const val P = 7
        private const val BLACK = 0xFF000000.toInt()
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: STILL
        set(value) { field = value; nextPuff = 0L; wake(); invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE, RAINBOW)
        set(value) { field = value; ink = PixelInks.ink(value); invalidate() }
    private var ink = PixelInks.ink(color)
    override val inkColor: Int get() = ink
    override val extraChoices: List<String> get() = listOf(RAINBOW)
    private val rainbow get() = color == RAINBOW

    private var w = 0; private var h = 0; private var n = 0
    private var u = FloatArray(0); private var v = FloatArray(0); private var u0 = FloatArray(0); private var v0 = FloatArray(0)
    private var r = FloatArray(0); private var g = FloatArray(0); private var b = FloatArray(0)
    private var r0 = FloatArray(0); private var g0 = FloatArray(0); private var b0 = FloatArray(0)
    private var pressure = FloatArray(0); private var divergence = FloatArray(0); private var curl = FloatArray(0)
    private var energy = 0f
    private var nextPuff = 0L
    private var hue = Random.nextFloat()
    private var fingerX = Float.NaN; private var fingerY = Float.NaN; private var fingerHue = 0f; private var fingerTravel = 0f

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: STILL
        color = RetuiWallpaperSettings.inkColor(context, SCENE, RAINBOW)
    }
    override fun signatureColors(): IntArray = intArrayOf(BLACK, PixelDither.mix(BLACK, ink, 0.5f), ink)
    override val animated: Boolean get() = energy > 0.003f || look != STILL || !fingerX.isNaN()
    override fun frameDelayMs(): Long = if (animated) 33L else 60_000L

    override fun onGrid(width: Int, height: Int) {
        w = max(4, gw / P); h = max(4, gh / P); n = w * h
        u = FloatArray(n); v = FloatArray(n); u0 = FloatArray(n); v0 = FloatArray(n)
        r = FloatArray(n); g = FloatArray(n); b = FloatArray(n); r0 = FloatArray(n); g0 = FloatArray(n); b0 = FloatArray(n)
        pressure = FloatArray(n); divergence = FloatArray(n); curl = FloatArray(n)
        energy = 0f
    }

    // ---- dye ----

    private fun hsv(hue: Float, sat: Float, value: Float): FloatArray {
        val hh = ((hue % 1f) + 1f) % 1f * 6f; val i = floor(hh).toInt(); val f = hh - i
        val p = value * (1 - sat); val q = value * (1 - f * sat); val t = value * (1 - (1 - f) * sat)
        return when (i % 6) { 0 -> floatArrayOf(value, t, p); 1 -> floatArrayOf(q, value, p); 2 -> floatArrayOf(p, value, t)
            3 -> floatArrayOf(p, q, value); 4 -> floatArrayOf(t, p, value); else -> floatArrayOf(value, p, q) }
    }
    private fun nextHue(): Float { hue = (hue + 0.13f + Random.nextFloat() * 0.2f) % 1f; return hue }
    private fun inkRgb() = floatArrayOf((ink shr 16 and 255) / 255f, (ink shr 8 and 255) / 255f, (ink and 255) / 255f)

    /** A gaussian blob of push and dye at [x], [y] (fluid cells). Rainbow dye is speckled cell by cell, as in LED art. */
    private fun splat(x: Float, y: Float, fx: Float, fy: Float, baseHue: Float, radius: Float, amount: Float) {
        val rr = radius * radius
        val single = if (rainbow) null else inkRgb()
        for (yy in max(0, floor(y - 3 * radius).toInt()) until min(h, (y + 3 * radius).toInt() + 1))
            for (xx in max(0, floor(x - 3 * radius).toInt()) until min(w, (x + 3 * radius).toInt() + 1)) {
                val dx = xx + 0.5f - x; val dy = yy + 0.5f - y
                val k = exp(-(dx * dx + dy * dy) / rr)
                if (k < 0.01f) continue
                val i = yy * w + xx
                u[i] += fx * k; v[i] += fy * k
                val c = single ?: if (Random.nextFloat() < 0.07f) floatArrayOf(1f, 1f, 1f)
                    else hsv(baseHue + (Random.nextFloat() - 0.5f) * 0.32f, 0.6f + Random.nextFloat() * 0.4f, 1f)
                val a = k * amount * (0.6f + Random.nextFloat() * 0.8f)
                r[i] += c[0] * a; g[i] += c[1] * a; b[i] += c[2] * a
            }
        energy = 1f
    }

    // ---- stable fluids ----

    private fun advect(dst: FloatArray, src: FloatArray, dt: Float, keep: Float) {
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val px = (x - dt * u[i]).coerceIn(0f, w - 1.001f); val py = (y - dt * v[i]).coerceIn(0f, h - 1.001f)
            val x0 = px.toInt(); val y0 = py.toInt(); val fx = px - x0; val fy = py - y0; val j = y0 * w + x0
            dst[i] = keep * ((src[j] * (1 - fx) + src[j + 1] * fx) * (1 - fy) + (src[j + w] * (1 - fx) + src[j + w + 1] * fx) * fy)
        }
    }

    private fun project() {
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            divergence[i] = -0.5f * (u[i + 1] - u[i - 1] + v[i + w] - v[i - w]); pressure[i] = 0f
        }
        repeat(20) {
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                pressure[i] = (divergence[i] + pressure[i - 1] + pressure[i + 1] + pressure[i - w] + pressure[i + w]) / 4f
            }
        }
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            u[i] -= 0.5f * (pressure[i + 1] - pressure[i - 1]); v[i] -= 0.5f * (pressure[i + w] - pressure[i - w])
        }
        for (x in 0 until w) { u[x] = 0f; v[x] = 0f; u[(h - 1) * w + x] = 0f; v[(h - 1) * w + x] = 0f }
        for (y in 0 until h) { u[y * w] = 0f; v[y * w] = 0f; u[y * w + w - 1] = 0f; v[y * w + w - 1] = 0f }
    }

    /** Vorticity confinement: puts back the small swirls the coarse grid smooths away. */
    private fun swirl(dt: Float) {
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x; curl[i] = 0.5f * (v[i + 1] - v[i - 1] - u[i + w] + u[i - w])
        }
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x
            var nx = 0.5f * (abs(curl[i + 1]) - abs(curl[i - 1])); var ny = 0.5f * (abs(curl[i + w]) - abs(curl[i - w]))
            val l = hypot(nx, ny) + 1e-5f; nx /= l; ny /= l
            u[i] += dt * 0.35f * ny * curl[i]; v[i] -= dt * 0.35f * nx * curl[i]
        }
    }

    override fun step(seconds: Float) {
        if (n == 0) return
        val now = SystemClock.uptimeMillis()
        if (look != STILL && now > nextPuff) {
            val count = if (look == LIVELY && Random.nextBoolean()) 2 else 1
            repeat(count) {
                val a = Random.nextFloat() * 2 * PI.toFloat(); val speed = 6f + Random.nextFloat() * 10f
                splat(3 + Random.nextFloat() * (w - 6), h * (0.35f + Random.nextFloat() * 0.6f),
                    cos(a) * speed, -abs(sin(a)) * speed, nextHue(), 2.4f + Random.nextFloat() * 1.5f, 1.1f)
            }
            nextPuff = now + if (look == LIVELY) 500L + Random.nextLong(900L) else 1800L + Random.nextLong(2600L)
        }
        if (energy <= 0.003f) return
        val s = 30f * min(seconds.takeIf { it > 0f } ?: (1f / 30f), 1f / 20f)
        // Buoyancy: dye rises, as smoke does.
        for (i in 0 until n) v[i] -= s * 0.9f * max(r[i], max(g[i], b[i]))
        swirl(s)
        project()
        u.copyInto(u0); v.copyInto(v0)
        advect(u, u0, s, 0.985f); advect(v, v0, s, 0.985f)
        project()
        r.copyInto(r0); g.copyInto(g0); b.copyInto(b0)
        advect(r, r0, s, 0.982f); advect(g, g0, s, 0.982f); advect(b, b0, s, 0.982f)
        // Bright dye fades faster, then lingers as a dim haze.
        var e = 0f
        for (i in 0 until n) {
            val m = r[i] + g[i] + b[i]
            if (m > 0.9f) { val k = 1 - 0.02f * s; r[i] *= k; g[i] *= k; b[i] *= k }
            if (m > e) e = m
        }
        energy = e
        if (e < 0.003f) { r.fill(0f); g.fill(0f); b.fill(0f); u.fill(0f); v.fill(0f); energy = 0f }
    }

    // ---- drawing, into the pixel grid ----

    override fun render() {
        px.fill(BLACK)
        if (n == 0 || energy <= 0f) return
        val ox = (gw - w * P) / 2 + P / 2; val oy = (gh - h * P) / 2 + P / 2
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val m = max(r[i], max(g[i], b[i]))
            if (m < 0.02f) continue
            val level = min(1f, (m * 1.5f).pow(0.65f))
            val k = 255f / max(m, 1e-4f) * min(1f, 0.2f + level)
            val c = (0xFF shl 24) or ((r[i] * k).toInt().coerceIn(0, 255) shl 16) or ((g[i] * k).toInt().coerceIn(0, 255) shl 8) or
                (b[i] * k).toInt().coerceIn(0, 255)
            val cx = ox + x * P; val cy = oy + y * P
            when {
                level < 0.22f -> plot(cx, cy, c)
                level < 0.5f -> ring(cx, cy, 1, c)
                level < 0.9f -> ring(cx, cy, 2, c)
                else -> { for (dy in -2..2) for (dx in -2..2) if (abs(dx) + abs(dy) < 4) plot(cx + dx, cy + dy, c) }
            }
        }
    }
    private fun plot(x: Int, y: Int, c: Int) { if (x in 0 until gw && y in 0 until gh) px[y * gw + x] = c }
    /** A square ring of half-size [s] with its corners cut, so it reads rounded. */
    private fun ring(cx: Int, cy: Int, s: Int, c: Int) {
        for (d in -s..s) for (e in -s..s) {
            if (abs(d) != s && abs(e) != s) continue
            if (s > 1 && abs(d) == s && abs(e) == s) continue
            plot(cx + d, cy + e, c)
        }
    }

    // ---- touch: stir and pour ----

    override fun handleTouch(event: MotionEvent) {
        val ox = (gw - w * P) / 2f; val oy = (gh - h * P) / 2f
        val x = ((event.x - screenX(0f)) / cell - ox) / P; val y = ((event.y - screenY(0f)) / cell - oy) / P
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fingerHue = nextHue(); fingerTravel = 0f
                splat(x, y, 0f, -4f, fingerHue, 2.2f, 0.9f)
                fingerX = x; fingerY = y
            }
            MotionEvent.ACTION_MOVE -> if (!fingerX.isNaN()) {
                val dx = x - fingerX; val dy = y - fingerY; val d = hypot(dx, dy)
                if (d >= 0.3f) {
                    fingerTravel += d
                    if (fingerTravel > 12f) { fingerHue = nextHue(); fingerTravel = 0f }
                    splat(x, y, dx * 9f, dy * 9f, fingerHue, 1.8f, 0.5f)
                    fingerX = x; fingerY = y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerX = Float.NaN; fingerY = Float.NaN }
        }
        wake(); invalidate()
    }
}
