package ohi.andre.consolelauncher.managers.lua

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import ohi.andre.consolelauncher.wallpaper.pixel.DotDigits
import ohi.andre.consolelauncher.wallpaper.pixel.PixelDither
import ohi.andre.consolelauncher.wallpaper.pixel.PixelWallpaperView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A Lua layout's `canvas` node, drawn on the wallpaper pixel renderer. Lua sends a list of draw ops a few times a
 * minute; this view paints them every frame, cycling sprite frames itself, and only runs its frame loop while a
 * sprite moves. Coordinates are canvas cells, (0, 0) at the top left of a [spec] `w`×`h` grid that is scaled by a
 * whole number to fit the view and centred.
 *
 * Ops (positional, extras by name): clear(color) · pixel(x, y, color) · fill(x, y, w, h, color, dither=0..1) ·
 * rect(x, y, w, h, color) · line(x0, y0, x1, y1, color) · circle(cx, cy, r, color, fill=false) ·
 * text(x, y, text, color, size=1, align="left|center|right") · bar(x, y, w, h, value, color, bg) ·
 * sprite(x, y, frames, color, fps=4, palette={char=color}, flip=false) · pond(fish={c1, c2, c3}, mono=false): the koi
 * tile's pond, which moves on its own and answers taps itself. Colours are "#rrggbb", "#aarrggbb" or the
 * theme names fg, bg, accent, dim and clear.
 */
class LuaCanvasView(context: Context) : PixelWallpaperView(context, 32f) {
    /** The launcher colours the theme names stand for. */
    class Theme(val fg: Int, val bg: Int, val accent: Int)

    var theme = Theme(Color.WHITE, Color.BLACK, Color.WHITE)
    /** Taps (and drags, when the node asks for them) in canvas cells: kind is tap, drag or release. */
    var onTouch: ((x: Int, y: Int, kind: String) -> Unit)? = null

    private var cw = 32
    private var ch = 32
    private var dots = false
    private var drags = false
    private var background = Color.TRANSPARENT
    private var ops: List<Op> = emptyList()
    private var fps = 0f
    private var pond: KoiPond? = null
    private var pondSeen = false

    private fun interface Op { fun draw(now: Long) }

    fun setSpec(spec: JSONObject) {
        val w = spec.optInt("w", cw).coerceIn(4, 256)
        val h = spec.optInt("h", ch).coerceIn(4, 256)
        val resized = w != cw || h != ch
        cw = w; ch = h
        dots = spec.optBoolean("dots", false)
        drags = spec.optBoolean("drag", false)
        background = color(spec.opt("bg"), Color.TRANSPARENT)
        fps = 0f
        pondSeen = false
        val list = spec.optJSONArray("draw") ?: JSONArray()
        ops = (0 until list.length()).mapNotNull { i -> runCatching { parse(Args(list.opt(i))) }.getOrNull() }
        if (!pondSeen) pond = null
        if (resized) requestLayout()
        invalidate()
        wake()
    }

    /** Positional op arguments from a JSON array, or from a Lua table with both positions ("1", "2"…) and names. */
    private class Args(private val raw: Any?) {
        operator fun get(i: Int): Any? = when (raw) {
            is JSONArray -> raw.opt(i)
            is JSONObject -> raw.opt("${i + 1}") ?: if (i == 0) raw.opt("op") else null
            else -> null
        }
        fun named(name: String): Any? = (raw as? JSONObject)?.opt(name)
        fun int(i: Int, default: Int = 0) = (get(i) as? Number)?.toDouble()?.roundToInt() ?: default
        fun num(i: Int, default: Double = 0.0) = (get(i) as? Number)?.toDouble() ?: default
        fun str(i: Int) = get(i)?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
    }

