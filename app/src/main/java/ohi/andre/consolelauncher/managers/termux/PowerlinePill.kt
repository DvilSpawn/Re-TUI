package ohi.andre.consolelauncher.managers.termux

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.TextView

/**
 * A powerline segment: a filled band with a chevron on its right; a segment that follows another has the matching
 * notch on its left, so a row of them reads as one prompt (`~/path ▶ branch ▶`).
 */
class PowerlinePill(color: Int, private val tip: Float, private val notched: Boolean, private val chevron: Boolean = true) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val l = b.left.toFloat(); val t = b.top.toFloat(); val r = b.right.toFloat(); val bottom = b.bottom.toFloat()
        val mid = (t + bottom) / 2f
        path.reset()
        path.moveTo(l, t)
        if (chevron) {
            path.lineTo(r - tip, t)
            path.lineTo(r, mid)
            path.lineTo(r - tip, bottom)
        } else {
            path.lineTo(r, t)
            path.lineTo(r, bottom)
        }
        path.lineTo(l, bottom)
        if (notched) path.lineTo(l + tip, mid)
        path.close()
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Styles [view] as a segment in [color], with dark or light text, whichever reads on it. */
        fun style(view: TextView, color: Int, notched: Boolean) {
            val density = view.resources.displayMetrics.density
            val tip = 7f * density
            view.background = PowerlinePill(color or 0xFF000000.toInt(), tip, notched)
            view.setTextColor(if (luminance(color) > 0.5f) 0xFF15090C.toInt() else Color.WHITE)
            view.setShadowLayer(0f, 0f, 0f, 0)
            val side = (8 * density).toInt()
            view.setPadding(side + if (notched) tip.toInt() else 0, view.paddingTop, side + tip.toInt(), view.paddingBottom)
        }

        /** A flat band in [color] for a button (no chevron, it ends a row rather than leading on). */
        fun fill(view: TextView, color: Int) {
            val side = (8 * view.resources.displayMetrics.density).toInt()
            view.background = PowerlinePill(color or 0xFF000000.toInt(), 0f, notched = false, chevron = false)
            view.setTextColor(if (luminance(color) > 0.5f) 0xFF15090C.toInt() else Color.WHITE)
            view.setPadding(side, view.paddingTop, side, view.paddingBottom)
        }

        /**
         * Styles [view] as a Terminal home pill in the chosen pill style: the arrow segment, the name in brackets or
         * in your own marks, or, for a folder, one arrow per folder. It follows the view's text as that changes.
         */
        fun terminal(view: TextView, color: Int, notched: Boolean) {
            fit(view, color, notched)
            if (watched.add(view)) view.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { styles[view]?.let { (c, n) -> fit(view, c, n) } }
            })
            styles[view] = color to notched
        }
        private val watched = java.util.Collections.newSetFromMap(java.util.WeakHashMap<TextView, Boolean>())
        private val styles = java.util.WeakHashMap<TextView, Pair<Int, Boolean>>()

        /** The marks bracket and custom put around a name. */
        fun marks(): Pair<String, String>? = when (style()) {
            "bracket" -> "[" to "]"
            "custom" -> ohi.andre.consolelauncher.managers.settings.LauncherSettings.get(ohi.andre.consolelauncher.managers.xml.options.Ui.terminal_pill_left).orEmpty().take(3) to
                ohi.andre.consolelauncher.managers.settings.LauncherSettings.get(ohi.andre.consolelauncher.managers.xml.options.Ui.terminal_pill_right).orEmpty().take(3)
            else -> null
        }
        private fun style() = ohi.andre.consolelauncher.managers.settings.LauncherSettings.get(ohi.andre.consolelauncher.managers.xml.options.Ui.terminal_pill_style)

        /** The spaces before and after a name: marks go around the name itself, so "$ " reads "[$] ", gap kept. */
        fun spaces(text: CharSequence): Pair<String, String> {
            val t = text.toString()
            return t.takeWhile { it == ' ' } to if (t.isBlank()) "" else t.takeLastWhile { it == ' ' }
        }

        /** The folders of a path a breadcrumb shows: the last three, after "…" when there are more. */
        fun folders(text: CharSequence): List<String>? {
            val t = text.toString().trim()
            if (!(t == "~" || t.startsWith("~/") || (t.startsWith("/") && t.length > 1))) return null
            val parts = t.split('/').filter { it.isNotEmpty() }.toMutableList()
            if (t.startsWith("/")) parts.add(0, "/")
            return if (parts.size > 4) listOf("…") + parts.takeLast(3) else parts
        }

        private fun fit(view: TextView, color: Int, notched: Boolean) {
            val density = view.resources.displayMetrics.density
            val marks = marks()
            val path = if (style() == "breadcrumb") folders(view.text) else null
            if (path == null) view.textScaleX = 1f
            when {
                marks != null -> {
                    view.background = Marks(view, marks.first, marks.second, color or 0xFF000000.toInt(), if (notched) 4 * density else 0f)
                    view.setTextColor(color or 0xFF000000.toInt())
                    val gap = 2 * density
                    view.setPadding(((if (notched) 4 * density else 0f) + view.paint.measureText(marks.first) + if (marks.first.isEmpty()) 0f else gap).toInt(), view.paddingTop,
                        (view.paint.measureText(marks.second) + if (marks.second.isEmpty()) 0f else gap).toInt(), view.paddingBottom)
                }
                path != null -> {
                    val second = ohi.andre.consolelauncher.managers.settings.ThemeColorResolver.color(ohi.andre.consolelauncher.managers.xml.options.Theme.terminal_pill2_color)
                    val crumbs = Crumbs(view, path, color or 0xFF000000.toInt(), second or 0xFF000000.toInt(), 7f * density, 8f * density)
                    view.background = crumbs
                    view.setTextColor(Color.TRANSPARENT)
                    // The path's own text is hidden and squeezed to fit, so the pill is as wide as its segments.
                    view.textScaleX = 1f
                    val raw = view.paint.measureText(view.text.toString())
                    if (raw > crumbs.width()) view.textScaleX = crumbs.width() / raw
                    view.setPadding(0, view.paddingTop, maxOf(0, (crumbs.width() - raw * view.textScaleX).toInt()), view.paddingBottom)
                }
                else -> style(view, color, notched)
            }
        }

        private fun luminance(color: Int) =
            (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f
    }
}

