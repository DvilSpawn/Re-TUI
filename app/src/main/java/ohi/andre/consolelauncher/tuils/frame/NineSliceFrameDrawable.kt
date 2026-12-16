package ohi.andre.consolelauncher.tuils.frame

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import kotlin.math.roundToInt

class NineSliceFrameDrawable(
    private val frame: LoadedFrame,
    private val density: Float,
    private val intrinsicDp: Float? = null
) : Drawable() {
    var drawCenter: Boolean = true
    private val spec = frame.spec
    private val filter = spec.filtering == "linear"
    private val source = frame.bitmap
    private val slices = frame.slices
    private val x = intArrayOf(0, spec.leftPx, source.width - spec.rightPx, source.width)
    private val y = intArrayOf(0, spec.topPx, source.height - spec.bottomPx, source.height)
    private val paint = Paint().apply { isFilterBitmap = filter }
    private val shaders = arrayOfNulls<BitmapShader>(9)
    private val topCutouts = ArrayList<RectF>()
    private val bottomCutouts = ArrayList<RectF>()
    val tinted get() = spec.tint

    /** A tinted frame is drawn in [color]; a borderless look's clear colour gives way to the text colour. */
    fun tint(color: Int) {
        val shown = if (color ushr 24 >= 0x40) color else ohi.andre.consolelauncher.managers.settings.ThemeColorResolver.color(
            ohi.andre.consolelauncher.managers.xml.options.Theme.output_text_color)
        setColorFilter(android.graphics.PorterDuffColorFilter(shown, android.graphics.PorterDuff.Mode.SRC_IN))
    }

    /** Label gaps, as for [TerminalBorderDrawable]: x from the left of the bounds, across the top or bottom edge. */
    fun setCutouts(top: List<RectF>, bottom: List<RectF>) {
        topCutouts.clear(); topCutouts.addAll(top)
        bottomCutouts.clear(); bottomCutouts.addAll(bottom)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val scale = fitScale(
            bounds.width().toFloat(),
            bounds.height().toFloat(),
            spec.leftDp * density,
            spec.topDp * density,
            spec.rightDp * density,
            spec.bottomDp * density
        )
        val horizontal = spec.leftDp * density * scale to spec.rightDp * density * scale
        val vertical = spec.topDp * density * scale to spec.bottomDp * density * scale
        val dx = destinationBoundaries(bounds.left, bounds.right, horizontal.first, horizontal.second)
        val dy = destinationBoundaries(bounds.top, bounds.bottom, vertical.first, vertical.second)

        // A label sits in a gap in the edge, as in "┌─ OUTPUT ───"; the corners stay whole.
        val saved = canvas.save()
        fun out(cutouts: List<RectF>, top: Float, bottom: Float) = cutouts.forEach {
            val l = maxOf(dx[1], bounds.left + it.left); val r = minOf(dx[2], bounds.left + it.right)
            if (r <= l) return@forEach
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) canvas.clipOutRect(l, top, r, bottom)
            else @Suppress("DEPRECATION") canvas.clipRect(l, top, r, bottom, android.graphics.Region.Op.DIFFERENCE)
        }
        out(topCutouts, bounds.top.toFloat(), dy[1])
        out(bottomCutouts, dy[2], bounds.bottom.toFloat())
        drawStretch(canvas, 0, 0, dx[0], dy[0], dx[1], dy[1])
        drawStretch(canvas, 2, 0, dx[2], dy[0], dx[3], dy[1])
        drawStretch(canvas, 0, 2, dx[0], dy[2], dx[1], dy[3])
        drawStretch(canvas, 2, 2, dx[2], dy[2], dx[3], dy[3])
        drawEdge(canvas, 1, 0, dx[1], dy[0], dx[2], dy[1], spec.topMode, true)
        drawEdge(canvas, 2, 1, dx[2], dy[1], dx[3], dy[2], spec.rightMode, false)
        drawEdge(canvas, 1, 2, dx[1], dy[2], dx[2], dy[3], spec.bottomMode, true)
        drawEdge(canvas, 0, 1, dx[0], dy[1], dx[1], dy[2], spec.leftMode, false)
        if (drawCenter && spec.centerMode != "none") {
            drawRegion(canvas, 1, 1, RectF(dx[1], dy[1], dx[2], dy[2]), spec.centerMode, null, scale)
        }
        canvas.restoreToCount(saved)
    }

    private fun drawEdge(canvas: Canvas, column: Int, row: Int, left: Float, top: Float, right: Float, bottom: Float, mode: String, horizontal: Boolean) {
        drawRegion(canvas, column, row, RectF(left, top, right, bottom), mode, horizontal)
    }

    private fun drawRegion(
        canvas: Canvas,
        column: Int,
        row: Int,
        destination: RectF,
        mode: String,
        horizontal: Boolean?,
        frameScale: Float = 1f
    ) {
        if (destination.width() <= 0f || destination.height() <= 0f) return
        if (mode == "stretch") {
            drawStretch(canvas, column, row, destination.left, destination.top, destination.right, destination.bottom)
            return
        }

        val tile = slices[row][column]
        val scale = when (horizontal) {
            true -> destination.height() / tile.height
            false -> destination.width() / tile.width
            null -> tileScale() * frameScale
        }.coerceAtLeast(0.01f)
        val scaleX = if (horizontal == false) destination.width() / tile.width else scale
        val scaleY = if (horizontal == true) destination.height() / tile.height else scale
        val shaderIndex = row * 3 + column
        val shader = shaders[shaderIndex] ?: BitmapShader(
            tile,
            if (horizontal == false) Shader.TileMode.CLAMP else Shader.TileMode.REPEAT,
            if (horizontal == true) Shader.TileMode.CLAMP else Shader.TileMode.REPEAT
        ).also { shaders[shaderIndex] = it }
        shader.setLocalMatrix(Matrix().apply {
            setScale(scaleX, scaleY)
            postTranslate(destination.left, destination.top)
        })
        paint.shader = shader
        canvas.drawRect(destination, paint)
        paint.shader = null
    }

    private fun tileScale(): Float {
        val candidates = listOf(
            spec.leftDp * density / spec.leftPx,
            spec.topDp * density / spec.topPx,
            spec.rightDp * density / spec.rightPx,
            spec.bottomDp * density / spec.bottomPx
        ).filter { it > 0f }
        return candidates.firstOrNull() ?: 1f
    }

    private fun drawStretch(canvas: Canvas, column: Int, row: Int, left: Float, top: Float, right: Float, bottom: Float) {
        if (right <= left || bottom <= top) return
        canvas.drawBitmap(
            source,
            android.graphics.Rect(x[column], y[row], x[column + 1], y[row + 1]),
            RectF(left, top, right, bottom),
            paint
        )
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    override fun getAlpha() = paint.alpha
    override fun getColorFilter() = paint.colorFilter

    override fun getConstantState(): ConstantState {
        val source=frame;val scale=density;val intrinsic=intrinsicDp
        val center=drawCenter;val alpha=paint.alpha;val filter=paint.colorFilter
        return object: ConstantState() {
            override fun newDrawable(): Drawable = NineSliceFrameDrawable(source,scale,intrinsic).apply {
                drawCenter=center;setAlpha(alpha);setColorFilter(filter)
            }
            override fun getChangingConfigurations()=0
        }
    }

    override fun getIntrinsicWidth(): Int = intrinsicDp?.let {
        intrinsicDimensions(source.width, source.height, it * density).first
    } ?: -1

    override fun getIntrinsicHeight(): Int = intrinsicDp?.let {
        intrinsicDimensions(source.width, source.height, it * density).second
    } ?: -1

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        internal fun destinationBoundaries(start: Int, end: Int, leading: Float, trailing: Float) = floatArrayOf(
            start.toFloat(),
            (start + leading).roundToInt().toFloat(),
            (end - trailing).roundToInt().toFloat(),
            end.toFloat()
        )

        internal fun fitScale(
            availableWidth: Float,
            availableHeight: Float,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float
        ): Float = minOf(
            1f,
            (availableWidth / (left + right)).coerceAtLeast(0f),
            (availableHeight / (top + bottom)).coerceAtLeast(0f)
        )

        internal fun intrinsicDimensions(sourceWidth: Int, sourceHeight: Int, maxSize: Float): Pair<Int, Int> {
            if (sourceWidth <= 0 || sourceHeight <= 0 || maxSize <= 0f) return 1 to 1
            val scale = maxSize / maxOf(sourceWidth, sourceHeight)
            return (sourceWidth * scale).roundToInt().coerceAtLeast(1) to
                (sourceHeight * scale).roundToInt().coerceAtLeast(1)
        }
    }
}

class FramedDrawable(
    private val fallback: Drawable,
    private val frame: NineSliceFrameDrawable
) : LayerDrawable(arrayOf(fallback, frame)) {
    val border get() = fallback as? TerminalBorderDrawable
    init {
        frame.drawCenter = false
        // A tinted frame takes this surface's own border colour.
        border?.let { if (frame.tinted) frame.tint(it.lineColor) }
    }
    fun setCutouts(top: List<RectF>, bottom: List<RectF>) {
        border?.setCutouts(top, bottom)
        frame.setCutouts(top, bottom)
    }
}
