package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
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

    // ── the settings frame ────────────────────────────────────────────────
    //
    // The home screen itself is the preview: it is scaled down, live, into a box at the top, the chosen part is lit
    // and the rest dimmed, and the settings pane sits underneath. Taps in the box pick a part; nothing on the home
    // screen runs while the frame is up.

    private var overlay: Frame? = null
    private var activity: Activity? = null
    private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private var selected: Part? = null
    /** The home view scaled into the preview, and the scale it was given. */
    private var scaledRoot: View? = null

    fun isOn() = overlay != null

    fun enter(activity: Activity, part: Part? = null): Boolean {
        if (parts().isEmpty()) return false
        if (part != null) selected = part
        if (isOn()) { refresh(); return true }
        this.activity = activity
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        val frame = Frame(activity)
        content.addView(frame, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        overlay = frame
        val listener = ViewTreeObserver.OnGlobalLayoutListener { frame.post { place() } }
        content.viewTreeObserver.addOnGlobalLayoutListener(listener)
        layoutListener = listener
        // The edge sidebar takes touches along the screen edge, and the keyboard would cover the pane.
        ohi.andre.consolelauncher.sidebar.EdgeSidebarService.stop(activity)
        hideKeyboard(activity)
        refresh()
        return true
    }

    fun exit() {
        HomeEditPopup.dismiss()
        detach()
        selected = null
        activity?.let { ohi.andre.consolelauncher.sidebar.EdgeSidebar.sync(it) }
    }

    /** After the home screen rebuilt itself: scale the new home view and light the part again. */
    fun reattach() {
        if (!isOn()) return
        if (parts().isEmpty()) { exit(); return }
        val frame = overlay
        val act = LauncherActivity.instance ?: activity
        // A rebuild can replace the screen's content and take the frame with it; put a new one on.
        if (frame == null || !frame.isAttachedToWindow || act == null || act !== activity) {
            val keep = selected
            detach()
            if (act != null) enter(act, keep)
            return
        }
        refresh()
    }

    /** Takes the frame off and gives the home view back its full size. */
    private fun detach() {
        unscale()
        val frame = overlay ?: return
        overlay = null
        (frame.parent as? ViewGroup)?.let { parent ->
            layoutListener?.let { parent.viewTreeObserver.removeOnGlobalLayoutListener(it) }
            parent.removeView(frame)
        }
        layoutListener = null
    }

    private fun unscale() {
        scaledRoot?.apply { animate().cancel(); scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f }
        target = Float.NaN
        scaledRoot = null
    }

    private fun hideKeyboard(act: Activity) {
        val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager ?: return
        imm.hideSoftInputFromWindow(act.window.decorView.windowToken, 0)
        act.currentFocus?.clearFocus()
    }

    /** The home view under the frame: the content's own child, never the frame. */
    private fun homeRoot(): View? {
        val content = overlay?.parent as? ViewGroup ?: return null
        return (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { it !== overlay }
    }

    /** Where a part is drawn on screen now (after the scale), in the frame's coordinates. */
    private fun rectOf(part: Part): RectF? {
        val frame = overlay ?: return null
        val target = view(part) ?: return null
        if (!isVisible(part)) return null
        val scale = scaledRoot?.scaleX ?: 1f
        val origin = IntArray(2).also { frame.getLocationInWindow(it) }
        val at = IntArray(2).also { target.getLocationInWindow(it) }
        val left = (at[0] - origin[0]).toFloat()
        val top = (at[1] - origin[1]).toFloat()
        return RectF(left, top, left + target.width * scale, top + target.height * scale)
    }

    /** The part under a tap in the preview: the smallest one that holds it, so a line wins over its pane. */
    private fun partAt(x: Float, y: Float): Part? = parts()
        .filter { it.outlined || it.label != null }
        .mapNotNull { p -> rectOf(p)?.takeIf { it.contains(x, y) }?.let { p to it } }
        .minByOrNull { it.second.width() * it.second.height() }?.first

    private fun select(part: Part) {
        selected = part
        refresh()
    }

    private fun pathOf(part: Part): String = if (part.label != null) "home/status/${part.id}" else "home/${part.id}"

    /**
     * The frame drawn over the launcher: an opaque background with a window cut out for the preview, the preview's
     * box border, and a dim over the preview everywhere but the chosen part.
     */
    private class Frame(context: Context) : FrameLayout(context) {
        val hole = RectF()
        var lit: RectF? = null
        var bg = 0xFF000000.toInt()
        var line = 0xFF3A3452.toInt()
        private val fill = Paint()
        private val dim = Paint().apply { color = 0x8C000000.toInt() }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val path = android.graphics.Path().apply { fillType = android.graphics.Path.FillType.EVEN_ODD }

        init {
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            stroke.strokeWidth = Tuils.dpToPx(context, 1).toFloat().coerceAtLeast(2f)
        }

        override fun onDraw(canvas: Canvas) {
            fill.color = bg
            path.reset()
            path.addRect(0f, 0f, width.toFloat(), height.toFloat(), android.graphics.Path.Direction.CW)
            path.addRect(hole, android.graphics.Path.Direction.CW)
            canvas.drawPath(path, fill)
            val l = lit
            if (l != null) {
                // Dim the preview around the lit part.
                path.reset()
                path.addRect(hole, android.graphics.Path.Direction.CW)
                path.addRect(RectF(l).apply { intersect(hole) }, android.graphics.Path.Direction.CW)
                canvas.drawPath(path, dim)
            }
            stroke.color = line
            canvas.drawRect(hole, stroke)
            if (l != null) { stroke.color = accent; canvas.drawRect(l, stroke) }
        }

        var accent = 0xFFA99BF0.toInt()

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP && hole.contains(e.x, e.y)) {
                partAt(e.x, e.y)?.let { select(it) }
            }
            return true
        }
    }

    private fun refresh() {
        val frame = overlay ?: return
        val act = activity ?: return
        frame.removeAllViews()
        val k = HomeEditPopup.Kit(act)
        val appearance = k.appearance
        frame.bg = appearance.color(Theme.output_background_color) or (0xFF shl 24)
        frame.accent = k.accent
        frame.line = k.dim
        val part = selected?.takeIf { it in parts() && view(it) != null } ?: parts().firstOrNull { it.label != null && view(it) != null }
        selected = part

        // ┌─ settings ─ ~/home/status/battery ──────  [d]one
        val title = k.line(
            k.text("┌─ ", k.dim),
            k.text(act.getString(R.string.home_edit_frame_title), k.ink, bold = true),
            k.text(" ─ ~/" + (part?.let { pathOf(it) } ?: "home") + " ─────────────────", k.dim).apply { maxLines = 1; ellipsize = null },
        ).apply { tag = "title"; setPadding(Tuils.dpToPx(act, 14), 0, Tuils.dpToPx(act, 14), 0) }
        frame.addView(title, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        frame.addView(k.button("[d]one", act.getString(R.string.home_edit_done)) { exit() }.apply {
            tag = "done"
            setTextColor(frame.bg)
            background = GradientDrawable().apply { setColor(k.accent) }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END))

        // The pane: the parts, ls-style, then (for now) what the drawer held.
        val pane = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL; tag = "pane" }
        val names = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        for (p in parts().filter { it.label != null || it.tagged }) {
            val on = p === part
            names.addView(k.text(if (on) "[${p.id}]" else " ${p.id} ", if (on) k.ink else k.dim, bold = on).apply {
                minHeight = Tuils.dpToPx(act, 36); gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, Tuils.dpToPx(act, 4), 0)
                contentDescription = act.getString(p.nameRes)
                setOnClickListener { select(p) }
            })
        }
        pane.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(names) })
        pane.addView(buildDrawer(act).apply { tag = "drawer" }, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // $ edit battery▌ — the command that does what was just picked.
        pane.addView(k.text("$ edit " + (part?.id ?: ""), k.ink).apply {
            setPadding(Tuils.dpToPx(act, 4), Tuils.dpToPx(act, 8), 0, Tuils.dpToPx(act, 8))
        })
        frame.addView(pane, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        frame.post { place() }
    }

    /**
     * Lays the frame out: title under the status bar, the pane over the bottom half, and the home view scaled into
     * the box between them, centred. Only what changed is set, so the layout listener does not loop.
     */
    private fun place() {
        val frame = overlay ?: return
        val root = homeRoot() ?: return
        if (frame.width == 0 || root.width == 0) return
        val insets = frame.rootWindowInsets
        val top = insets?.systemWindowInsetTop ?: 0
        val bottom = insets?.systemWindowInsetBottom ?: 0
        val margin = Tuils.dpToPx(frame.context, 14).toFloat()
        val titleH = Tuils.dpToPx(frame.context, 48)
        val paneH = (frame.height * 0.50f).toInt()
        for (i in 0 until frame.childCount) {
            val child = frame.getChildAt(i)
            when (child.tag) {
                "title" -> child.translationY = (top + (titleH - child.height) / 2).toFloat()
                "done" -> { child.translationY = (top + (titleH - child.height) / 2).toFloat(); child.translationX = -margin }
                "pane" -> {
                    if (child.layoutParams.height != paneH - bottom) child.layoutParams = child.layoutParams.apply { height = paneH - bottom }
                    child.translationY = (frame.height - paneH).toFloat()
                    child.setPadding(margin.toInt(), 0, margin.toInt(), 0)
                }
            }
        }
        frame.hole.set(margin, (top + titleH).toFloat(), frame.width - margin, (frame.height - paneH).toFloat() - margin / 2)
        // The home fills the box's width; it is taller than the box, so it slides to keep the chosen part in view
        // (the frame covers what falls outside the box).
        val scale = frame.hole.width() / root.width
        if (scaledRoot !== root) { unscale(); scaledRoot = root; target = Float.NaN }
        root.pivotX = 0f; root.pivotY = 0f
        if (root.scaleX != scale) { root.scaleX = scale; root.scaleY = scale }
        if (root.translationX != frame.hole.left) root.translationX = frame.hole.left
        val ty = previewOffset(root, scale, frame.hole)
        if (ty != target) {
            val first = target.isNaN()
            target = ty
            root.animate().cancel()
            if (first) root.translationY = ty
            else root.animate().translationY(ty).setDuration(180)
                .setUpdateListener { overlay?.let { f -> f.lit = selected?.let { rectOf(it) }; f.invalidate() } }.start()
        }
        frame.lit = selected?.let { rectOf(it) }
        frame.invalidate()
    }

    /** Where the scaled home sits so the chosen part is centred in the box, without leaving empty space above or below. */
    private fun previewOffset(root: View, scale: Float, hole: RectF): Float {
        val shown = root.height * scale
        if (shown <= hole.height()) return hole.top + (hole.height() - shown) / 2f
        val part = selected?.let { view(it) }
        val centre = if (part != null && part.isAttachedToWindow) {
            val r = android.graphics.Rect(0, 0, part.width, part.height)
            (root as? ViewGroup)?.offsetDescendantRectToMyCoords(part, r)
            r.exactCenterY() * scale
        } else 0f
        return (hole.centerY() - centre).coerceIn(hole.bottom - shown, hole.top)
    }

    /** The offset the home is sliding to; NaN until the first placement, which jumps instead of sliding. */
    private var target = Float.NaN

    private fun refreshDrawer() = refresh()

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
            // It sits in the settings pane, which has the frame's own background.
            panel.background = null
            panel.setPadding(0, 0, 0, 0)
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

    /** Opens the frame on a part; a hidden status line is shown first so there is something to light up. */
    fun open(part: Part): Boolean {
        val act = activity ?: LauncherActivity.instance ?: return false
        if (part.label != null && !isVisible(part)) {
            LauncherSettings.applyChanges(act, mapOf(StatusPresentation.descriptors[part.label.ordinal].visible to "true"))
            act.window.decorView.postDelayed({ open(part) }, 450)
            return true
        }
        return enter(act, part)
    }
}
