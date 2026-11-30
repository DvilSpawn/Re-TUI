package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Circuit: a circuit board made from a seed. Rows of chip pins and loose vias, joined by faint traces that run straight
 * or turn at 45° and never cross. Touch it and current flows: short dashes of light race along the traces near the
 * finger, every pad they reach lights up and passes the signal on, and chips hand it to their other pins. Left alone
 * (the "still" look) the board is dark and nothing is drawn; "trickle" and "busy" fire pads on their own.
 */
class CircuitView(context: Context) : PixelWallpaperView(context, 120f), InkChoice {
    companion object {
        const val SCENE = "circuit"
        const val STILL = "still"
        const val TRICKLE = "trickle"
        const val BUSY = "busy"
        val LOOKS = listOf(STILL, TRICKLE, BUSY)
        private val DIRS = arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1), intArrayOf(-1, 1),
            intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1))
        private const val WHITE = 0xFFDEDEDE.toInt()
        private const val TRACE = 0xFF1B1C1E.toInt()
        private const val MAX_SIGNALS = 260
        private const val COOL_MS = 350L
        private const val REACH = 3.2f
        /** Pixels per board cell: a pad is a 3x3 ring, traces run through cell centres. */
        private const val P = 3
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: STILL
        set(value) { field = value; nextAmbient = 0L; wake(); invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE)
        set(value) { field = value; ink = PixelInks.ink(value); invalidate() }
    private var ink = PixelInks.ink(color)
    override val inkColor: Int get() = ink
    var seed = RetuiWallpaperSettings.circuitSeed(context)
        private set

    private class Pad(val x: Int, val y: Int, val pin: Boolean, var white: Boolean) {
        var lit = 0f; var coolUntil = 0L; var chip: List<Pad>? = null
        val traces = ArrayList<Trace>(2)
    }
    private class Trace(val xs: IntArray, val ys: IntArray, val a: Pad, val b: Pad)
    private class Signal(val trace: Trace, val forward: Boolean, val speed: Float, val length: Float, val white: Boolean) { var pos = 0f }

    private val pads = ArrayList<Pad>()
    private val traces = ArrayList<Trace>()
    private val signals = ArrayList<Signal>()
    private var nextAmbient = 0L
    private var fingerDown = false


    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: STILL
        color = RetuiWallpaperSettings.inkColor(context, SCENE)
        val saved = RetuiWallpaperSettings.circuitSeed(context)
        if (saved != seed) { seed = saved; if (bw > 0) build() }
    }

    /** A different board. */
    fun regenerate() { seed++; build(); invalidate() }

    override fun signatureColors(): IntArray = intArrayOf(0xFF000000.toInt(), WHITE, ink)
    override val animated: Boolean get() = look != STILL || fingerDown || signals.isNotEmpty() || pads.any { it.lit > 0.01f }
    override fun frameDelayMs(): Long = if (animated) 50L else 60_000L
    override fun onGrid(width: Int, height: Int) = build()
    private var bw = 0; private var bh = 0

    // ---- the board ----

    private fun build() {
        pads.clear(); traces.clear(); signals.clear()
        bw = gw / P; bh = gh / P
        val w = bw; val h = bh
        if (w < 4 || h < 4) return
        val random = Random(seed * 9973 + 17)
        val used = BooleanArray(w * h)
        val padAt = HashMap<Int, Pad>()
        fun free(x: Int, y: Int) = x >= 1 && y >= 1 && x < w - 1 && y < h - 1 && !used[y * w + x]
        fun addPad(x: Int, y: Int, pin: Boolean): Pad {
            val pad = Pad(x, y, pin, random.nextFloat() < 0.45f)
            pads += pad; padAt[y * w + x] = pad; used[y * w + x] = true
            return pad
        }
        fun crowdedSide(x: Int, y: Int) = !free(x, y) && !padAt.containsKey(y * w + x)

        // Grow a trace from a pad: mostly straight, sometimes turning 45°, never crossing, ending in a via.
        fun grow(start: Pad, dir: Int) {
            val xs = ArrayList<Int>(); val ys = ArrayList<Int>()
            xs += start.x; ys += start.y
            var x = start.x; var y = start.y; var d = dir
            val length = 4 + random.nextInt(22)
            for (k in 0 until length) {
                if (k > 1 && random.nextFloat() < 0.18f) d = (d + if (random.nextBoolean()) 1 else 7) % 8
                var moved = false
                for (dd in intArrayOf(d, (d + 1) % 8, (d + 7) % 8)) {
                    val dx = DIRS[dd][0]; val dy = DIRS[dd][1]; val nx = x + dx; val ny = y + dy
                    if (!free(nx, ny)) continue
                    if (dx != 0 && dy != 0 && used[y * w + nx] && used[ny * w + x]) continue
                    // Keep a gap beside other wires so the lines read separately (usually).
                    val s1 = DIRS[(dd + 2) % 8]; val s2 = DIRS[(dd + 6) % 8]
                    if (k > 0 && crowdedSide(nx + s1[0], ny + s1[1]) && random.nextFloat() < 0.8f) continue
                    if (k > 0 && crowdedSide(nx + s2[0], ny + s2[1]) && random.nextFloat() < 0.8f) continue
                    x = nx; y = ny; d = dd; used[y * w + x] = true; xs += x; ys += y; moved = true
                    break
                }
                if (!moved) break
            }
            if (xs.size < 3) return
            used[y * w + x] = false
            val end = addPad(x, y, false)
            val trace = Trace(xs.toIntArray(), ys.toIntArray(), start, end)
            traces += trace; start.traces += trace; end.traces += trace
        }

        // Chips: rows of pins; the chip body is left unseen.
        repeat(w * h / 110) {
            val horizontal = random.nextFloat() < 0.6f; val n = 3 + random.nextInt(4)
            val x0 = 2 + random.nextInt(max(1, w - 4 - if (horizontal) n else 0))
            val y0 = 2 + random.nextInt(max(1, h - 4 - if (horizontal) 0 else n))
            for (k in -1..n) for (e in -1..1) {
                val x = if (horizontal) x0 + k else x0 + e; val y = if (horizontal) y0 + e else y0 + k
                if (!free(x, y)) return@repeat
            }
            val row = (0 until n).map { k -> addPad(if (horizontal) x0 + k else x0, if (horizontal) y0 else y0 + k, true) }
            val out = if (horizontal) (if (random.nextBoolean()) 2 else 6) else (if (random.nextBoolean()) 0 else 4)
            row.forEach { pad -> pad.chip = row; if (random.nextFloat() < 0.75f) grow(pad, out) }
        }
        // Loose traces between vias fill the rest.
        repeat(w * h / 6) {
            val x = 1 + random.nextInt(w - 2); val y = 1 + random.nextInt(h - 2)
            if (!free(x, y)) return@repeat
            for (dir in DIRS) if (!free(x + dir[0], y + dir[1])) return@repeat
            val via = addPad(x, y, false)
            grow(via, random.nextInt(8))
            if (via.traces.isEmpty()) { pads.remove(via); used[y * w + x] = false }
        }
    }

    // ---- current ----

    private fun send(trace: Trace, from: Pad, white: Boolean) {
        if (signals.size >= MAX_SIGNALS) return
        signals += Signal(trace, trace.a === from, 14f + Random.nextFloat() * 10f, 1.2f + Random.nextFloat() * 1.6f, white)
    }

    private fun fire(pad: Pad, touched: Boolean, now: Long, except: Trace?) {
        if (now < pad.coolUntil) return
        pad.coolUntil = now + COOL_MS; pad.lit = 1f
        for (t in pad.traces) if (t !== except && (touched || Random.nextFloat() < 0.7f)) send(t, pad, pad.white)
        // A chip passes the signal to some of its other pins.
        pad.chip?.forEach { q ->
            if (q === pad || now < q.coolUntil || Random.nextFloat() >= 0.35f) return@forEach
            q.lit = 1f; q.coolUntil = now + COOL_MS
            for (t in q.traces) send(t, q, q.white)
        }
    }

    override fun step(seconds: Float) {
        if (pads.isEmpty()) return
        val dt = min(seconds, 0.1f)
        val now = SystemClock.uptimeMillis()
        if (look != STILL && now > nextAmbient) {
            fire(pads[Random.nextInt(pads.size)], false, now, null)
            nextAmbient = now + if (look == BUSY) 25L + Random.nextLong(70L) else 400L + Random.nextLong(900L)
        }
        for (p in pads) p.lit = max(0f, p.lit - dt * 1.4f)
        val it = signals.iterator()
        val arrived = ArrayList<Signal>()
        while (it.hasNext()) {
            val s = it.next()
            s.pos += s.speed * dt
            if (s.pos - s.length >= s.trace.xs.size - 1) { it.remove(); arrived += s }
        }
        for (s in arrived) {
            val pad = if (s.forward) s.trace.b else s.trace.a
            pad.white = s.white
            fire(pad, false, now, s.trace)
        }
    }

    // ---- drawing, into the pixel grid ----

    private fun colorOf(white: Boolean) = if (white) WHITE else ink
    private fun plot(x: Int, y: Int, c: Int) { if (x in 0 until gw && y in 0 until gh) px[y * gw + x] = c }
    private val ox get() = (gw - bw * P) / 2 + P / 2
    private val oy get() = (gh - bh * P) / 2 + P / 2

    /** Board cell [x], [y] (fractional along a trace) to its centre pixel. */
    private fun pixel(x: Float, y: Float) = Math.round(ox + x * P) to Math.round(oy + y * P)

    override fun render() {
        px.fill(0xFF000000.toInt())
        if (pads.isEmpty()) return
        // Traces: one-pixel lines, stepping through every pixel between cell centres.
        for (t in traces) for (k in 1 until t.xs.size) {
            val x0 = ox + t.xs[k - 1] * P; val y0 = oy + t.ys[k - 1] * P
            val dx = (t.xs[k] - t.xs[k - 1]); val dy = (t.ys[k] - t.ys[k - 1])
            for (s in 0..P) plot(x0 + dx * s, y0 + dy * s, TRACE)
        }
        // Signals: a short run of bright pixels along the trace.
        for (s in signals) {
            val t = s.trace; val last = t.xs.size - 1
            var v = max(0.3f, s.pos - s.length); val end = min(last - 0.3f, s.pos)
            val c = colorOf(s.white)
            while (v <= end) {
                val k = min(last - 1, floor(v).toInt()); val f = v - k
                val i0 = if (s.forward) k else last - k; val i1 = if (s.forward) k + 1 else last - k - 1
                val (x, y) = pixel(t.xs[i0] + (t.xs[i1] - t.xs[i0]) * f, t.ys[i0] + (t.ys[i1] - t.ys[i0]) * f)
                plot(x, y, c)
                v += 1f / P
            }
        }
        // Pads: a 3x3 ring when quiet, solid while lit.
        for (p in pads) {
            val c = colorOf(p.white)
            val cx = ox + p.x * P; val cy = oy + p.y * P
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) plot(cx, cy, if (p.lit > 0.45f) c else 0xFF000000.toInt())
                else plot(cx + dx, cy + dy, c)
            }
        }
    }

    // ---- touch: current flows in where the finger is ----

    override fun handleTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                fingerDown = true
                val x = ((event.x - screenX(0f)) / cell - ox) / P; val y = ((event.y - screenY(0f)) / cell - oy) / P
                val now = SystemClock.uptimeMillis()
                for (p in pads) if (hypot(p.x - x, p.y - y) < REACH) fire(p, true, now, null)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fingerDown = false
        }
        wake(); invalidate()
    }
}
