package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.UIManager
import ohi.andre.consolelauncher.managers.settings.LauncherMode
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Suggestions
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Toolbar
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.Tuils
import kotlin.math.max
import kotlin.math.min

/**
 * `edit` puts the home screen into edit mode: every part you can change gets a thin outline with its name set into
 * the line (`✎ clock`), and tapping the name opens that part's popup right there, so the launcher itself is the
 * preview. Each mode lists its own parts; Classic first. The edge sidebar steps aside while editing.
 */
internal object HomeEditMode {
    /** One control in a part's popup. */
    sealed class Row(val nameRes: Int) {
        class Colour(val key: XMLPrefsSave, nameRes: Int = R.string.home_edit_colour) : Row(nameRes)
        class Number(val key: XMLPrefsSave, nameRes: Int, val min: Int, val max: Int) : Row(nameRes)
        class Cycle(val key: XMLPrefsSave, nameRes: Int, val options: List<Pair<String, Int>>) : Row(nameRes)
        class Toggle(val key: XMLPrefsSave, nameRes: Int) : Row(nameRes)
        class Action(nameRes: Int, val glyph: String, val run: (Activity) -> Unit) : Row(nameRes)
    }

    /**
     * A part of the home screen: the word after `edit`, its name, where it is drawn, and its controls.
     * Status lines carry their label and use the status-line popup (colour, size, align, move, format, hide).
     */
    class Part(val id: String, val nameRes: Int, val label: UIManager.Label? = null, val viewId: Int = 0,
               val query: String = id, val rows: List<Row> = emptyList(), val outlined: Boolean = true,
               /** Whether it gets a ✎ name on the home screen; the rest live in the edge drawer (and `edit <name>`). */
               val tagged: Boolean = true)

    private val lines = listOf(
        Part("clock", R.string.home_edit_line_time, UIManager.Label.time),
        Part("battery", R.string.home_edit_line_battery, UIManager.Label.battery),
        Part("memory", R.string.home_edit_line_ram, UIManager.Label.ram),
        Part("storage", R.string.home_edit_line_storage, UIManager.Label.storage),
        Part("network", R.string.home_edit_line_network, UIManager.Label.network),
        Part("notes", R.string.home_edit_line_notes, UIManager.Label.notes),
        Part("weather", R.string.home_edit_line_weather, UIManager.Label.weather),
        Part("unlocks", R.string.home_edit_line_unlock, UIManager.Label.unlock),
        Part("device", R.string.home_edit_line_device, UIManager.Label.device),
        Part("ascii", R.string.home_edit_line_ascii, UIManager.Label.ascii))

    private val classic: List<Part> = listOf(Part("status", R.string.home_edit_part_status, tagged = false)) + lines + listOf(
        Part("output", R.string.home_edit_part_output, viewId = R.id.terminal_tray_container, rows = listOf(
            Row.Colour(Theme.output_text_color),
            Row.Number(Ui.input_output_size, R.string.home_edit_text_size, 8, 30),
            Row.Cycle(Behavior.output_tray_mode, R.string.home_edit_tray, listOf("auto" to R.string.home_edit_tray_auto,
                "native" to R.string.home_edit_tray_native, "toggled" to R.string.home_edit_tray_toggled)))),
        Part("input", R.string.home_edit_part_input, viewId = R.id.input_group, rows = listOf(
            Row.Colour(Theme.input_text_color),
            Row.Colour(Theme.cursor_color, R.string.home_edit_cursor),
            Row.Number(Ui.input_output_size, R.string.home_edit_text_size, 8, 30))),
        Part("toolbar", R.string.home_edit_part_toolbar, viewId = R.id.tools_view, rows = listOf(
            Row.Colour(Theme.toolbar_icon_color))),
        Part("chips", R.string.home_edit_part_chips, viewId = R.id.suggestions_container, query = "suggestions", rows = listOf(
            Row.Colour(Suggestions.default_text_color),
            Row.Number(Suggestions.suggestions_size, R.string.home_edit_text_size, 8, 30),
            Row.Toggle(Suggestions.transparent_suggestions, R.string.home_edit_transparent))),
        Part("dock", R.string.home_edit_part_dock, viewId = R.id.module_dock, query = "module dock", tagged = false, rows = listOf(
            Row.Toggle(Behavior.show_module_dock, R.string.home_edit_show))),
        Part("wallpaper", R.string.home_edit_part_wallpaper, outlined = false, tagged = false, rows = listOf(
            Row.Cycle(Theme.wallpaper_overlay_color, R.string.home_edit_overlay, listOf("#00000000" to R.string.home_edit_overlay_none,
                "#40000000" to R.string.home_edit_overlay_light, "#80000000" to R.string.home_edit_overlay_medium, "#C0000000" to R.string.home_edit_overlay_dark)),
            Row.Toggle(Ui.system_wallpaper, R.string.home_edit_system_wallpaper),
            Row.Action(R.string.home_edit_retui_wallpaper, "▣") { it.startActivity(android.content.Intent(it, ohi.andre.consolelauncher.wallpaper.RetuiWallpaperActivity::class.java)) })))

