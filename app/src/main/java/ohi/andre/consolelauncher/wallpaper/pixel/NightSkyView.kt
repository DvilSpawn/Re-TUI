package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import ohi.andre.consolelauncher.managers.settings.MonoMode
import ohi.andre.consolelauncher.managers.status.WeatherManager
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import org.json.JSONObject
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Night sky: tonight's real stars over the weather location, printed like a terminal into the pixel grid: one star
 * per character cell (5 by 10 pixels), as a dot, a small cross or a large one. The point straight overhead is the
 * middle of the screen and north is up. Left alone it is a plain starfield that turns with the Earth. A finger passing
 * over a constellation draws its figure and name; over a planet, its colour and name. They fade back a few seconds
 * later. The moon is always drawn, in its real phase.
 */
class NightSkyView(context: Context) : PixelWallpaperView(context, (COLS * P).toFloat()), InkChoice {
    companion object {
        const val SCENE = "night sky"
        const val SLATE = "slate"
        const val BLACK = "black"
        val LOOKS = listOf(SLATE, BLACK)
        private const val COLS = 46
        /** Pixels per character column; a character cell is P wide and 2P tall. */
        private const val P = 5
        private const val HOLD_MS = 3000L
        private const val REACH = 3.5f
        private const val D2R = PI / 180
        private const val SOFT = 0xFF8CA2E2.toInt()
        private const val MOON = 0xFFECD696.toInt()

        private class Sky(val stars: FloatArray, val names: Array<String>, val lines: Array<Array<FloatArray>>)
        @Volatile private var sky: Sky? = null
        private fun sky(context: Context): Sky = sky ?: synchronized(this) {
            sky ?: run {
                val json = JSONObject(context.assets.open("night-sky/sky.json").bufferedReader().use { it.readText() })
                val s = json.getJSONArray("stars")
                val stars = FloatArray(s.length() * 3)
                for (i in 0 until s.length()) { val r = s.getJSONArray(i); for (k in 0..2) stars[i * 3 + k] = r.getDouble(k).toFloat() }
                val c = json.getJSONArray("cons")
                val names = Array(c.length()) { c.getJSONObject(it).getString("n") }
                val lines = Array(c.length()) { i ->
                    val l = c.getJSONObject(i).getJSONArray("l")
                    Array(l.length()) { j -> val seg = l.getJSONArray(j); FloatArray(seg.length()) { seg.getDouble(it).toFloat() } }
                }
                Sky(stars, names, lines).also { sky = it }
            }
        }

        /** Orbital elements (J2000 and rate per century): a, e, I, L, long. perihelion, long. node. */
        private val ELEMENTS = mapOf(
            "earth" to doubleArrayOf(1.00000261, 0.01671123, -0.00001531, 100.46457166, 102.93768193, 0.0, 0.00000562, -0.00004392, -0.01294668, 35999.37244981, 0.32327364, 0.0),
            "mercury" to doubleArrayOf(0.38709927, 0.20563593, 7.00497902, 252.25032350, 77.45779628, 48.33076593, 0.00000037, 0.00001906, -0.00594749, 149472.67411175, 0.16047689, -0.12534081),
            "venus" to doubleArrayOf(0.72333566, 0.00677672, 3.39467605, 181.97909950, 131.60246718, 76.67984255, 0.00000390, -0.00004107, -0.00078890, 58517.81538729, 0.00268329, -0.27769418),
            "mars" to doubleArrayOf(1.52371034, 0.09339410, 1.84969142, -4.55343205, -23.94362959, 49.55953891, 0.00001847, 0.00007882, -0.00813131, 19140.30268499, 0.44441088, -0.29257343),
            "jupiter" to doubleArrayOf(5.20288700, 0.04838624, 1.30439695, 34.39644051, 14.72847983, 100.47390909, -0.00011607, -0.00013253, -0.00183714, 3034.74612775, 0.21252668, 0.20469106),
            "saturn" to doubleArrayOf(9.53667594, 0.05386179, 2.48599187, 49.95424423, 92.59887831, 113.66242448, -0.00125060, -0.00050991, 0.00193609, 1222.49362201, -0.41897216, -0.28867794)
        )
    }

