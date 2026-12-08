package ohi.andre.consolelauncher.owl

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min

/**
 * OWL's containers in one ViewGroup: a Column or Row (gap, justify, align, weights), a Flow that wraps, a Grid of
 * equal columns, and a Box that stacks its children at an alignment.
 */
class OwlLayout(context: Context, val mode: Mode) : ViewGroup(context) {
    enum class Mode { COLUMN, ROW, FLOW, GRID, BOX }

    var gap = 0
    var justify: String? = null
    var align: String? = null
    var columns = 2

    /** How OWL sized a child: a fixed size in px, filling a side, or a share of what's left. */
    class Params(
        var fixedWidth: Int? = null,
        var fixedHeight: Int? = null,
        var fillWidth: Boolean = false,
        var fillHeight: Boolean = false,
        var weight: Float = 0f,
    ) : ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)

    override fun generateDefaultLayoutParams() = Params()
    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is Params
    override fun generateLayoutParams(p: ViewGroup.LayoutParams?) = Params()

    private val shown get() = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }
    private fun View.p() = layoutParams as Params

    private fun spec(fixed: Int?, fill: Boolean, available: Int, bounded: Boolean): Int = when {
        fixed != null -> MeasureSpec.makeMeasureSpec(fixed, MeasureSpec.EXACTLY)
        fill && bounded -> MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY)
        bounded -> MeasureSpec.makeMeasureSpec(available.coerceAtLeast(0), MeasureSpec.AT_MOST)
        else -> MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wMode = MeasureSpec.getMode(widthMeasureSpec); val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val padW = paddingLeft + paddingRight; val padH = paddingTop + paddingBottom
        val availW = MeasureSpec.getSize(widthMeasureSpec) - padW
        val availH = MeasureSpec.getSize(heightMeasureSpec) - padH
        val boundW = wMode != MeasureSpec.UNSPECIFIED; val boundH = hMode != MeasureSpec.UNSPECIFIED
        val kids = shown
        var contentW = 0; var contentH = 0
        when (mode) {
            Mode.COLUMN, Mode.ROW -> {
                val vertical = mode == Mode.COLUMN
                val mainAvail = if (vertical) availH else availW
                val mainBound = if (vertical) boundH else boundW
                val gaps = gap * (kids.size - 1).coerceAtLeast(0)
                var used = gaps; var cross = 0
                // A fill along the main axis takes a share of the room left, as a weight of one would.
                fun share(v: View) = v.p().weight.takeIf { it > 0f } ?: if (if (vertical) v.p().fillHeight else v.p().fillWidth) 1f else 0f
                val weighted = kids.filter { share(it) > 0f && mainBound }
                for (v in kids - weighted.toSet()) {
                    val p = v.p()
                    if (vertical) v.measure(spec(p.fixedWidth, p.fillWidth, availW, boundW), spec(p.fixedHeight, false, (availH - used).coerceAtLeast(0), boundH))
                    else v.measure(spec(p.fixedWidth, false, (availW - used).coerceAtLeast(0), boundW), spec(p.fixedHeight, p.fillHeight, availH, boundH))
                    used += if (vertical) v.measuredHeight else v.measuredWidth
                    cross = max(cross, if (vertical) v.measuredWidth else v.measuredHeight)
                }
                val total = weighted.sumOf { share(it).toDouble() }.toFloat()
                var left = (mainAvail - used).coerceAtLeast(0)
                weighted.forEachIndexed { i, v ->
                    val p = v.p()
                    val size = if (i == weighted.lastIndex) left else (left * share(v) / total).toInt().also { left -= it }
                    if (vertical) v.measure(spec(p.fixedWidth, p.fillWidth, availW, boundW), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
                    else v.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), spec(p.fixedHeight, p.fillHeight, availH, boundH))
                    used += size
                    cross = max(cross, if (vertical) v.measuredWidth else v.measuredHeight)
                }
                if (vertical) { contentW = cross; contentH = used } else { contentW = used; contentH = cross }
            }
            Mode.FLOW -> {
                var x = 0; var lineH = 0; var y = 0; var widest = 0
                for (v in kids) {
                    val p = v.p()
                    v.measure(spec(p.fixedWidth, p.fillWidth, availW, boundW), spec(p.fixedHeight, false, availH, false))
                    if (x > 0 && boundW && x + v.measuredWidth > availW) { y += lineH + gap; x = 0; lineH = 0 }
                    x += v.measuredWidth + gap; lineH = max(lineH, v.measuredHeight); widest = max(widest, x - gap)
                }
                contentW = widest; contentH = y + lineH
            }
            Mode.GRID -> {
                val cols = columns.coerceAtLeast(1)
                val cell = ((availW - gap * (cols - 1)) / cols).coerceAtLeast(0)
                val heights = ArrayList<Int>()
                kids.forEachIndexed { i, v ->
                    val p = v.p()
                    v.measure(MeasureSpec.makeMeasureSpec(cell, if (p.fillWidth) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST), spec(p.fixedHeight, false, availH, false))
                    if (i % cols == 0) heights += 0
                    heights[heights.lastIndex] = max(heights.last(), v.measuredHeight)
                }
                contentW = availW; contentH = heights.sum() + gap * (heights.size - 1).coerceAtLeast(0)
            }
            Mode.BOX -> {
                for (v in kids) {
                    val p = v.p()
                    v.measure(spec(p.fixedWidth, p.fillWidth || p.weight > 0f, availW, boundW), spec(p.fixedHeight, p.fillHeight || p.weight > 0f, availH, boundH))
                    contentW = max(contentW, v.measuredWidth); contentH = max(contentH, v.measuredHeight)
                }
            }
        }
        val w = if (wMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else min(contentW + padW, if (boundW) availW + padW else Int.MAX_VALUE)
        val h = if (hMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else min(contentH + padH, if (boundH) availH + padH else Int.MAX_VALUE)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val kids = shown
        val w = r - l - paddingLeft - paddingRight; val h = b - t - paddingTop - paddingBottom
        val x0 = paddingLeft; val y0 = paddingTop
        when (mode) {
            Mode.COLUMN, Mode.ROW -> {
                val vertical = mode == Mode.COLUMN
                val main = if (vertical) h else w
                val sizes = kids.map { if (vertical) it.measuredHeight else it.measuredWidth }
                val free = (main - sizes.sum() - gap * (kids.size - 1).coerceAtLeast(0)).coerceAtLeast(0)
                val n = kids.size
                var pos: Float; var between: Float
                when (justify) {
                    "center" -> { pos = free / 2f; between = gap.toFloat() }
                    "end" -> { pos = free.toFloat(); between = gap.toFloat() }
                    "spaceBetween" -> { pos = 0f; between = if (n > 1) (main - sizes.sum()).toFloat() / (n - 1) else 0f }
                    "spaceAround" -> { val s = (main - sizes.sum()).toFloat() / n.coerceAtLeast(1); pos = s / 2; between = s }
                    "spaceEvenly" -> { val s = (main - sizes.sum()).toFloat() / (n + 1); pos = s; between = s }
                    else -> { pos = 0f; between = gap.toFloat() }
                }
                for ((i, v) in kids.withIndex()) {
                    val crossSize = if (vertical) v.measuredWidth else v.measuredHeight
                    val crossRoom = if (vertical) w else h
                    val crossAt = when (align) {
                        "center" -> (crossRoom - crossSize) / 2
                        "end", "bottom" -> crossRoom - crossSize
                        "start", "top" -> 0
                        else -> if (vertical) 0 else (crossRoom - crossSize) / 2
                    }
                    val at = pos.toInt()
                    if (vertical) v.layout(x0 + crossAt, y0 + at, x0 + crossAt + v.measuredWidth, y0 + at + v.measuredHeight)
                    else v.layout(x0 + at, y0 + crossAt, x0 + at + v.measuredWidth, y0 + crossAt + v.measuredHeight)
                    pos += sizes[i] + between
                }
            }
            Mode.FLOW -> {
                var x = 0; var y = 0; var lineH = 0
                for (v in kids) {
                    if (x > 0 && x + v.measuredWidth > w) { y += lineH + gap; x = 0; lineH = 0 }
                    v.layout(x0 + x, y0 + y, x0 + x + v.measuredWidth, y0 + y + v.measuredHeight)
                    x += v.measuredWidth + gap; lineH = max(lineH, v.measuredHeight)
                }
            }
            Mode.GRID -> {
                val cols = columns.coerceAtLeast(1)
                val cell = ((w - gap * (cols - 1)) / cols).coerceAtLeast(0)
                var y = 0
                kids.chunked(cols).forEach { row ->
                    row.forEachIndexed { c, v -> val x = c * (cell + gap); v.layout(x0 + x, y0 + y, x0 + x + v.measuredWidth, y0 + y + v.measuredHeight) }
                    y += row.maxOf { it.measuredHeight } + gap
                }
            }
            Mode.BOX -> for (v in kids) {
                val a = align.orEmpty()
                val x = when {
                    a == "center" || a == "top" || a == "bottom" -> (w - v.measuredWidth) / 2
                    a.endsWith("End") || a == "end" -> w - v.measuredWidth
                    else -> 0
                }
                val y = when {
                    a == "center" || a == "start" || a == "end" -> (h - v.measuredHeight) / 2
                    a.startsWith("bottom") -> h - v.measuredHeight
                    else -> 0
                }
                v.layout(x0 + x, y0 + y, x0 + x + v.measuredWidth, y0 + y + v.measuredHeight)
            }
        }
    }
}