    /** The parts the current mode can edit; empty where `edit` isn't available yet. */
    fun parts(): List<Part> = if (LauncherMode.current() == LauncherMode.CLASSIC) classic else emptyList()

    fun part(word: String): Part? = parts().firstOrNull { it.id.equals(word, ignoreCase = true) }

    fun isVisible(part: Part): Boolean = when {
        part.label != null -> LauncherSettings.getBoolean(StatusPresentation.descriptors[part.label.ordinal].visible)
        else -> true
    }

    /** Where a part is drawn right now, or null when it isn't on screen. */
    fun view(part: Part): View? {
        val ui = LauncherActivity.instance?.uiManager ?: return null
        val root = LauncherActivity.instance?.window?.decorView ?: return null
        return when {
            part.id == "status" -> ui.statusPaneView()
            part.label != null -> ui.statusLineView(part.label)
            part.viewId != 0 -> root.findViewById<View>(part.viewId)?.takeIf { it.isShown && it.width > 0 && it.height > 0 }
            else -> null
        }
    }

    // ── the edit layer ────────────────────────────────────────────────────

    private var overlay: FrameLayout? = null
    private var outlines: Outlines? = null
    private var activity: Activity? = null
    private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null

    fun isOn() = overlay != null

    fun enter(activity: Activity): Boolean {
        if (parts().isEmpty()) return false
        if (isOn()) { refresh(); return true }
        this.activity = activity
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        val layer = FrameLayout(activity).apply { isClickable = false; isFocusable = false; elevation = Tuils.dpToPx(activity, 8).toFloat() }
        content.addView(layer, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        overlay = layer
        val listener = ViewTreeObserver.OnGlobalLayoutListener { layer.post { place() } }
        content.viewTreeObserver.addOnGlobalLayoutListener(listener)
        layoutListener = listener
        // The edge sidebar takes touches along the screen edge; it steps aside until editing is done.
        ohi.andre.consolelauncher.sidebar.EdgeSidebarService.stop(activity)
        refresh()
        return true
    }

    fun exit() {
        HomeEditPopup.dismiss()
        drawerOpen = false
        val layer = overlay ?: return
        overlay = null
        outlines = null
        (layer.parent as? ViewGroup)?.let { parent ->
            layoutListener?.let { parent.viewTreeObserver.removeOnGlobalLayoutListener(it) }
            parent.removeView(layer)
        }
        layoutListener = null
        activity?.let { ohi.andre.consolelauncher.sidebar.EdgeSidebar.sync(it) }
    }

    /** After the home screen rebuilt itself, put the outlines on the new views. */
    fun reattach() {
        if (!isOn()) return
        if (parts().isEmpty()) { exit(); return }
        val layer = overlay
        val act = LauncherActivity.instance ?: activity
        // A rebuild can replace the screen's content and take the edit layer with it; put a new one on.
        if (layer == null || !layer.isAttachedToWindow || act == null || act !== activity) {
            val keepDrawer = drawerOpen
            detach()
            if (act != null && enter(act)) { drawerOpen = keepDrawer; refresh() }
            return
        }
        refresh()
    }

    /** Removes the layer without ending edit mode's state (the sidebar stays stopped). */
    private fun detach() {
        val layer = overlay ?: return
        overlay = null
        outlines = null
        (layer.parent as? ViewGroup)?.let { parent ->
            layoutListener?.let { parent.viewTreeObserver.removeOnGlobalLayoutListener(it) }
            parent.removeView(layer)
        }
        layoutListener = null
    }

    /** Text running down the screen edge, top to bottom, on a filled strip with a line on its inner side. */
    private class EdgeLabel(context: Context, val text: String, val ink: Int, val fill: Int, val line: Int, val font: android.graphics.Typeface) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; typeface = font; textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, context.resources.displayMetrics)
        }
        private val stroke = Paint().apply { color = line; strokeWidth = Tuils.dpToPx(context, 1).toFloat().coerceAtLeast(2f) }
        init { contentDescription = text }
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(fill)
            if (line != fill) canvas.drawLine(width - stroke.strokeWidth / 2, 0f, width - stroke.strokeWidth / 2, height.toFloat(), stroke)
            canvas.save()
            // Reads top to bottom, the letters' feet towards the screen edge.
            canvas.rotate(90f)
            val textWidth = paint.measureText(text)
            val x = (height - textWidth) / 2f
            val y = -(width + paint.descent() + paint.ascent()) / 2f
            canvas.drawText(text, x, y, paint)
            canvas.restore()
        }
    }

    private class Outlines(context: Context, val color: Int) : View(context) {
        val rects = ArrayList<RectF>()
        var last: List<RectF> = emptyList()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = Tuils.dpToPx(context, 1).toFloat().coerceAtLeast(2f)
            this.color = this@Outlines.color
            val d = Tuils.dpToPx(context, 5).toFloat()
            pathEffect = DashPathEffect(floatArrayOf(d, d * .7f), 0f)
        }
        override fun onDraw(canvas: Canvas) { rects.forEach { canvas.drawRect(it, paint) } }
    }

    private fun refresh() {
        val layer = overlay ?: return
        val act = activity ?: return
        layer.removeAllViews()
        val appearance = HomeAppearance.saved()
        val ink = appearance.color(Theme.output_text_color)
        val accent = appearance.color(Theme.accent_color)
        val bg = appearance.color(Theme.output_background_color) or (0xFF shl 24)
        val font = appearance.font(act)
        val drawn = Outlines(act, accent)
        outlines = drawn
        layer.addView(drawn, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        fun tag(text: String, description: String, solid: Boolean = false, onTap: () -> Unit) = TextView(act).apply {
            this.text = text; typeface = font; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(if (solid) bg else accent)
            gravity = Gravity.CENTER
            val p = Tuils.dpToPx(act, 5)
            setPadding(p, p / 2, p, p / 2)
            minHeight = Tuils.dpToPx(act, 32)
            // The tag sits in the outline like a panel title: the background cuts the dashed line behind it.
            background = GradientDrawable().apply { setColor(if (solid) accent else bg) }
            contentDescription = description
            setOnClickListener { onTap() }
        }
        // A long banner down the left edge, out of the way of the home screen's own content.
        val strip = Tuils.dpToPx(act, 28)
        layer.addView(EdgeLabel(act, act.getString(R.string.home_edit_mode_header), ink, bg, accent, font).apply {
            tag = "header"
            // Tap to open or close the drawer. No swipe: the edge belongs to Android's back gesture.
            setOnClickListener { setDrawer(!drawerOpen) }
        }, FrameLayout.LayoutParams(strip, ViewGroup.LayoutParams.MATCH_PARENT))
        layer.addView(buildDrawer(act).apply { tag = "drawer" },
            FrameLayout.LayoutParams(min(Tuils.dpToPx(act, 320), (act.resources.displayMetrics.widthPixels * .82f).toInt()), ViewGroup.LayoutParams.MATCH_PARENT))
        layer.addView(EdgeLabel(act, act.getString(R.string.home_edit_done), bg, accent, accent, font).apply {
            tag = "done"; isClickable = true; setOnClickListener { exit() }
        }, FrameLayout.LayoutParams(strip, Tuils.dpToPx(act, 72)))
        for (part in parts().filter { it.tagged }) {
            val name = act.getString(part.nameRes)
            layer.addView(tag("✎ $name", name) { open(part) }.apply { setTag(part.id) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        layer.post { place() }
    }

    /** Outlines each part and sets its tag into the top-right of the outline (the status pane's into the bottom-left). */
    private fun place() {
        val layer = overlay ?: return
        val drawn = outlines ?: return
        val origin = IntArray(2).also { layer.getLocationInWindow(it) }
        val inset = layer.rootWindowInsets?.systemWindowInsetTop ?: 0
        val gap = Tuils.dpToPx(layer.context, 3).toFloat()
        val margin = Tuils.dpToPx(layer.context, 4)
        val strip = Tuils.dpToPx(layer.context, 28)
        val bottomInset = layer.rootWindowInsets?.systemWindowInsetBottom ?: 0
        val left = (strip + margin).toFloat()
        val headerBottom = inset
        drawn.rects.clear()
        for (i in 0 until layer.childCount) {
            val child = layer.getChildAt(i)
            when (val tag = child.tag as? String) {
                null -> continue
                "header" -> {
                    child.translationY = inset.toFloat()
                    // Only when it changes: setting layout params asks for another layout pass.
                    val wanted = layer.height - inset - bottomInset
                    if (child.layoutParams.height != wanted) child.layoutParams = child.layoutParams.apply { height = wanted }
                }
                "done" -> child.translationY = inset.toFloat()
                "drawer" -> {
                    child.translationY = inset.toFloat()
                    val wanted = layer.height - inset - bottomInset
                    if (child.layoutParams.height != wanted) child.layoutParams = child.layoutParams.apply { height = wanted }
                    if (!drawerMoving) child.translationX = if (drawerOpen) strip.toFloat() else -child.width.toFloat() - strip
                    child.visibility = if (drawerOpen || drawerMoving) View.VISIBLE else View.INVISIBLE
                }
                "wallpaper" -> {
                    child.visibility = View.VISIBLE
                    child.translationX = left
                    child.translationY = (headerBottom + margin).toFloat()
                }
                else -> {
                    val part = classic.firstOrNull { it.id == tag }
                    val target = part?.let { view(it) }
                    if (part == null || target == null || !isVisible(part)) { child.visibility = View.GONE; continue }
                    child.visibility = View.VISIBLE
                    val at = IntArray(2).also { target.getLocationInWindow(it) }
                    val r = RectF((at[0] - origin[0]).toFloat() + gap, (at[1] - origin[1]).toFloat() + gap,
                        (at[0] - origin[0] + target.width).toFloat() - gap, (at[1] - origin[1] + target.height).toFloat() - gap)
                    if (part.outlined) drawn.rects.add(r)
                    val x = if (tag == "status") r.left + Tuils.dpToPx(layer.context, 10) else r.right - child.width - Tuils.dpToPx(layer.context, 10)
                    val y = (if (tag == "status") r.bottom else r.top) - child.height / 2f
                    child.translationX = x.coerceIn(left, max(left, (layer.width - child.width - margin).toFloat()))
                    child.translationY = max(y, headerBottom.toFloat())
                }
            }
        }
        if (drawn.rects != drawn.last) { drawn.last = ArrayList(drawn.rects.map { RectF(it) }); drawn.invalidate() }
    }

    // ── the edge drawer: what is on the home screen ─────────────────────

    private var drawerOpen = false
    private var drawerMoving = false

    private fun setDrawer(open: Boolean) {
        val layer = overlay ?: return
        val drawer = (0 until layer.childCount).map { layer.getChildAt(it) }.firstOrNull { it.tag == "drawer" } ?: return
        HomeEditPopup.dismiss()
        drawerOpen = open
        drawerMoving = true
        drawer.visibility = View.VISIBLE
        val strip = Tuils.dpToPx(layer.context, 28).toFloat()
        drawer.animate().translationX(if (open) strip else -drawer.width - strip).setDuration(160)
            .withEndAction { drawerMoving = false; place() }.start()
    }

    /** Rebuilds the drawer in place, keeping it open (after a change, or a home rebuild). */
    private fun refreshDrawer() {
        val layer = overlay ?: return
        val act = activity ?: return
        val old = (0 until layer.childCount).map { layer.getChildAt(it) }.firstOrNull { it.tag == "drawer" } ?: return
        val index = layer.indexOfChild(old)
        val params = old.layoutParams
        val scroll = ((old as? android.widget.ScrollView)?.scrollY) ?: 0
        layer.removeView(old)
        val fresh = buildDrawer(act).apply { tag = "drawer"; translationX = old.translationX; translationY = old.translationY; visibility = old.visibility }
        layer.addView(fresh, index, params)
        fresh.post { fresh.scrollTo(0, scroll) }
    }

    private fun set(values: Map<XMLPrefsSave, String?>) {
        val act = activity ?: return
        LauncherSettings.applyChanges(act, values)
        // Look-only changes don't rebuild the home screen, so refresh the drawer ourselves.
        act.window.decorView.postDelayed({ refreshDrawer() }, 250)
    }

    /** Folded drawer sections, by title; kept while the launcher runs. */
    private val folded = HashSet<Int>()

    private fun buildDrawer(act: Activity): View {
        val k = HomeEditPopup.Kit(act)
        val panel = k.panel().apply { minimumWidth = 0 }
        val rowWidth = Tuils.dpToPx(act, 240)
        fun toggleButton(name: String, key: XMLPrefsSave): TextView {
            val on = LauncherSettings.getBoolean(key)
            return k.button((if (on) "■ " else "□ ") + name) { set(mapOf(key to (!on).toString())) }
                .apply { setTextColor(if (on) k.ink else k.dim); gravity = Gravity.START or Gravity.CENTER_VERTICAL; minWidth = rowWidth }
        }
        /** A section whose header folds it: ▾ open, ▸ folded. Returns the body to fill. */
        fun section(name: Int): android.widget.LinearLayout {
            val body = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL }
            val header = k.text("", k.accent, bold = true).apply {
                setPadding(0, Tuils.dpToPx(act, 12), 0, Tuils.dpToPx(act, 4))
                minHeight = Tuils.dpToPx(act, 40)
                gravity = Gravity.CENTER_VERTICAL
                fun draw() { text = (if (name in folded) "▸ " else "▾ ") + act.getString(name) }
                draw()
                body.visibility = if (name in folded) View.GONE else View.VISIBLE
                setOnClickListener {
                    if (!folded.add(name)) folded.remove(name)
                    body.visibility = if (name in folded) View.GONE else View.VISIBLE
                    draw()
                }
            }
            panel.addView(header)
            panel.addView(body)
            return body
        }
        panel.addView(k.line(k.text("✎ " + act.getString(R.string.home_edit_drawer_title), k.accent, bold = true),
            k.button("‹", act.getString(R.string.home_edit_close)) { setDrawer(false) }))
        panel.addView(k.text(act.getString(R.string.home_edit_drawer_hint), k.dim))

        // Status lines in their order on the home screen; drag ≡ to move one.
        val status = section(R.string.home_edit_drawer_status)
        status.addView(k.text(act.getString(R.string.home_edit_drag_hint), k.dim))
        val list = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val ordered = parts().filter { it.label != null }.sortedBy { indexOf(it) }
        for (part in ordered) {
            val row = android.widget.LinearLayout(act).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Tuils.dpToPx(act, 3), 0, Tuils.dpToPx(act, 3))
                tag = part
            }
            row.addView(toggleButton(act.getString(part.nameRes), StatusPresentation.descriptors[part.label!!.ordinal].visible))
            row.addView(k.text("  ≡  ", k.accent, bold = true).apply {
                minWidth = Tuils.dpToPx(act, 48); minHeight = Tuils.dpToPx(act, 44); gravity = Gravity.CENTER
                contentDescription = act.getString(R.string.home_edit_drag, act.getString(part.nameRes))
                setOnTouchListener(DragHandle(list, row))
            })
            list.addView(row)
        }
        status.addView(list)
        status.addView(k.line(toggleButton(act.getString(R.string.home_edit_unified), ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption.unified_status_border)))

        val home = section(R.string.home_edit_drawer_home)
        home.addView(k.line(toggleButton(act.getString(R.string.home_edit_part_toolbar), Toolbar.show_toolbar)))
        home.addView(k.line(toggleButton(act.getString(R.string.home_edit_part_chips), Suggestions.show_suggestions)))
        home.addView(k.line(toggleButton(act.getString(R.string.home_edit_part_dock), Behavior.show_module_dock)))
        val tray = LauncherSettings.get(Behavior.output_tray_mode).orEmpty()
        home.addView(k.text(act.getString(R.string.home_edit_part_output) + " " + act.getString(R.string.home_edit_tray)).apply { setPadding(0, Tuils.dpToPx(act, 6), 0, 0) })
        home.addView(k.line(*listOf("auto" to R.string.home_edit_tray_auto, "native" to R.string.home_edit_tray_native, "toggled" to R.string.home_edit_tray_toggled).map { (v, s) ->
            k.button(act.getString(s)) { set(mapOf(Behavior.output_tray_mode to v)) }.apply { setTextColor(if (v.equals(tray, true)) k.ink else k.dim) }
        }.toTypedArray()))

        val wall = section(R.string.home_edit_part_wallpaper)
        val dim = LauncherSettings.raw(Theme.wallpaper_overlay_color).orEmpty()
        wall.addView(k.text(act.getString(R.string.home_edit_overlay)))
        wall.addView(k.line(*listOf("#00000000" to R.string.home_edit_overlay_none, "#40000000" to R.string.home_edit_overlay_light,
            "#80000000" to R.string.home_edit_overlay_medium, "#C0000000" to R.string.home_edit_overlay_dark).map { (v, s) ->
            k.button(act.getString(s)) { set(mapOf(Theme.wallpaper_overlay_color to v)) }.apply { setTextColor(if (v.equals(dim, true)) k.ink else k.dim) }
        }.toTypedArray()))
        wall.addView(k.line(toggleButton(act.getString(R.string.home_edit_system_wallpaper), Ui.system_wallpaper)))
        wall.addView(k.line(k.button("▣ " + act.getString(R.string.home_edit_retui_wallpaper)) {
            act.startActivity(android.content.Intent(act, ohi.andre.consolelauncher.wallpaper.RetuiWallpaperActivity::class.java))
        }))

        panel.addView(k.line(
            k.button("✎ " + act.getString(R.string.home_edit_all_settings)) {
                act.startActivity(ohi.andre.consolelauncher.commands.tuixt.ThemerActivity.launchIntent(act, ohi.andre.consolelauncher.commands.tuixt.ThemerActivity.SECTION_HOME))
            },
            k.button(act.getString(R.string.home_edit_done)) { exit() }).apply { setPadding(0, Tuils.dpToPx(act, 14), 0, Tuils.dpToPx(act, 8)) })
        return android.widget.ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            addView(panel, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            background = panel.background; panel.background = null
            elevation = Tuils.dpToPx(act, 10).toFloat()
        }
    }

    private fun indexOf(part: Part): java.math.BigDecimal =
        LauncherSettings.get(ohi.andre.consolelauncher.managers.settings.StatusRowResolver.settings[part.label!!.ordinal])
            ?.toBigDecimalOrNull() ?: java.math.BigDecimal.TEN

    /**
     * Drags a status line row inside the drawer list; the others slide aside to show where it lands.
     * On release the new order is written as status indexes: lines that shared a row keep sharing it.
     */
    private class DragHandle(val list: ViewGroup, val row: View) : View.OnTouchListener {
        private var startY = 0f
        private var from = 0
        private var to = 0
        override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
            val h = row.height.toFloat().coerceAtLeast(1f)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    startY = e.rawY; from = list.indexOfChild(row); to = from
                    row.elevation = Tuils.dpToPx(v.context, 6).toFloat()
                    row.alpha = .9f
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - startY
                    row.translationY = dy
                    val target = (from + Math.round(dy / h)).coerceIn(0, list.childCount - 1)
                    if (target != to) {
                        to = target
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        for (i in 0 until list.childCount) {
                            val other = list.getChildAt(i)
                            if (other === row) continue
                            val shift = when {
                                i in (from + 1)..to -> -h
                                i in to until from -> h
                                else -> 0f
                            }
                            other.animate().translationY(shift).setDuration(90).start()
                        }
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    for (i in 0 until list.childCount) list.getChildAt(i).apply { animate().cancel(); translationY = 0f }
                    row.elevation = 0f; row.alpha = 1f
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP && to != from) {
                        val order = (0 until list.childCount).map { list.getChildAt(it).tag as Part }.toMutableList()
                        order.add(to, order.removeAt(from))
                        list.removeView(row); list.addView(row, to)
                        saveOrder(order)
                    }
                }
            }
            return true
        }
    }

    /** Writes the status order: one row each, except lines that shared a row before keep sharing it. */
    private fun saveOrder(order: List<Part>) {
        val values = LinkedHashMap<XMLPrefsSave, String?>()
        var row = 0
        var previousWhole: Int? = null
        for (part in order) {
            val current = indexOf(part)
            val whole = current.toInt()
            if (whole != previousWhole) row++
            val fraction = current.subtract(java.math.BigDecimal(whole))
            val value = java.math.BigDecimal(row).add(if (whole == previousWhole) fraction else java.math.BigDecimal.ZERO)
            values[ohi.andre.consolelauncher.managers.settings.StatusRowResolver.settings[part.label!!.ordinal]] = value.stripTrailingZeros().toPlainString()
            previousWhole = whole
        }
        set(values)
    }

    /** Opens a part's popup on the home screen; a hidden status line is shown first so there is something to edit. */
    fun open(part: Part): Boolean {
        val act = activity ?: LauncherActivity.instance ?: return false
        if (part.label != null && !isVisible(part)) {
            LauncherSettings.applyChanges(act, mapOf(StatusPresentation.descriptors[part.label.ordinal].visible to "true"))
            act.window.decorView.postDelayed({ open(part) }, 450)
            return true
        }
        val anchor = view(part) ?: act.findViewById<View>(R.id.input_group) ?: return false
        when {
            part.id == "status" -> HomeEditPopup.showPane(act, anchor)
            part.label != null -> HomeEditPopup.show(act, anchor, part.label)
            else -> HomeEditPopup.showPart(act, anchor, part)
        }
        return true
    }
}