    private fun parse(a: Args): Op? {
        return when (a.str(0).lowercase()) {
            "clear" -> { val c = color(a[1], Color.TRANSPARENT); Op { fillRect(0, 0, cw, ch, c, 1f) } }
            "pixel", "dot" -> { val x = a.int(1); val y = a.int(2); val c = color(a[3]); Op { plot(x, y, c) } }
            "fill" -> {
                val c = color(a[5]); val d = ((a.named("dither") as? Number)?.toFloat() ?: 1f).coerceIn(0f, 1f)
                val x = a.int(1); val y = a.int(2); val w = a.int(3); val h = a.int(4)
                Op { fillRect(x, y, w, h, c, d) }
            }
            "rect" -> {
                val x = a.int(1); val y = a.int(2); val w = a.int(3); val h = a.int(4); val c = color(a[5])
                Op { line(x, y, x + w - 1, y, c); line(x, y + h - 1, x + w - 1, y + h - 1, c); line(x, y, x, y + h - 1, c); line(x + w - 1, y, x + w - 1, y + h - 1, c) }
            }
            "line" -> { val c = color(a[5]); val x0 = a.int(1); val y0 = a.int(2); val x1 = a.int(3); val y1 = a.int(4); Op { line(x0, y0, x1, y1, c) } }
            "circle" -> {
                val cx = a.int(1); val cy = a.int(2); val r = a.int(3).coerceIn(0, 256); val c = color(a[4]); val solid = a.named("fill") == true
                Op { circle(cx, cy, r, c, solid) }
            }
            "text" -> {
                val x = a.int(1); val y = a.int(2); val text = a.str(3); val c = color(a[4])
                val size = ((a.named("size") as? Number)?.toInt() ?: 1).coerceIn(1, 8)
                val width = DotDigits.width(text) * size
                val left = when (a.named("align")?.toString()) { "center", "centre" -> x - width / 2; "right" -> x - width + 1; else -> x }
                Op { text(left, y, text, c, size) }
            }
            "bar" -> {
                val x = a.int(1); val y = a.int(2); val w = a.int(3); val h = a.int(4)
                val value = a.num(5).toFloat().coerceIn(0f, 1f); val c = color(a[6]); val back = color(a[7] ?: a.named("bg"), Color.TRANSPARENT)
                val filled = (w * value).roundToInt()
                Op { fillRect(x, y, w, h, back, 1f); fillRect(x, y, filled, h, c, 1f) }
            }
            "sprite" -> {
                val x = a.int(1); val y = a.int(2); val frames = frames(a[3]); if (frames.isEmpty()) return null
                val c = color(a[4])
                val rate = ((a.named("fps") as? Number)?.toFloat() ?: 4f).coerceIn(0f, 30f)
                if (frames.size > 1) fps = max(fps, rate)
                val inks = HashMap<Char, Int>()
                (a.named("palette") as? JSONObject)?.let { p -> p.keys().forEach { k -> if (k.isNotEmpty()) inks[k[0]] = color(p.opt(k)) } }
                val flip = a.named("flip") == true
                Op { now ->
                    val rows = if (frames.size == 1 || rate <= 0f) frames[0] else frames[((now * rate / 1000f).toLong() % frames.size).toInt()]
                    rows.forEachIndexed { ry, row ->
                        row.forEachIndexed { rx, mark ->
                            val ink = when (mark) { ' ', '.' -> return@forEachIndexed; '#', 'x', 'X', '1', '@' -> c; else -> inks[mark] ?: c }
                            plot(if (flip) x + row.length - 1 - rx else x + rx, y + ry, ink)
                        }
                    }
                }
            }
            "pond" -> {
                pondSeen = true
                val raw = a.named("fish")
                val list = when (raw) {
                    is JSONArray -> (0 until raw.length()).map { raw.opt(it) }
                    is JSONObject -> (1..raw.length()).map { raw.opt("$it") }
                    else -> emptyList()
                }
                val colors = list.map { color(it) }.toIntArray()
                val mono = a.named("mono") == true
                val p = pond?.takeIf { it.w == cw && it.h == ch } ?: KoiPond(cw, ch).also { pond = it }
                Op {
                    p.render(colors, mono, theme.fg)
                    val b = p.pixels
                    for (i in b.indices) if (b[i] != 0) plot(i % cw, i / cw, b[i])
                }
            }
            else -> null
        }
    }

    /** One frame is a string with a row per line, or a list of rows; several frames are a list of those. */
    private fun frames(raw: Any?): List<List<String>> {
        fun rows(s: String) = s.trim('\n').split('\n')
        return when (raw) {
            is String -> listOf(rows(raw))
            is JSONArray -> {
                val items = (0 until raw.length()).map { raw.opt(it) }
                when {
                    items.all { it is String && '\n' !in it } -> listOf(items.map { it as String })
                    else -> items.mapNotNull { item ->
                        when (item) {
                            is String -> rows(item)
                            is JSONArray -> (0 until item.length()).map { item.optString(it) }
                            else -> null
                        }
                    }
                }
            }
            else -> emptyList()
        }
    }

    private fun color(raw: Any?, default: Int = theme.fg): Int = when (raw) {
        null, JSONObject.NULL -> default
        is Number -> raw.toLong().toInt().let { if (it ushr 24 == 0) it or 0xFF000000.toInt() else it }
        else -> when (val s = raw.toString().trim().lowercase()) {
            "fg", "text" -> theme.fg
            "bg", "paper" -> theme.bg
            "accent" -> theme.accent
            "dim" -> PixelDither.mix(theme.bg, theme.fg, 0.4f)
            "clear", "none", "" -> Color.TRANSPARENT
            else -> runCatching { Color.parseColor(s) }.getOrDefault(default)
        }
    }

    // Drawing into the canvas cells; anything outside the w×h canvas is dropped.
    private var ox = 0
    private var oy = 0
    private fun plot(x: Int, y: Int, c: Int) {
        if (x < 0 || y < 0 || x >= cw || y >= ch) return
        val gx = x + ox; val gy = y + oy
        if (gx < 0 || gy < 0 || gx >= gw || gy >= gh) return
        px[gy * gw + gx] = c
    }