/** Bracket and custom: the name in the pill colour between two marks, drawn by the view's own paint. */
private class Marks(private val view: TextView, private val left: String, private val right: String, private val color: Int, private val inset: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        paint.set(view.paint); paint.color = color
        val y = view.baseline.toFloat()
        val (lead, trail) = PowerlinePill.spaces(view.text)
        canvas.drawText(left, bounds.left + inset + paint.measureText(lead), y, paint)
        canvas.drawText(right, bounds.right - paint.measureText(right) - paint.measureText(trail), y, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Breadcrumb: one arrow segment per folder, the colours taking turns, each chevron nested in the next notch. */
private class Crumbs(private val view: TextView, private val parts: List<String>, private val first: Int, private val second: Int,
                     private val tip: Float, private val side: Float) : Drawable() {
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val measure = Paint(view.paint).apply { textScaleX = 1f }
    private fun widthOf(i: Int) = side * 2 + measure.measureText(parts[i]) + tip + if (i > 0) tip else 0f
    fun width() = parts.indices.sumOf { widthOf(it).toDouble() }.toFloat() - (parts.size - 1) * tip
    override fun draw(canvas: Canvas) {
        text.set(view.paint); text.textScaleX = 1f
        val top = bounds.top; val bottom = bounds.bottom
        var x = bounds.left.toFloat()
        val y = view.baseline.toFloat()
        parts.forEachIndexed { i, part ->
            val w = widthOf(i)
            val color = if (i % 2 == 0) first else second
            PowerlinePill(color, tip, notched = i > 0).apply { setBounds(x.toInt(), top, (x + w).toInt(), bottom) }.draw(canvas)
            text.color = if ((0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f > 0.5f) 0xFF15090C.toInt() else Color.WHITE
            canvas.drawText(part, x + side + if (i > 0) tip else 0f, y, text)
            x += w - tip
        }
    }
    override fun setAlpha(alpha: Int) { text.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { text.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
