package ohi.andre.consolelauncher.presentation

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.Tuils
import kotlin.math.max

/**
 * The unified pane as one frame: an outer line round output, status, input and chips, a thin divider between each,
 * and the OUTPUT and Status labels sitting in the line. The sections inside draw no borders of their own.
 */
internal object UnifiedFramePresentation {
    private val sections = intArrayOf(R.id.unified_bottom_console, R.id.input_group, R.id.tools_view, R.id.suggestions_container)

    fun apply(root: View, appearance: HomeAppearance) {
        val tray = root.findViewById<ViewGroup>(R.id.terminal_tray_container) ?: return
        val listener = tray.getTag(R.id.unified_frame_binding) as? View.OnLayoutChangeListener
        val status = root.findViewById<ViewGroup>(R.id.unified_status_container)
        val statusListener = status?.getTag(R.id.unified_frame_binding) as? View.OnLayoutChangeListener
        // Inside the unified frame the output's scrollbar showed as a stray grey mark above the pane; it has none there.
        val unified = HomeLayoutPresentation.unifiedPane(appearance)
        for (id in intArrayOf(R.id.terminal_output_border, R.id.terminal_view)) root.findViewById<View>(id)?.isVerticalScrollBarEnabled = !unified
        // The unified pane is Classic's: the bar homes share this layout, and framed, their empty space became one
        // black panel over the wallpaper.
        if (!unified) {
            for (view in listOfNotNull(tray, status)) {
                if (view.foreground is Frame) view.foreground = null
                if (view.background is Frame) view.background = null
            }
            listener?.let { tray.removeOnLayoutChangeListener(it); tray.setTag(R.id.unified_frame_binding, null) }
            statusListener?.let { status?.removeOnLayoutChangeListener(it); status?.setTag(R.id.unified_frame_binding, null) }
            return
        }
        val style = appearance.borderStyle()
        val dp = root.resources.displayMetrics.density
        val dashed = appearance.bool(Ui.enable_dashed_border)
        val radius = Tuils.dpToPx(root.context, appearance.radius(Ui.output_corner_radius)).toFloat()
        val lines = Frame(lines = true, color = appearance.color(Theme.terminal_border_color), stroke = style.stroke * dp,
            dash = if (dashed) style.dash * dp else 0f, gap = style.gap * dp, radius = radius)
        val fill = Frame(lines = false, color = appearance.color(Theme.unified_status_background_color), stroke = style.stroke * dp,
            dash = 0f, gap = 0f, radius = radius)
        tray.foreground = lines
        tray.background = fill
        if (listener == null) View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> measure(v as ViewGroup) }
            .also { tray.addOnLayoutChangeListener(it); tray.setTag(R.id.unified_frame_binding, it) }
        measure(tray)
        // In landscape the status block goes back to the top section and carries its own frame, STATUS in its line.
        status?.let { group ->
            group.foreground = Frame(true, lines.color, lines.stroke, lines.dash, lines.gap, radius)
            group.background = Frame(false, fill.color, fill.stroke, 0f, 0f, radius)
            if (statusListener == null) View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> measureStatus(v as ViewGroup) }
                .also { group.addOnLayoutChangeListener(it); group.setTag(R.id.unified_frame_binding, it) }
            measureStatus(group)
        }
    }

    /** The status block's own frame, drawn only while it sits outside the bottom console's frame. */
    private fun measureStatus(group: ViewGroup) {
        val lines = group.foreground as? Frame ?: return
        val fill = group.background as? Frame
        var parent = group.parent
        while (parent != null && (parent as? View)?.id != R.id.unified_bottom_console) parent = parent.parent
        val title = group.findViewById<View>(R.id.unified_status_title)
        val ownTop = group.getTag(R.id.home_border_layout_binding) as? Int
        if (parent != null || title == null || !title.isShown) {
            lines.layout(RectF(), emptyList(), emptyList()); fill?.layout(RectF(), emptyList(), emptyList())
            // Back in the console: its own top padding again.
            if (ownTop != null) { group.setTag(R.id.home_border_layout_binding, null); group.post { group.setPadding(group.paddingLeft, ownTop, group.paddingRight, group.paddingBottom) } }
            return
        }
        // Standing alone at the top of the screen, the label needs room above its line or its top is cut off.
        val room = title.height / 2 + Tuils.dpToPx(group.context, 6)
        if (group.paddingTop < room) {
            if (ownTop == null) group.setTag(R.id.home_border_layout_binding, group.paddingTop)
            group.post { group.setPadding(group.paddingLeft, room, group.paddingRight, group.paddingBottom) }
            return
        }
        val bounds = Rect(0, 0, title.width, title.height).also { group.offsetDescendantRectToMyCoords(title, it) }
        val y = bounds.exactCenterY()
        val band = max(lines.stroke * 2f, Tuils.dpToPx(group.context, 3).toFloat())
        val gutter = Tuils.dpToPx(group.context, 4).toFloat()
        val frame = RectF(0f, y, group.width.toFloat(), group.height.toFloat())
        val gapLeft = max(Tuils.dpToPx(group.context, 6).toFloat(), bounds.left - gutter)
        val gear = group.findViewById<View>(R.id.unified_status_settings)?.takeIf { it.isShown }
            ?.let { Rect(0, 0, it.width, it.height).also { r -> group.offsetDescendantRectToMyCoords(it, r) } }
        lines.layout(frame, emptyList(), listOfNotNull(RectF(gapLeft, y - band, bounds.right + gutter, y + band),
            gear?.let { RectF(it.left - gutter, y - band, it.right + gutter, y + band) }))
        // The title's top half stands above the line; give it the panel's background so it never sits on the wallpaper.
        fill?.layout(frame, emptyList(), listOf(RectF(gapLeft, bounds.top.toFloat(), bounds.right + gutter, y + band)))
    }

    /** Where the frame, dividers and label gaps fall, from the sections as they are laid out now. */
    private fun measure(tray: ViewGroup) {
        val lines = tray.foreground as? Frame ?: return
        val fill = tray.background as? Frame
        fun bounds(id: Int): Rect? {
            val view = tray.findViewById<View>(id) ?: return null
            if (!view.isShown || view.width <= 0 || view.height <= 0) return null
            return Rect(0, 0, view.width, view.height).also { tray.offsetDescendantRectToMyCoords(view, it) }
        }
        val output = bounds(R.id.terminal_output_border)
        val tab = bounds(R.id.terminal_tray_toggle)
        val title = bounds(R.id.unified_status_title)
        val top = tab?.exactCenterY() ?: output?.top?.toFloat() ?: 0f
        val parts: List<Pair<Int, Rect>> = sections.toList().mapNotNull { id: Int -> bounds(id)?.let { r -> Pair(id, r) } }
        val bottom = (parts.maxOfOrNull { it.second.bottom } ?: output?.bottom ?: tray.height).toFloat()
        val dividers = ArrayList<Float>()
        var covered = Int.MIN_VALUE / 2
        for ((id, rect) in parts) {
            // A section inside one already divided gets no line of its own.
            if (rect.top < covered - 1) continue
            covered = rect.bottom
            // The status divider runs through its title, so STATUS sits in the line; the others sit at the section's top.
            val y = if (id == R.id.unified_bottom_console && title != null) title.exactCenterY() else rect.top.toFloat()
            if (y > top + 1f) dividers += y
        }
        // A gap is only as tall as the line it opens, and stops short of the corner, as in "┌─ OUTPUT ───".
        val gutter = Tuils.dpToPx(tray.context, 4).toFloat()
        val band = max(lines.stroke * 2f, Tuils.dpToPx(tray.context, 3).toFloat())
        val corner = Tuils.dpToPx(tray.context, 6).toFloat()
        fun gap(label: Rect?, y: Float) = label?.let { RectF(max(corner, it.left - gutter), y - band, it.right + gutter, y + band) }
        val cutouts = listOfNotNull(gap(tab, top), gap(title, title?.exactCenterY() ?: 0f),
            gap(bounds(R.id.unified_status_settings), title?.exactCenterY() ?: 0f))
        val frame = RectF(0f, top, tray.width.toFloat(), bottom)
        lines.layout(frame, dividers, cutouts)
        val tabPatch = tab?.let { RectF(max(corner, it.left - gutter), it.top.toFloat(), it.right + gutter, top + band) }
        fill?.layout(frame, emptyList(), listOfNotNull(tabPatch))
    }

    private class Frame(val lines: Boolean, val color: Int, val stroke: Float, val dash: Float, val gap: Float, val radius: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = this@Frame.color
            style = if (lines) Paint.Style.STROKE else Paint.Style.FILL
            strokeWidth = stroke
            if (lines && dash > 0f) pathEffect = DashPathEffect(floatArrayOf(dash, max(1f, gap)), 0f)
        }
        private val divider = Paint(paint).apply { strokeWidth = max(1f, stroke * 0.75f) }
        private var frame = RectF()
        private var dividers: List<Float> = emptyList()
        private var cutouts: List<RectF> = emptyList()

        fun layout(frame: RectF, dividers: List<Float>, cutouts: List<RectF>) {
            this.frame = frame; this.dividers = dividers; this.cutouts = cutouts
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            if (frame.isEmpty) return
            val inset = stroke / 2f
            val rect = RectF(frame.left + inset, frame.top + inset, frame.right - inset, frame.bottom - inset)
            if (!lines) {
                canvas.drawRoundRect(rect, radius, radius, paint)
                for (patch in cutouts) canvas.drawRect(patch, paint)
                return
            }
            val saved = canvas.save()
            for (cut in cutouts) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) canvas.clipOutRect(cut)
                else @Suppress("DEPRECATION") canvas.clipRect(cut, android.graphics.Region.Op.DIFFERENCE)
            }
            canvas.drawRoundRect(rect, radius, radius, paint)
            for (y in dividers) canvas.drawLine(rect.left, y, rect.right, y, divider)
            canvas.restoreToCount(saved)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha; divider.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; divider.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
