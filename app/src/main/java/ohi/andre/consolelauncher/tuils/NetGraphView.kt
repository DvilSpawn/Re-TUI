package ohi.andre.consolelauncher.tuils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.net.TrafficStats
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * The unified pane's live network strip: one bar per second of traffic, newest on the right. It samples Android's
 * byte counters only while it is on screen, so a hidden pane costs nothing.
 */
class NetGraphView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    /** Bytes per second received and sent in the last sample, for the pane's title. */
    var onRate: ((down: Long, up: Long) -> Unit)? = null

    private val samples = ArrayDeque<Long>()
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastAt = 0L
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val newest = Paint(Paint.ANTI_ALIAS_FLAG)
    private val baseline = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sampling = false

    /** False on devices that do not report traffic; the pane then hides the strip. */
    val supported: Boolean get() = TrafficStats.getTotalRxBytes() != TrafficStats.UNSUPPORTED.toLong()

    fun setColors(ink: Int, accent: Int) {
        bar.color = withAlpha(ink, 0x55)
        newest.color = accent
        baseline.color = withAlpha(ink, 0x66)
        invalidate()
    }

    private val tick = object : Runnable {
        override fun run() {
            sample()
            if (sampling) postDelayed(this, PERIOD_MS)
        }
    }

    private fun sample() {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val now = SystemClock.elapsedRealtime()
        if (rx < 0 || tx < 0) return
        if (lastRx >= 0 && now > lastAt) {
            val seconds = (now - lastAt) / 1000f
            val down = ((rx - lastRx).coerceAtLeast(0) / seconds).toLong()
            val up = ((tx - lastTx).coerceAtLeast(0) / seconds).toLong()
            samples.addLast(down + up)
            while (samples.size > BARS) samples.removeFirst()
            onRate?.invoke(down, up)
            invalidate()
        }
        lastRx = rx; lastTx = tx; lastAt = now
    }

    private fun updateSampling() {
        val want = isAttachedToWindow && windowVisibility == VISIBLE && isShown && supported
        if (want == sampling) return
        sampling = want
        removeCallbacks(tick)
        if (want) {
            // A gap of more than a few seconds is not traffic history worth drawing against.
            if (SystemClock.elapsedRealtime() - lastAt > PERIOD_MS * 3) lastRx = -1
            post(tick)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); updateSampling() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); updateSampling() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); updateSampling() }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); post { updateSampling() } }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val line = max(1f, resources.displayMetrics.density)
        canvas.drawRect(0f, h - line, w, h, baseline)
        if (samples.isEmpty()) return
        val gap = max(1f, resources.displayMetrics.density)
        val slot = w / BARS
        val peak = max(samples.max(), MIN_SCALE).toFloat()
        val usable = h - line
        val first = BARS - samples.size
        samples.forEachIndexed { index, value ->
            val left = (first + index) * slot
            val top = usable - usable * (value / peak).coerceIn(0f, 1f)
            val height = (usable - top).coerceAtLeast(if (value > 0) line else 0f)
            canvas.drawRect(left, usable - height, left + slot - gap, usable, if (index >= samples.size - 3) newest else bar)
        }
    }

    companion object {
        const val BARS = 40
        private const val PERIOD_MS = 1000L
        /** 16 KB/s fills the strip at least, so an idle phone does not draw noise as full bars. */
        private const val MIN_SCALE = 16L * 1024

        private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

        /** "1.2M", "340K" or "12B": bytes per second, short enough for the pane's title. */
        fun shortRate(bytes: Long): String = when {
            bytes >= 1_000_000 -> String.format(java.util.Locale.ROOT, "%.1fM", bytes / 1_000_000.0)
            bytes >= 1_000 -> "${bytes / 1_000}K"
            else -> "${bytes}B"
        }
    }
}
