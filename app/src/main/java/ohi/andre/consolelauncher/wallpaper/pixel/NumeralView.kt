package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import ohi.andre.consolelauncher.managers.settings.MonoMode
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Numeral: today's date as one big number drawn in LED dots, with the month, year and weekday written under it.
 * Every dot of the number is a particle with a home inside the digits. A finger pushes them aside and frays the edges
 * into dust; let go and they spring home. At midnight the old number bursts and the new one forms. Drawn only while
 * dots move, so a still date costs a check a minute.
 */
class NumeralView(context: Context) : PixelWallpaperView(context, 120f), InkChoice {
    companion object {
        const val SCENE = "numeral"
        const val SERIF = "serif"
        const val GROTESK = "grotesk"
        const val DOTS = "5x7 dots"
        val LOOKS = listOf(SERIF, GROTESK, DOTS)
        private const val SPRING = 55f
        private const val DAMPING = 11f
        /** A finger's reach, in cells. */
        private const val REACH = 26f
        private const val MOVING_MS = 33L
        private const val IDLE_MS = 60_000L
        private const val BURST = 38f

        /** 5×7 digits for the dot face, rows top to bottom, bit 16 the left column. */
        private val DIGITS = arrayOf(
            intArrayOf(14, 17, 19, 21, 25, 17, 14), intArrayOf(4, 12, 4, 4, 4, 4, 14), intArrayOf(14, 17, 1, 2, 4, 8, 31),
            intArrayOf(31, 2, 4, 2, 1, 17, 14), intArrayOf(2, 6, 10, 18, 31, 2, 2), intArrayOf(31, 16, 30, 1, 1, 17, 14),
            intArrayOf(6, 8, 16, 30, 17, 17, 14), intArrayOf(31, 1, 2, 4, 8, 8, 8), intArrayOf(14, 17, 17, 14, 17, 17, 14),
            intArrayOf(14, 17, 17, 15, 1, 2, 12)
        )
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: SERIF
        set(value) { if (field != value) { field = value; rebuild(BURST) } }

    private class Dot(var x: Float, var y: Float, var hx: Float, var hy: Float, var tone: Float) {
        var vx = 0f; var vy = 0f; var life = 1f; var dying = false
    }

    private var dots = ArrayList<Dot>()
    private var built = ""
    private var numberTop = 0f
    private var numberHeight = 0f
    private var restless = true
    private val pointers = HashMap<Int, FloatArray>()
    private var down: FloatArray? = null
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE)
        set(value) { field = value; ink = PixelInks.ink(value); palette = PixelLook.THEME.colors(ink); invalidate() }
    override val inkColor: Int get() = ink
    private var ink = PixelInks.ink(color)
    private var palette = PixelLook.THEME.colors(ink)

    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = runCatching { Typeface.createFromAsset(context.assets, MonoMode.FONT_ASSET) }.getOrDefault(Typeface.MONOSPACE)
        textAlign = Paint.Align.CENTER
    }

    override fun loadSettings() {
        color = RetuiWallpaperSettings.inkColor(context, SCENE)
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: SERIF
        invalidate()
    }

    override fun signatureColors(): IntArray = intArrayOf(palette[0], palette[2], ink)
    override fun dotPaper(): Int = palette[0]

    override val animated: Boolean get() = restless || pointers.isNotEmpty()
    override fun frameDelayMs(): Long = if (animated) MOVING_MS else IDLE_MS

    override fun onGrid(width: Int, height: Int) {
        dots.clear()
        built = ""
        rebuild(0f)
    }

    private fun today(): Calendar = Calendar.getInstance()
    private fun dayKey(c: Calendar) = "${c.get(Calendar.YEAR)}-${c.get(Calendar.DAY_OF_YEAR)}-$look"

    /** Points the dots at the number for today, bursting them first when [burst] is above zero. */
    private fun rebuild(burst: Float) {
        if (gw == 0 || gh == 0) return
        val now = today()
        val homes = homes(now.get(Calendar.DAY_OF_MONTH).toString())
        built = dayKey(now)
        if (dots.isEmpty()) {
            val random = Random(System.nanoTime())
            homes.forEach { (x, y, t) -> dots += Dot(random.nextFloat() * gw, random.nextFloat() * gh, x, y, t) }
        } else retarget(homes)
        if (burst > 0f) burst(burst)
        restless = true
        wake()
        invalidate()
    }

    /** Every lit cell of [number], drawn big and centred a little above the middle: x, y and its tone. */
    private fun homes(number: String): List<Triple<Float, Float, Float>> {
        val mask = Bitmap.createBitmap(gw, gh, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(mask)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        if (look == DOTS) {
            val width = number.length * 6 - 1
            val z = maxOf(1, min(gw * 0.8f / width, gh * 0.3f / 7f).toInt())
            numberHeight = 7f * z
            numberTop = (gh * 0.42f - numberHeight / 2f).toInt().toFloat()
            val left = (gw - width * z) / 2
            number.forEachIndexed { i, c ->
                val rows = DIGITS[c - '0']
                for (r in 0 until 7) for (col in 0 until 5) if (rows[r] and (16 shr col) != 0) {
                    canvas.drawRect((left + (i * 6 + col) * z).toFloat(), numberTop + r * z, (left + (i * 6 + col + 1) * z).toFloat(), numberTop + (r + 1) * z, paint)
                }
            }
        } else {
            paint.typeface = if (look == SERIF) Typeface.create(Typeface.SERIF, Typeface.NORMAL) else Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = gh * 0.42f
            val w = paint.measureText(number)
            if (w > gw * 0.84f) paint.textSize *= gw * 0.84f / w
            val bounds = android.graphics.Rect()
            paint.getTextBounds(number, 0, number.length, bounds)
            numberHeight = bounds.height().toFloat()
            numberTop = (gh * 0.42f - numberHeight / 2f).toInt().toFloat()
            canvas.drawText(number, gw / 2f, numberTop - bounds.top, paint)
        }
        val stride = mask.rowBytes
        val alpha = ByteArray(stride * gh)
        mask.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(alpha))
        mask.recycle()
        val out = ArrayList<Triple<Float, Float, Float>>()
        var minX = gw; var maxX = -1
        for (y in 0 until gh) for (x in 0 until gw) {
            if ((alpha[y * stride + x].toInt() and 255) < 128) continue
            val shade = 1f - 0.62f * ((y - numberTop) / numberHeight).coerceIn(0f, 1f)
            out += Triple(x + 0.5f, y + 0.5f, shade)
            if (x < minX) minX = x
            if (x > maxX) maxX = x
        }
        // Fonts place digits by their advance, not their ink; centre what is actually drawn.
        if (maxX < 0) return out
        val shift = (gw - (maxX + 1 + minX)) / 2
        return if (shift == 0) out else out.map { (x, y, t) -> Triple(x + shift, y, t) }
    }

    /**
     * Hands the dots their new homes, keeping each near where it was: both lists are walked left to right. A longer
     * list splits dots off their neighbours; a shorter one sends the spare dots home with a neighbour, fading out.
     */
    private fun retarget(homes: List<Triple<Float, Float, Float>>) {
        val live = dots.filter { !it.dying }.sortedWith(compareBy({ it.hx }, { it.hy }))
        val sorted = homes.sortedWith(compareBy({ it.first }, { it.second }))
        val next = ArrayList<Dot>()
        if (sorted.size >= live.size) {
            val used = BooleanArray(live.size)
            sorted.forEachIndexed { j, (x, y, t) ->
                val i = (j.toLong() * live.size / sorted.size).toInt()
                val from = live[i]
                val dot = if (used[i]) Dot(from.x, from.y, x, y, t).also { it.vx = from.vx; it.vy = from.vy } else from
                used[i] = true
                dot.hx = x; dot.hy = y; dot.tone = t
                next += dot
            }
        } else {
            val taken = BooleanArray(sorted.size)
            live.forEachIndexed { i, dot ->
                val j = (i.toLong() * sorted.size / live.size).toInt()
                val (x, y, t) = sorted[j]
                dot.hx = x; dot.hy = y; dot.tone = t
                if (taken[j]) dot.dying = true
                taken[j] = true
                next += dot
            }
        }
        next += dots.filter { it.dying && it !in next }
        dots = next
    }

    private fun burst(strength: Float) {
        val random = Random(System.nanoTime())
        for (d in dots) {
            val a = random.nextFloat() * 6.2831855f
            val v = strength * (0.4f + random.nextFloat() * 0.6f)
            d.vx += cos(a) * v; d.vy += sin(a) * v
        }
        restless = true
    }

    override fun step(seconds: Float) {
        if (gw == 0) return
        if (built != dayKey(today())) rebuild(BURST)
        if (!animated || seconds <= 0f) return
        val steps = ceil(seconds / 0.017f).toInt().coerceIn(1, 15)
        val h = seconds / steps
        val reach = REACH * gw / 120f
        val reach2 = reach * reach
        val random = Random(System.nanoTime())
        var moving = 0f
        repeat(steps) {
            for (d in dots) {
                var ax = SPRING * (d.hx - d.x) - DAMPING * d.vx
                var ay = SPRING * (d.hy - d.y) - DAMPING * d.vy
                for (p in pointers.values) {
                    val dx = d.x - p[0]; val dy = d.y - p[1]
                    val d2 = dx * dx + dy * dy
                    if (d2 < reach2 && d2 > 1e-4f) {
                        val dist = kotlin.math.sqrt(d2)
                        val f = 1f - dist / reach
                        val push = 1100f * f * f
                        ax += dx / dist * push + (random.nextFloat() - 0.5f) * 500f * f
                        ay += dy / dist * push + (random.nextFloat() - 0.5f) * 500f * f
                    }
                }
                d.vx += ax * h; d.vy += ay * h
                d.x += d.vx * h; d.y += d.vy * h
                if (d.dying) d.life -= h * 2.2f
                val m = abs(d.vx) + abs(d.vy) + abs(d.hx - d.x) + abs(d.hy - d.y)
                if (m > moving) moving = m
            }
        }
        dots.removeAll { it.dying && it.life <= 0f }
        restless = moving > 0.03f || dots.any { it.dying }
    }

    override fun render() {
        val paper = palette[0]
        px.fill(paper)
        for (d in dots) {
            val x = floor(d.x).toInt(); val y = floor(d.y).toInt()
            if (x !in 0 until gw || y !in 0 until gh) continue
            val v = d.tone * if (d.dying) d.life.coerceAtLeast(0f) else 1f
            val c = PixelDither.pick(v, x, y, palette)
            val i = y * gw + x
            // Keep the brighter of two dots landing on one cell.
            if (c != paper && (px[i] == paper || PixelDither.luminance(c) > PixelDither.luminance(px[i]))) px[i] = c
        }
    }

    /** The month and year, then the weekday, in Mono's font under the number. */
    override fun drawOverlay(canvas: Canvas) {
        val now = today()
        val month = android.text.format.DateFormat.format("MMM yyyy", now).toString().uppercase(Locale.getDefault())
        val weekday = android.text.format.DateFormat.format("EEEE", now).toString().uppercase(Locale.getDefault())
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, resources.displayMetrics)
        wordPaint.textSize = size
        val top = screenY(numberTop + numberHeight) + maxOf(size * 1.1f, numberHeight * cell * 0.2f)
        wordPaint.color = ink
        canvas.drawText(month, width / 2f, top + size, wordPaint)
        wordPaint.color = palette[2]
        canvas.drawText(weekday, width / 2f, top + size * 2.2f, wordPaint)
    }

    override fun handleTouch(event: MotionEvent) {
        fun gridX(i: Int) = (event.getX(i) - screenX(0f)) / cell
        fun gridY(i: Int) = (event.getY(i) - screenY(0f)) / cell
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                pointers[event.getPointerId(i)] = floatArrayOf(gridX(i), gridY(i))
                if (event.actionMasked == MotionEvent.ACTION_DOWN) down = floatArrayOf(gridX(i), gridY(i), event.eventTime.toFloat())
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                pointers[event.getPointerId(i)]?.let { it[0] = gridX(i); it[1] = gridY(i) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val i = event.actionIndex
                pointers.remove(event.getPointerId(i))
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    // A quick tap scatters the number and lets it form again.
                    down?.let { if (hypot(gridX(i) - it[0], gridY(i) - it[1]) < 3f && event.eventTime - it[2] < 300f) burst(30f) }
                    down = null
                }
                if (event.actionMasked != MotionEvent.ACTION_POINTER_UP) pointers.clear()
            }
        }
        restless = true
        wake()
    }
}