    private class Planet(val id: String, val name: String, val symbol: String, val color: Int, val bright: Boolean) {
        var x = 0f; var y = 0f; var visible = false; var reveal = 0f; var seenAt = 0L
    }
    private val planets = listOf(
        Planet("mercury", "Mercury", "☿", 0xFFBEBAB2.toInt(), false),
        Planet("venus", "Venus", "♀", 0xFFFFC48C.toInt(), true),
        Planet("mars", "Mars", "♂", 0xFFFF7A66.toInt(), false),
        Planet("jupiter", "Jupiter", "♃", 0xFFD6B4FF.toInt(), true),
        Planet("saturn", "Saturn", "♄", 0xFFFFC478.toInt(), false)
    )

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: SLATE
        set(value) { field = value; invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE)
        set(value) { field = value; ink = PixelInks.ink(value); invalidate() }
    private var ink = PixelInks.ink(color)
    override val inkColor: Int get() = ink

    private val data = sky(context)
    private val reveal = FloatArray(data.names.size)
    private val seenAt = LongArray(data.names.size)
    /** Each constellation's projected stars, in columns and square units, for the finger to find. */
    private val points = Array(data.names.size) { FloatArray(0) }
    private var fingerX = Float.NaN; private var fingerY = Float.NaN; private var fingerDown = false

