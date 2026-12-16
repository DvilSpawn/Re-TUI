package ohi.andre.consolelauncher.managers.lua

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The koi tile's pond: three koi, lily pads with a lotus, duckweed and drifting petals, all shadowed, over whatever
 * is behind the tile (no water is drawn). It moves frame by frame here, so the Lua widget only says which colours to
 * use. A tap sends a ripple out from the finger, the koi near it dart away and the pads and petals are nudged.
 * Sizes are in canvas cells; the layout is made for 128×64 and scales to the grid it is given.
 */
internal class KoiPond(val w: Int, val h: Int) {
    private class Fish(var x: Float, var y: Float, var a: Float) {
        var v = 6f; var nerv = 0f; var ph = Random.nextFloat() * 6f; var tx = 0f; var ty = 0f
        val sx = FloatArray(RADII.size); val sy = FloatArray(RADII.size)
    }
    private class Pad(var x: Float, var y: Float, val hx: Float, val hy: Float, val r: Float, var rot: Float, val flower: Boolean) {
        var vx = 0f; var vy = 0f; val spin = (Random.nextFloat() - 0.5f) * 0.05f
    }
    private class Weed(val pad: Int, val ox: Float, val oy: Float)
    private class Petal(var x: Float, var y: Float, var vx: Float, var vy: Float)
    private class Ripple(val x: Float, val y: Float) { var age = 0f }

    private val sxf = w / 128f
    private val syf = h / 64f
    private val fish = List(3) { k ->
        Fish(w * (0.2f + k * 0.3f), h * (0.3f + k * 0.18f), Random.nextFloat() * 2f * PI.toFloat()).also { f ->
            for (i in RADII.indices) { f.sx[i] = f.x - cos(f.a) * i * SPACING; f.sy[i] = f.y - sin(f.a) * i * SPACING }
            pick(f)
        }
    }
    private val pads = listOf(
        floatArrayOf(22f, 16f, 7f, 0.6f, 1f), floatArrayOf(98f, 44f, 8.5f, 2.4f, 0f),
        floatArrayOf(112f, 13f, 5f, 4f, 0f), floatArrayOf(60f, 54f, 4f, 1f, 0f)
    ).map { (x, y, r, rot, flower) -> Pad(x * sxf, y * syf, x * sxf, y * syf, r, rot, flower > 0f) }
    private val weed = pads.indices.flatMap { k ->
        List(5) { val a = Random.nextFloat() * 2f * PI.toFloat(); val d = pads[k].r + 1.5f + Random.nextFloat() * 3f; Weed(k, cos(a) * d, sin(a) * d) }
    }
    private val petals = listOf(Petal(w * 0.3f, h * 0.45f, 0.8f, 0.2f), Petal(w * 0.62f, h * 0.3f, -0.6f, 0.3f))
    private val ripples = ArrayList<Ripple>()
    private var time = 0f

    /** The finished frame, ARGB per cell, 0 where nothing is drawn. */
    val pixels = IntArray(w * h)

    private fun pick(f: Fish) { f.tx = 12f + Random.nextFloat() * (w - 24f); f.ty = 10f + Random.nextFloat() * (h - 20f) }