    private fun fillRect(x: Int, y: Int, w: Int, h: Int, c: Int, dither: Float) {
        for (yy in max(0, y) until min(ch, y + h)) for (xx in max(0, x) until min(cw, x + w)) {
            if (dither >= 1f || dither > PixelDither.threshold(xx, yy)) plot(xx, yy, c)
        }
    }

    private fun line(x0: Int, y0: Int, x1: Int, y1: Int, c: Int) {
        var x = x0; var y = y0
        val dx = abs(x1 - x0); val dy = -abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1; val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        var guard = 0
        while (guard++ < 1024) {
            plot(x, y, c)
            if (x == x1 && y == y1) return
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; x += sx }
            if (e2 <= dx) { err += dx; y += sy }
        }
    }

    private fun circle(cx: Int, cy: Int, r: Int, c: Int, solid: Boolean) {
        val outer = (r + 0.5f) * (r + 0.5f); val inner = (r - 0.5f) * (r - 0.5f)
        for (y in -r..r) for (x in -r..r) {
            val d = (x * x + y * y).toFloat()
            if (d <= outer && (solid || d >= inner)) plot(cx + x, cy + y, c)
        }
    }

    private fun text(x: Int, y: Int, text: String, c: Int, size: Int) {
        text.forEachIndexed { index, ch ->
            val rows = DotDigits.rows(ch)
            for (row in 0 until DotDigits.HEIGHT) for (col in 0 until DotDigits.WIDTH) {
                if (rows[row] shr (DotDigits.WIDTH - 1 - col) and 1 == 0) continue
                val left = x + (index * DotDigits.ADVANCE + col) * size; val top = y + row * size
                for (sy in 0 until size) for (sx in 0 until size) plot(left + sx, top + sy, c)
            }
        }
    }

    // The renderer's side: a whole-number scale that fits the canvas, and a frame loop only while sprites move.
    override fun cellSize(width: Int, height: Int): Int = max(1, min(width / cw, height / ch))
    override val backdrop: Int get() = Color.TRANSPARENT
    override fun dotPaper(): Int? = if (dots) Color.TRANSPARENT else null
    override val animated: Boolean get() = fps > 0f || pond != null
    override fun frameDelayMs(): Long = when {
        pond != null -> POND_FRAME_MS
        fps > 0f -> (1000f / fps).toLong().coerceAtLeast(33L)
        else -> 60_000L
    }
    override fun onGrid(width: Int, height: Int) {}
    override fun step(seconds: Float) { pond?.step(seconds) }
    override fun signatureColors(): IntArray = intArrayOf(theme.fg, theme.accent, theme.bg)

    override fun render() {
        ox = (gw - cw) / 2; oy = (gh - ch) / 2
        px.fill(Color.TRANSPARENT)
        fillRect(0, 0, cw, ch, background, 1f)
        val now = SystemClock.uptimeMillis()
        ops.forEach { runCatching { it.draw(now) } }
    }

    /** Keeps the canvas's shape: as tall as its width allows, never taller than the space it is given. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val wanted = (w.toLong() * ch / cw).toInt()
        val h = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> min(wanted, MeasureSpec.getSize(heightMeasureSpec))
            else -> wanted
        }
        setMeasuredDimension(w, h)
    }

    // Touch: a tap, or with drag = true a drag (a few updates a second) and its release.
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var lastDragMs = 0L

    private fun cellAt(event: MotionEvent): Pair<Int, Int>? {
        val c = cellSize(width, height).takeIf { width > 0 && cw > 0 } ?: return null
        val left = (width - cw * c) / 2f; val top = (height - ch * c) / 2f
        return ((event.x - left) / c).toInt().coerceIn(0, cw - 1) to ((event.y - top) / c).toInt().coerceIn(0, ch - 1)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pond = pond
        if (pond != null && event.actionMasked == MotionEvent.ACTION_DOWN) {
            val c = cellSize(width, height).toFloat()
            pond.tap((event.x - (width - cw * c) / 2f) / c, (event.y - (height - ch * c) / 2f) / c)
            wake()
        }
        val listener = onTouch ?: return pond != null
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; dragging = false; return true }
            MotionEvent.ACTION_MOVE -> {
                if (!drags) return true
                if (!dragging && kotlin.math.hypot(event.x - downX, event.y - downY) > ViewConfiguration.get(context).scaledTouchSlop) {
                    dragging = true; parent?.requestDisallowInterceptTouchEvent(true)
                }
                val now = SystemClock.uptimeMillis()
                if (dragging && now - lastDragMs >= 80L) { lastDragMs = now; cellAt(event)?.let { (x, y) -> listener(x, y, "drag") } }
            }
            MotionEvent.ACTION_UP -> cellAt(event)?.let { (x, y) -> listener(x, y, if (dragging) "release" else "tap") }
            MotionEvent.ACTION_CANCEL -> if (dragging) cellAt(event)?.let { (x, y) -> listener(x, y, "release") }
        }
        return true
    }

    private companion object {
        /** The pond moves at about 12 frames a second; nothing at all while the tile is off screen. */
        const val POND_FRAME_MS = 83L
    }
}