    /** Words to print over the frame: worked out in [render], which blanks their cells, and drawn in [drawOverlay]. */
    private class Label(val text: String, val col: Int, val row: Int, val color: Int, val alpha: Float)
    private val labels = ArrayList<Label>()
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = runCatching { Typeface.createFromAsset(context.assets, MonoMode.FONT_ASSET) }.getOrDefault(Typeface.MONOSPACE)
    }

    private fun paper() = if (look == BLACK) 0xFF000000.toInt() else 0xFF0E1116.toInt()

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: SLATE
        color = RetuiWallpaperSettings.inkColor(context, SCENE)
    }
    override fun signatureColors(): IntArray = intArrayOf(paper(), PixelDither.mix(paper(), ink, 0.5f), ink)
    override val animated: Boolean get() = fingerDown || reveal.any { it > 0f } || planets.any { it.reveal > 0f }
    // Idle, the sky turns about a quarter of a degree a minute: once a minute keeps it true.
    override fun frameDelayMs(): Long = if (animated) 33L else 60_000L
    override fun onGrid(width: Int, height: Int) {}

    override fun step(seconds: Float) {
        val now = System.currentTimeMillis()
        for (i in reveal.indices) reveal[i] = fade(reveal[i], now - seenAt[i] < HOLD_MS, seconds)
        for (p in planets) p.reveal = fade(p.reveal, now - p.seenAt < HOLD_MS, seconds)
    }
    private fun fade(v: Float, held: Boolean, seconds: Float) = if (held) min(1f, v + seconds * 1.6f) else max(0f, v - seconds * 0.7f)

    // ---- where and when ----

    /** The weather location if the launcher has one, else a guess from the time zone (right hemisphere, rough longitude). */
    private fun place(): Pair<Double, Double> {
        WeatherManager.cachedLocation(context)?.let { return it }
        val tz = TimeZone.getDefault()
        val lon = (tz.getOffset(System.currentTimeMillis()) / 3_600_000.0 * 15).coerceIn(-180.0, 180.0)
        val south = Regex("^(Australia|Antarctica)/|Pacific/(Auckland|Fiji|Chatham)|America/(Sao_Paulo|Argentina|Santiago|Montevideo|Asuncion|Lima|La_Paz)|Africa/(Johannesburg|Maputo|Harare|Windhoek)|Indian/(Mauritius|Reunion)")
        return (if (south.containsMatchIn(tz.id)) -34.0 else 40.0) to lon
    }

    private var lst = 0.0; private var sinLat = 0.0; private var cosLat = 1.0; private var scale = 1f
    private var bw = 0; private var bh = 0
    private val out = FloatArray(3)

    /** Right ascension and declination (degrees) to x (columns), y (square units) and altitude (radians) in [out]. */
    private fun project(ra: Double, dec: Double) {
        val h = (lst - ra) * D2R; val d = dec * D2R
        val alt = asin((sinLat * sin(d) + cosLat * cos(d) * cos(h)).coerceIn(-1.0, 1.0))
        val az = atan2(-sin(h) * cos(d), sin(d) * cosLat - cos(d) * sinLat * cos(h))
        val r = 2 * tan((PI / 2 - alt) / 2) * scale
        out[0] = (bw / 2f - r * sin(az)).toFloat(); out[1] = (bh / 2f - r * cos(az)).toFloat(); out[2] = alt.toFloat()
    }

    private fun helio(id: String, t: Double): DoubleArray {
        val e0 = ELEMENTS.getValue(id)
        fun v(k: Int) = e0[k] + e0[k + 6] * t
        val a = v(0); val e = v(1); val inc = v(2) * D2R; val l = v(3); val w = v(4); val node = v(5)
        val m = ((l - w) % 360) * D2R; val om = (w - node) * D2R; val o = node * D2R
        var ecc = m + e * sin(m)
        repeat(6) { ecc -= (ecc - e * sin(ecc) - m) / (1 - e * cos(ecc)) }
        val xp = a * (cos(ecc) - e); val yp = a * sqrt(1 - e * e) * sin(ecc)
        return doubleArrayOf(
            (cos(om) * cos(o) - sin(om) * sin(o) * cos(inc)) * xp + (-sin(om) * cos(o) - cos(om) * sin(o) * cos(inc)) * yp,
            (cos(om) * sin(o) + sin(om) * cos(o) * cos(inc)) * xp + (-sin(om) * sin(o) + cos(om) * cos(o) * cos(inc)) * yp,
            sin(om) * sin(inc) * xp + cos(om) * sin(inc) * yp
        )
    }
    /** Ecliptic x, y, z to right ascension and declination, degrees. */
    private fun equatorial(x: Double, y: Double, z: Double): DoubleArray {
        val eps = 23.43928 * D2R
        val ye = y * cos(eps) - z * sin(eps); val ze = y * sin(eps) + z * cos(eps)
        return doubleArrayOf((atan2(ye, x) / D2R + 360) % 360, atan2(ze, hypot(x, ye)) / D2R)
    }

    // ---- drawing, into the pixel grid ----

    private var ox = 0; private var oy = 0; private var rows = 0

    private fun plot(x: Int, y: Int, c: Int) { if (x in 0 until gw && y in 0 until gh) px[y * gw + x] = c }
    /** A star-like mark centred in character cell [col], [row]: 0 a dot, 1 a small cross, 2 a large one. */
    private fun mark(col: Int, row: Int, size: Int, c: Int) {
        val x = ox + col * P + P / 2; val y = oy + row * 2 * P + P
        plot(x, y, c)
        if (size >= 1) { plot(x - 1, y, c); plot(x + 1, y, c); plot(x, y - 1, c); plot(x, y + 1, c) }
        if (size >= 2) {
            plot(x - 1, y - 1, c); plot(x + 1, y - 1, c); plot(x - 1, y + 1, c); plot(x + 1, y + 1, c)
            plot(x - 2, y, c); plot(x + 2, y, c); plot(x, y - 2, c); plot(x, y + 2, c)
        }
    }

    override fun render() {
        val paper = paper()
        px.fill(paper)
        labels.clear()
        bw = gw / P; bh = gh / P
        if (bw < 4 || bh < 4) return
        rows = bh / 2
        ox = (gw - bw * P) / 2; oy = (gh - rows * 2 * P) / 2
        words.textSize = 2 * P * cell * 0.86f

        val now = System.currentTimeMillis()
        val jd = now / 86_400_000.0 + 2_440_587.5
        val (lat, lon) = place()
        lst = ((280.46061837 + 360.98564736629 * (jd - 2_451_545) + lon) % 360 + 360) % 360
        sinLat = sin(lat * D2R); cosLat = cos(lat * D2R); scale = bh / 4f * 0.98f

        fun colOf(x: Float) = floor(x).toInt()
        fun rowOf(y: Float) = floor(y / 2f).toInt()
        fun onGrid(col: Int, row: Int) = col in 0 until bw && row in 0 until rows
        val taken = HashMap<Int, Int>()   // cell -> 1 star, 2 something a word must not cover

        // Stars: the brightest wins its cell.
        val best = HashMap<Int, Float>()
        val stars = data.stars
        for (i in 0 until stars.size / 3) {
            project(stars[i * 3].toDouble(), stars[i * 3 + 1].toDouble())
            if (out[2] <= 0f) continue
            val col = colOf(out[0]); val row = rowOf(out[1])
            if (!onGrid(col, row)) continue
            val key = row * bw + col; val m = stars[i * 3 + 2]
            if (m < (best[key] ?: 99f)) best[key] = m
        }

        // Constellations: projected every frame so the finger can find them; revealed ones print their lines as dim
        // dots through the cells they cross.
        for (k in data.names.indices) {
            val pts = ArrayList<Float>()
            val revealing = reveal[k] > 0f
            val total = data.lines[k].sumOf { it.size / 2 - 1 }
            val grow = (reveal[k] * 1.25f).coerceIn(0f, 1f) * total
            val dim = PixelDither.mix(paper, ink, 0.6f * min(1f, reveal[k] * 2))
            var segment = 0
            val seen = HashSet<Int>()
            for (line in data.lines[k]) {
                var px0 = 0f; var py0 = 0f; var pa = -1f
                for (j in 0 until line.size / 2) {
                    project(line[j * 2].toDouble(), line[j * 2 + 1].toDouble())
                    val x = out[0]; val y = out[1]; val a = out[2]
                    if (a > 0f && x >= 0 && y >= 0 && x < bw && y < bh) { pts += x; pts += y }
                    if (j > 0 && revealing) {
                        val f = (grow - segment).coerceIn(0f, 1f)
                        if (f > 0f && pa > 0f && a > 0f) {
                            val n = ceil(hypot(x - px0, (y - py0) / 2f) * 2).toInt().coerceAtLeast(1)
                            var q = 0
                            while (q <= n * f) {
                                val col = colOf(px0 + (x - px0) * q / n); val row = rowOf(py0 + (y - py0) * q / n)
                                val key = row * bw + col
                                if (onGrid(col, row) && key !in best && seen.add(key)) mark(col, row, 0, dim)
                                q++
                            }
                        }
                        segment++
                    }
                    px0 = x; py0 = y; pa = a
                }
            }
            points[k] = pts.toFloatArray()
        }

        val faint = PixelDither.mix(paper, ink, 0.8f)
        for ((key, m) in best) {
            val size = if (m < 1.5f) 2 else if (m < 3.3f) 1 else 0
            mark(key % bw, key / bw, size, if (size == 0) faint else ink)
            taken[key] = 1
        }

        // Planets look like bright stars until revealed, then take their colour.
        val t = (jd - 2_451_545) / 36_525
        val earth = helio("earth", t)
        for (p in planets) {
            val h = helio(p.id, t)
            val eq = equatorial(h[0] - earth[0], h[1] - earth[1], h[2] - earth[2])
            project(eq[0], eq[1])
            p.x = out[0]; p.y = out[1]
            val col = colOf(p.x); val row = rowOf(p.y)
            p.visible = out[2] > 0f && onGrid(col, row)
            if (!p.visible) continue
            mark(col, row, if (p.bright) 2 else 1, PixelDither.mix(ink, p.color, p.reveal))
            taken[row * bw + col] = 2
        }

        // The moon: a small disc in its real phase, lit from the sun's side.
        val d = jd - 2_451_545
        val ml = 218.316 + 13.176396 * d; val mm = (134.963 + 13.064993 * d) * D2R; val mf = (93.272 + 13.229350 * d) * D2R
        val mLon = (ml + 6.289 * sin(mm)) * D2R; val mLat = 5.128 * sin(mf) * D2R
        val moon = equatorial(cos(mLat) * cos(mLon), cos(mLat) * sin(mLon), sin(mLat))
        val sunLon = atan2(-earth[1], -earth[0]) / D2R
        val elong = (((mLon / D2R - sunLon) % 360) + 360) % 360
        project(moon[0], moon[1])
        val mx = out[0]; val my = out[1]; val mcol = colOf(mx); val mrow = rowOf(my)
        if (out[2] > 0f && onGrid(mcol, mrow)) {
            val sun = equatorial(-earth[0], -earth[1], -earth[2])
            project(sun[0], sun[1])
            var ux = out[0] - mx; var uy = out[1] - my
            val ul = hypot(ux, uy).takeIf { it > 0f } ?: 1f; ux /= ul; uy /= ul
            val ce = cos(elong * D2R).toFloat(); val rad = 3.2f
            val cx = ox + mcol * P + P / 2; val cy = oy + mrow * 2 * P + P
            val dark = PixelDither.mix(paper, ink, 0.22f)
            for (dy in -3..3) for (dx in -3..3) {
                val nx = dx / rad; val ny = dy / rad; val rr = nx * nx + ny * ny
                if (rr > 1f) continue
                val along = nx * ux + ny * uy; val across = -nx * uy + ny * ux
                val lit = along > ce * sqrt(max(0f, 1 - across * across))
                plot(cx + dx, cy + dy, if (lit) MOON else dark)
            }
            taken[mrow * bw + mcol] = 2
        }

        // Names, only while revealed: beside a planet (symbol on the row below), under a constellation's middle.
        val cellPx = P * cell.toFloat()
        fun cellsOf(s: String) = ceil(words.measureText(s) / cellPx).toInt()
        fun fits(c0: Int, r0: Int, n: Int): Boolean {
            if (c0 < 0 || c0 + n > bw || r0 < 0 || r0 >= rows) return false
            for (k in 0 until n) if ((taken[r0 * bw + c0 + k] ?: 0) > 1) return false
            return true
        }
        fun print(s: String, c0: Int, r0: Int, color: Int, alpha: Float) {
            val n = cellsOf(s)
            for (k in 0 until n) taken[r0 * bw + c0 + k] = 2
            // Like a terminal, a word overwrites whatever was printed in its cells.
            for (y in oy + r0 * 2 * P until oy + (r0 + 1) * 2 * P) for (x in ox + c0 * P until ox + (c0 + n) * P) plot(x, y, paper)
            labels += Label(s, c0, r0, color, alpha)
        }
        for (p in planets) {
            if (!p.visible || p.reveal <= 0f) continue
            val col = colOf(p.x); val row = rowOf(p.y); val n = cellsOf(p.name)
            val alpha = (p.reveal * 1.4f).coerceIn(0f, 1f)
            for ((c0, r0) in listOf(col + 1 to row, col - n to row, col + 1 to row - 1, col + 1 to row + 1)) {
                if (!fits(c0, r0, n)) continue
                print(p.name, c0, r0, p.color, alpha)
                if (fits(col, row + 1, 1)) print(p.symbol, col, row + 1, p.color, alpha)
                break
            }
        }
        for (k in data.names.indices) {
            val pts = points[k]
            if (reveal[k] <= 0f || pts.isEmpty()) continue
            var ax = 0f; var ay = 0f
            for (i in pts.indices step 2) { ax += pts[i]; ay += pts[i + 1] }
            val name = data.names[k]; val n = cellsOf(name)
            val col = colOf(ax / (pts.size / 2)); val row = rowOf(ay / (pts.size / 2))
            val c0 = (col - n / 2).coerceIn(0, max(0, bw - n))
            for (r0 in intArrayOf(row + 1, row, row - 1, row + 2, row - 2)) {
                if (!fits(c0, r0, n)) continue
                print(name, c0, r0, SOFT, (reveal[k] * 1.6f - 0.4f).coerceIn(0f, 0.9f))
                break
            }
        }
    }

    override fun drawOverlay(canvas: Canvas) {
        if (labels.isEmpty()) return
        val fm = words.fontMetrics
        for (l in labels) {
            words.color = l.color; words.alpha = (l.alpha * 255).toInt().coerceIn(0, 255)
            val x = screenX((ox + l.col * P).toFloat())
            val y = screenY((oy + l.row * 2 * P + P).toFloat()) - (fm.ascent + fm.descent) / 2f
            canvas.drawText(l.text, x, y, words)
        }
    }

    // ---- touch: whatever the finger passes over shows itself ----

    override fun handleTouch(event: MotionEvent) {
        val x = ((event.x - screenX(0f)) / cell - ox) / P; val y = ((event.y - screenY(0f)) / cell - oy) / P
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fingerDown = true; touch(x, y, x, y) }
            MotionEvent.ACTION_MOVE -> { if (!fingerX.isNaN()) touch(fingerX, fingerY, x, y) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerDown = false; fingerX = Float.NaN; wake(); invalidate(); return }
        }
        fingerX = x; fingerY = y
        wake(); invalidate()
    }

    private fun touch(ax: Float, ay: Float, bx: Float, by: Float) {
        val now = System.currentTimeMillis()
        val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
        fun near(x: Float, y: Float): Boolean {
            val u = if (l2 > 0f) (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0f, 1f) else 0f
            // Rows are twice as tall as columns: measure in character cells both ways.
            return hypot(ax + dx * u - x, (ay + dy * u - y) / 2f) < REACH
        }
        for (k in points.indices) {
            val pts = points[k]
            for (i in pts.indices step 2) if (near(pts[i], pts[i + 1])) { seenAt[k] = now; break }
        }
        for (p in planets) if (p.visible && near(p.x, p.y)) p.seenAt = now
    }
}