    fun step(dt: Float) {
        time += dt
        for (f in fish) {
            f.nerv = (f.nerv - dt).coerceAtLeast(0f)
            if (hypot(f.tx - f.x, f.ty - f.y) < 6f || Random.nextFloat() < 0.004f) pick(f)
            if ((f.x < 8 || f.x > w - 8 || f.y < 7 || f.y > h - 7) && f.nerv <= 0f) {
                f.tx = w / 2f + (Random.nextFloat() - 0.5f) * 40f; f.ty = h / 2f + (Random.nextFloat() - 0.5f) * 16f
            }
            var want = atan2(f.ty - f.y, f.tx - f.x)
            for (g in fish) {
                if (g === f) continue
                val dx = f.x - g.x; val dy = f.y - g.y; val d = hypot(dx, dy)
                if (d in 0.001f..10f) want += wrap(atan2(dy, dx) - want) * 0.25f
            }
            val rate = if (f.nerv > 0f) 5f else 1.5f
            f.a = wrap(f.a + wrap(want - f.a).coerceIn(-rate * dt, rate * dt))
            val target = if (f.nerv > 0f) 26f else 6f
            f.v += (target - f.v) * min(1f, dt * if (f.nerv > 0f) 6f else 1.5f)
            f.x = (f.x + cos(f.a) * f.v * dt).coerceIn(4f, w - 4f)
            f.y = (f.y + sin(f.a) * f.v * dt).coerceIn(4f, h - 4f)
            f.ph += dt * (4f + f.v * 0.45f)
            f.sx[0] = f.x; f.sy[0] = f.y
            for (i in 1 until RADII.size) {
                val dx = f.sx[i] - f.sx[i - 1]; val dy = f.sy[i] - f.sy[i - 1]; val d = hypot(dx, dy).takeIf { it > 0f } ?: 1f
                f.sx[i] = f.sx[i - 1] + dx / d * SPACING; f.sy[i] = f.sy[i - 1] + dy / d * SPACING
            }
        }
        val damp = 0.9f.pow(dt * 12f)
        for (p in pads) {
            p.vx = (p.vx + (p.hx - p.x) * 0.25f * dt) * damp; p.vy = (p.vy + (p.hy - p.y) * 0.25f * dt) * damp
            p.x += p.vx * dt; p.y += p.vy * dt; p.rot += p.spin * dt + p.vx * 0.01f
        }
        for (q in petals) {
            q.vx += sin(time / 3f + q.y) * 0.02f * dt
            q.vx *= 0.97f.pow(dt * 12f)
            if (abs(q.vx) < 0.5f) q.vx += (if (q.vx < 0f) -0.3f else 0.3f) * dt
            q.vy *= 0.99f
            q.x += q.vx * dt; q.y += q.vy * dt
            if (q.x < -2f) q.x = w + 1f
            if (q.x > w + 2f) q.x = -1f
            if (q.y < 1f) q.vy = abs(q.vy)
            if (q.y > h - 2f) q.vy = -abs(q.vy)
        }
        ripples.forEach { it.age += dt }
        ripples.removeAll { it.age > RIPPLE_LIFE }
    }

    /** A tap at canvas cell ([x], [y]). */
    fun tap(x: Float, y: Float) {
        if (ripples.size < 6) ripples += Ripple(x, y)
        for (f in fish) {
            if (hypot(f.x - x, f.y - y) >= 48f) continue
            val away = atan2(f.y - y, f.x - x) + (Random.nextFloat() - 0.5f) * 0.6f
            f.nerv = 1.1f + Random.nextFloat() * 0.6f; f.v = maxOf(f.v, 16f)
            f.tx = (f.x + cos(away) * 45f).coerceIn(10f, w - 10f); f.ty = (f.y + sin(away) * 45f).coerceIn(8f, h - 8f)
        }
        fun push(ox: Float, oy: Float, strength: Float, apply: (Float, Float) -> Unit) {
            val dx = ox - x; val dy = oy - y; val d = hypot(dx, dy).takeIf { it > 0f } ?: 1f
            if (d < 34f) { val k = (1f - d / 34f) * strength; apply(dx / d * k, dy / d * k) }
        }
        pads.forEach { p -> push(p.x, p.y, 7f) { ax, ay -> p.vx += ax; p.vy += ay } }
        petals.forEach { q -> push(q.x, q.y, 14f) { ax, ay -> q.vx += ax; q.vy += ay } }
    }

