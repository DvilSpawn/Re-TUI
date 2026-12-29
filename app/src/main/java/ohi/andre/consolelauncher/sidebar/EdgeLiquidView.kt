package ohi.andre.consolelauncher.sidebar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * Draws [liquid] over the whole screen, between the edges [originX] and [originX] + [wide]. The tab going in and coming
 * out is drawn by the stack, in its own window; they take turns, because two windows never change on the same frame
 * for certain.
 */
@SuppressLint("ViewConstructor")
internal class EdgeLiquidView(context: Context, private val liquid: EdgeLiquid, private val stack: EdgeStackView, private val originX: Int, private val wide: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val barHalf = 1.25f * EdgeSidebar.widthScale()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stack.bezelColor }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stack.textColor; alpha = 64; style = Paint.Style.STROKE; strokeWidth = density }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stack.accentColor }
    private val path = Path()
    private val bar = RectF()
    private val at = IntArray(2)
    /** Frames drawn so far: the window is on its way up until it has drawn one. */
    var drawn = 0; private set

    private fun px(dp: Float) = dp * density

    /** Takes over the liquid's shape as it is now. */
    fun refresh() {
        liquid.trace(barHalf)
        path.rewind()
        val p = liquid.points
        var start = 0
        for (l in 0 until liquid.loops) {
            val end = liquid.loopEnds[l]
            // Curves from the middle of one side to the middle of the next, so the raster does not show.
            path.moveTo(px(p[end - 2] + p[start]) / 2, px(p[end - 1] + p[start + 1]) / 2)
            var i = start
            while (i < end) {
                val n = if (i + 2 < end) i + 2 else start
                path.quadTo(px(p[i]), px(p[i + 1]), px(p[i] + p[n]) / 2, px(p[i + 1] + p[n + 1]) / 2)
                i += 2
            }
            path.close()
            start = end
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        drawn++
        if (liquid.loops == 0) return
        getLocationOnScreen(at)
        canvas.translate((originX - at[0]).toFloat(), -at[1].toFloat())
        // Beside a camera cutout or a navigation bar there is screen past the edge.
        canvas.clipRect(0f, 0f, wide.toFloat(), canvas.height.toFloat() + at[1])
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, rimPaint)
        val x = px(liquid.barX); val y = px(liquid.barY); val w = px(liquid.barHalfWidth); val h = px(liquid.barHalfHeight)
        bar.set(x - w, y - h, x + w, y + h)
        barPaint.alpha = stack.pillAlpha + ((255 - stack.pillAlpha) * liquid.barLift).toInt()
        canvas.clipPath(path)
        canvas.drawRoundRect(bar, minOf(w, h), minOf(w, h), barPaint)
    }
}