    /**
     * Paints the frame into [pixels]: [colors] are the three koi; [mono] draws everything in [ink], with dithered
     * shadows, as Mono's one-ink rule asks.
     */
    fun render(colors: IntArray, mono: Boolean, ink: Int) {
        val b = pixels
        b.fill(0)
        val shadow = if (mono) ink else SHADOW
        fun index(x: Float, y: Float): Int {
            val ix = x.roundToInt(); val iy = y.roundToInt()
            return if (ix < 0 || iy < 0 || ix >= w || iy >= h) -1 else iy * w + ix
        }
        fun put(x: Float, y: Float, c: Int) { val i = index(x, y); if (i >= 0) b[i] = c }
        fun plot(x: Float, y: Float, c: Int, isShadow: Boolean) {
            val i = index(x, y); if (i < 0) return
            if (isShadow) {
                if (mono && ((i % w) and 1 == 1 || (i / w) and 1 == 1)) return
                if (b[i] != 0) return
            }
            b[i] = c
        }
        fun disc(cx: Float, cy: Float, r: Float, c: Int, sh: Boolean) {
            val rr = ceil(r).toInt()
            for (dy in -rr..rr) for (dx in -rr..rr) if (dx * dx + dy * dy <= r * r + 0.35f) plot(cx + dx, cy + dy, c, sh)
        }
        fun line(x0: Float, y0: Float, x1: Float, y1: Float, c: Int, sh: Boolean) {
            val n = ceil(hypot(x1 - x0, y1 - y0) * 1.5f).toInt() + 1
            for (i in 0..n) plot(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, c, sh)
        }
        // The koi, then their shadows under them.
        for (pass in 0..1) fish.forEachIndexed { k, f ->
            val sh = pass == 1
            val c = if (mono) ink else colors.getOrElse(k) { colors.lastOrNull() ?: ink }
            val o = if (sh) 3f else 0f
            drawFish(f) { px, py, r -> disc(px + o, py + o, r, if (sh) shadow else c, sh) }.let { parts ->
                parts.forEach { (x0, y0, x1, y1) -> line(x0 + o, y0 + o, x1 + o, y1 + o, if (sh) shadow else c, sh) }
            }
        }
        // Pads float above the koi, with a lotus on one, duckweed round them and petals drifting by.
        val padFill = if (mono) 0 else PAD; val padRim = if (mono) ink else PAD_RIM; val padVein = if (mono) ink else PAD_VEIN
        fun padShape(p: Pad, fn: (Float, Float, Float, Float) -> Unit) {
            val rr = ceil(p.r).toInt()
            for (dy in -rr..rr) for (dx in -rr..rr) {
                val d = hypot(dx.toFloat(), dy * 1.15f); if (d > p.r) continue
                val a = wrap(atan2(dy.toFloat(), dx.toFloat()) - p.rot)
                if (abs(a) < 0.34f && d > 0.8f) continue
                fn(p.x + dx, p.y + dy, d, a)
            }
        }
        pads.forEach { p -> padShape(p) { x, y, _, _ -> plot(x + 2f, y + 2f, shadow, true) } }
        pads.forEach { p ->
            padShape(p) { x, y, d, a ->
                val rim = d > p.r - 1f || (abs(abs(a) - 0.34f) < 0.14f && d > 1f)
                val vein = d > 1.6f && d < p.r - 1.4f && abs(sin(a * 2.5f)) < 0.12f
                if (mono) {
                    val dotted = vein && (x.roundToInt() + y.roundToInt()) and 1 == 0
                    put(x, y, if (rim || dotted) padRim else padFill)
                } else put(x, y, if (rim) padRim else if (vein) padVein else padFill)
            }
        }
        val pink = if (mono) ink else PETAL; val tip = if (mono) ink else PETAL_TIP; val gold = if (mono) 0 else GOLD
        val weedColor = if (mono) ink else WEED
        pads.filter { it.flower }.forEach { p ->
            val cx = p.x - 1f; val cy = p.y - 1f
            for ((dx, dy) in LOTUS) put(cx + dx, cy + dy, pink)
            for ((dx, dy) in LOTUS_TIPS) put(cx + dx, cy + dy, tip)
            put(cx, cy, gold)
        }
        weed.forEach { wd -> val p = pads[wd.pad]; plot(p.x + wd.ox + 1f, p.y + wd.oy + 1f, shadow, true); put(p.x + wd.ox, p.y + wd.oy, weedColor) }
        petals.forEach { q ->
            plot(q.x + 1.5f, q.y + 1.5f, shadow, true); plot(q.x + 2.5f, q.y + 1.5f, shadow, true)
            put(q.x, q.y, pink); put(q.x + 1f, q.y, tip)
        }
        // Ripples last, only where nothing else is.
        for (r in ripples) {
            val life = 1f - r.age / RIPPLE_LIFE
            for (rad in floatArrayOf(4f + r.age * 30f, r.age * 30f - 4f)) {
                if (rad < 1f) continue
                val n = ceil(rad * 7f).toInt()
                for (i in 0 until n) {
                    val a = i.toFloat() / n * 2f * PI.toFloat()
                    val idx = index(r.x + cos(a) * rad, r.y + sin(a) * rad * 0.85f)
                    if (idx < 0 || b[idx] != 0) continue
                    if (mono) { if (((i * 7919) % 100) / 100f < life) b[idx] = ink }
                    else b[idx] = ((170f * life).roundToInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
                }
            }
        }
    }

    /**
     * One koi's body as discs (via [disc]: centre and radius), returning its fins and tail as line segments. The body
     * sways a little from head to tail, more as it speeds up.
     */
    private inline fun drawFish(f: Fish, disc: (Float, Float, Float) -> Unit): List<FloatArray> {
        val n = RADII.size
        val x = FloatArray(n); val y = FloatArray(n); val nx = FloatArray(n); val ny = FloatArray(n); val hx = FloatArray(n); val hy = FloatArray(n)
        val amp = 0.55f + f.v / 26f
        for (i in 0 until n) {
            val p = maxOf(0, i - 1); val q = min(n - 1, i + 1)
            val dx = f.sx[p] - f.sx[q]; val dy = f.sy[p] - f.sy[q]; val d = hypot(dx, dy).takeIf { it > 0f } ?: 1f
            val off = sin(f.ph - i * 0.9f) * 0.16f * i * amp
            x[i] = f.sx[i] - dy / d * off; y[i] = f.sy[i] + dx / d * off
            nx[i] = -dy / d; ny[i] = dx / d; hx[i] = dx / d; hy[i] = dy / d
            disc(x[i], y[i], RADII[i])
        }
        val parts = ArrayList<FloatArray>(6)
        val h = 2; val flap = sin(f.ph * 1.3f) * 0.7f
        for (s in intArrayOf(-1, 1)) {
            val bx = x[h] + nx[h] * s * (RADII[h] - 0.3f); val by = y[h] + ny[h] * s * (RADII[h] - 0.3f)
            parts += floatArrayOf(bx, by, bx + nx[h] * s * 1.8f - hx[h] * (1.6f + flap), by + ny[h] * s * 1.8f - hy[h] * (1.6f + flap))
        }
        val t = n - 1; val sw = sin(f.ph) * 0.9f
        for (s in intArrayOf(-1, 1)) for (k in floatArrayOf(0f, 0.6f)) {
            parts += floatArrayOf(x[t], y[t], x[t] - hx[t] * 3.2f + nx[t] * (s * (1.6f + k) + sw), y[t] - hy[t] * 3.2f + ny[t] * (s * (1.6f + k) + sw))
        }
        return parts
    }

    companion object {
        private val RADII = floatArrayOf(1.7f, 2.3f, 2.5f, 2.4f, 2.1f, 1.7f, 1.3f, 1f, 0.7f)
        private const val SPACING = 1.5f
        private const val RIPPLE_LIFE = 1.4f
        private const val SHADOW = 0x5C000000
        private const val PAD = 0xFF4F8F45.toInt()
        private const val PAD_RIM = 0xFF3B7134.toInt()
        private const val PAD_VEIN = 0xFF74B263.toInt()
        private const val PETAL = 0xFFF4A6BD.toInt()
        private const val PETAL_TIP = 0xFFFBD6E2.toInt()
        private const val GOLD = 0xFFF6D04D.toInt()
        private const val WEED = 0xFF86C45E.toInt()
        private val LOTUS = listOf(0 to -2, -2 to 0, 2 to 0, 0 to 2, -1 to -1, 1 to -1, -1 to 1, 1 to 1, -1 to 0, 1 to 0, 0 to -1, 0 to 1)
        private val LOTUS_TIPS = listOf(0 to -3, -3 to 0, 3 to 0)

        private fun wrap(a: Float): Float {
            var v = a
            while (v > PI) v -= (2 * PI).toFloat()
            while (v < -PI) v += (2 * PI).toFloat()
            return v
        }
    }
}
