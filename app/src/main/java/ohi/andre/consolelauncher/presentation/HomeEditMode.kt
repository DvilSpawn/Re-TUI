package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.UIManager
import ohi.andre.consolelauncher.managers.settings.LauncherMode
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Suggestions
import ohi.andre.consolelauncher.managers.xml.options.Theme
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
               val tagged: Boolean = true,
               /** The page section it opens, when not worked out from the id; and the setting to open there. */
               val path: String? = null, val row: String? = null,
               /** Finds it in the launcher's views, for parts a mode builds in code rather than by id. */
               val find: ((View) -> View?)? = null,
               /** The mode's whole home: a tap nothing else claims opens its section, and it is never lit. */
               val backdrop: Boolean = false)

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
        Part("output", R.string.home_edit_part_output, viewId = R.id.terminal_container, rows = listOf(
            Row.Colour(Theme.output_text_color),
            Row.Number(Ui.input_output_size, R.string.home_edit_text_size, 8, 30),
            Row.Cycle(Behavior.output_tray_mode, R.string.home_edit_tray, listOf(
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

    // The search bar layout Search, Terminal and Dot share: the bar and the clock tab beside it. The tab's colour and
    // border sit with the home's own section; its format is fixed.
    private val searchBar = Part("search", R.string.home_edit_part_search, path = "home/input", find = { uncovered(it, it.findViewById(R.id.input_group)) })
    private fun clockTab(path: String) = Part("clock", R.string.home_edit_line_time, path = path, row = "time_text_color",
        find = { uncovered(it, it.findViewById(R.id.search_mode_clock_tab)) })
    private val clockTab = clockTab("home/search")

    /** The launcher layout itself, for a home whose empty space belongs to its section. */
    private fun launcherRoot(root: View): View? = root.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)

    // The results only show while searching; the empty space above the bar opens the search section (where the
    // preview holds sample results up), rather than lighting the whole screen.
    private val search: List<Part> = listOf(searchBar, clockTab,
        Part("results", R.string.home_edit_part_results, path = "home/search", backdrop = true, find = { launcherRoot(it) }))

    private val terminal: List<Part> = listOf(
        Part("terminal", R.string.home_edit_part_terminal, path = "home/terminal", backdrop = true, tagged = false,
            find = { descendant(it) { v -> v is ohi.andre.consolelauncher.managers.termux.TerminalHomeView } }),
        Part("fetch", R.string.home_edit_part_fetch, path = "home/terminal",
            find = { descendant(it) { v -> v is ohi.andre.consolelauncher.managers.modes.TerminalFetchView } }),
        searchBar, clockTab("home/terminal"))

    private val dot: List<Part> = listOf(
        Part("dot", R.string.home_edit_part_dot, path = "home/dot", backdrop = true, tagged = false, find = { dotView(it) }),
        searchBar, clockTab)

    private fun monoPart(root: View, piece: String) =
        (descendant(root) { it is ohi.andre.consolelauncher.mono.MonoHomeView } as? ohi.andre.consolelauncher.mono.MonoHomeView)?.editParts?.get(piece)

    private val mono: List<Part> = listOf(
        Part("mono", R.string.home_edit_part_mono, path = "home/mono", backdrop = true, tagged = false,
            find = { descendant(it) { v -> v is ohi.andre.consolelauncher.mono.MonoHomeView } }),
        Part("colours", R.string.home_edit_part_colours, path = "home/mono", row = "mono_preset", find = { monoPart(it, "mono") }),
        Part("panels", R.string.home_edit_part_panels, path = "home/mono", row = "mono_layout", find = { monoPart(it, "panels") }),
        Part("pages", R.string.home_edit_part_pages, path = "home/mono", row = "mono_layout_style", find = { monoPart(it, "pages") }))

    /** The parts the current mode can edit. */
    fun parts(): List<Part> = when (LauncherMode.current()) {
        LauncherMode.MONO -> mono
        LauncherMode.DOT -> dot
        LauncherMode.TERMINAL -> terminal
        LauncherMode.SEARCH -> search
        else -> classic
    }

    /** The first view under [root] that passes [test], breadth first. */
    private fun descendant(root: View, test: (View) -> Boolean): View? {
        val queue = ArrayDeque<View>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val v = queue.removeFirst()
            if (test(v)) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) queue.add(v.getChildAt(i))
        }
        return null
    }

    private fun dotView(root: View): View? = descendant(root) { it is ohi.andre.consolelauncher.wallpaper.pixel.DotHomeView }

    /** [view], unless Dot's black screen is drawn over it (the search layout stays underneath the dot). */
    private fun uncovered(root: View, view: View?): View? {
        view ?: return null
        val dot = dotView(root)?.takeIf { it.isShown && it.alpha > 0f && it.translationZ >= 0f } ?: return view
        fun box(v: View) = IntArray(2).also { v.getLocationInWindow(it) }.let { android.graphics.Rect(it[0], it[1], it[0] + v.width, it[1] + v.height) }
        return view.takeUnless { box(dot).contains(box(view)) }
    }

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
            part.find != null -> part.find.invoke(root)?.takeIf { it.isShown && it.width > 0 && it.height > 0 }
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

    /**
     * The page is still marked open but its frame belongs to a launcher screen Android has since replaced (a
     * wallpaper applied while a tool was in front recreates the launcher behind it): nothing shows, yet the page
     * counts as open, so the gear would only refresh the lost frame.
     */
    private fun stale(act: Activity) = overlay?.parent == null || activity !== act

    fun enter(activity: Activity, part: Part? = null): Boolean {
        if (part != null) { selected = part; SettingsPane.go(pathOf(part), part.row) }
        if (isOn()) { if (!stale(activity)) { refresh(); return true }; detach() }
        if (part == null && SettingsPane.path.isEmpty()) SettingsPane.go(firstPath())
        this.activity = activity
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        val frame = Frame(activity)
        content.addView(frame, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        overlay = frame
        val listener = ViewTreeObserver.OnGlobalLayoutListener { frame.post { place() } }
        content.viewTreeObserver.addOnGlobalLayoutListener(listener)
        layoutListener = listener
        // Scaled before the first frame is drawn, so the home never shows full size behind the page.
        frame.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                frame.viewTreeObserver.removeOnPreDrawListener(this)
                place()
                return false
            }
        })
        // The edge sidebar takes touches along the screen edge, and the keyboard would cover the pane.
        ohi.andre.consolelauncher.sidebar.EdgeSidebarService.stop(activity)
        hideKeyboard(activity)
        refresh()
        return true
    }

    fun exit() {
        // [d]one, Back or Home: what was typed in a box and not yet confirmed still counts.
        SettingsPane.saveTyped()
        HomeEditPopup.dismiss()
        manual = Float.NaN
        detach()
        selected = null
        SettingsPane.reset()
        activity?.let { ohi.andre.consolelauncher.sidebar.EdgeSidebar.sync(it) }
    }

    /** After the home screen rebuilt itself: scale the new home view and light the part again. */
    fun reattach() {
        if (!isOn()) return
        val frame = overlay
        val act = LauncherActivity.instance ?: activity
        // A rebuild can replace the screen's content and take the frame with it; put a new one on. The page keeps
        // its place, and the lit part is worked out again (a mode change brings other parts).
        if (frame == null || !frame.isAttachedToWindow || act == null || act !== activity) {
            detach()
            if (act != null) enter(act)
            return
        }
        refresh()
    }

    /** Takes the frame off and gives the home view back its full size. */
    private fun detach() {
        unscale()
        LauncherActivity.instance?.uiManager?.holdTrayForPreview(false)
        LauncherActivity.instance?.uiManager?.holdModulesForPreview(false)
        LauncherActivity.instance?.uiManager?.holdResultsForPreview(false)
        val frame = overlay ?: return
        overlay = null
        // A rebuild may already have taken the frame off; its listener still sits on the screen's content.
        val parent = frame.parent as? ViewGroup ?: activity?.findViewById(android.R.id.content)
        layoutListener?.let { parent?.viewTreeObserver?.removeOnGlobalLayoutListener(it) }
        (frame.parent as? ViewGroup)?.removeView(frame)
        layoutListener = null
    }

    private fun unscale() {
        (listOfNotNull(scaledRoot) + scaledBeside).forEach { it.apply { animate().cancel(); scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f } }
        target = Float.NaN
        scaledRoot = null
        scaledBeside = emptyList()
    }

    /** Home views beside the launcher layout (Dot's screen on a dual-screen phone), scaled along with it. */
    private var scaledBeside: List<View> = emptyList()

    private fun hideKeyboard(act: Activity) {
        val imm = act.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager ?: return
        imm.hideSoftInputFromWindow(act.window.decorView.windowToken, 0)
        act.currentFocus?.clearFocus()
    }

    /** The home view under the frame: the content's own child, never the frame. */
    private fun homeRoot(): View? = homeViews().firstOrNull()

    private fun homeViews(): List<View> {
        val content = overlay?.parent as? ViewGroup ?: return emptyList()
        return (0 until content.childCount).map { content.getChildAt(it) }.filter { it !== overlay }
    }

    /** Where a part is drawn on screen now (after the scale), in the frame's coordinates. */
    private fun rectOf(part: Part): RectF? {
        val frame = overlay ?: return null
        if (part.backdrop) return null
        val target = view(part) ?: return null
        if (!isVisible(part)) return null
        val scale = scaledRoot?.scaleX ?: 1f
        val origin = IntArray(2).also { frame.getLocationInWindow(it) }
        val at = IntArray(2).also { target.getLocationInWindow(it) }
        val left = (at[0] - origin[0]).toFloat()
        val top = (at[1] - origin[1]).toFloat()
        val rect = RectF(left, top, left + target.width * scale, top + target.height * scale)
        // Only what shows: a part scrolled out of its list is not outlined outside it. It is still the chosen part, so
        // an empty rect (the whole preview dimmed, nothing outlined) rather than none (nothing dimmed).
        val seen = android.graphics.Rect()
        val frameAt = android.graphics.Rect()
        if (!target.getGlobalVisibleRect(seen) || !frame.getGlobalVisibleRect(frameAt)) return RectF()
        seen.offset(-frameAt.left, -frameAt.top)
        return if (rect.intersect(RectF(seen))) rect else RectF()
    }

    /** Lights the chosen part: where it shows now, and its whole size, scrolled out or not. */
    private fun light(frame: Frame) {
        val part = selected
        frame.lit = part?.let { rectOf(it) }
        val scale = scaledRoot?.scaleX ?: 1f
        frame.whole = part?.let { view(it) }?.let { it.width * it.height * scale * scale } ?: 0f
    }

    /** The part under a tap in the preview: the smallest one that holds it, so a line wins over its pane. */
    private fun partAt(x: Float, y: Float): Part? = parts()
        .filter { !it.backdrop && (it.outlined || it.label != null) }
        .mapNotNull { p -> rectOf(p)?.takeIf { it.contains(x, y) }?.let { p to it } }
        .minByOrNull { it.second.width() * it.second.height() }?.first
        ?: parts().firstOrNull { it.backdrop && view(it) != null }

    private fun select(part: Part) = go(pathOf(part), part.row)

    /**
     * The part to light for the section shown: the one whose setting is open, else the section's own part, else the
     * mode's whole home (which is not lit).
     */
    private fun partFor(path: String): Part? {
        val here = parts().filter { pathOf(it) == path }
        val row = SettingsPane.openRow
        return here.firstOrNull { it.row != null && it.row == row && view(it) != null }
            ?: here.firstOrNull { it.row == null && !it.backdrop && view(it) != null }
            ?: here.firstOrNull { it.backdrop }
    }

    /** The part to light for the section shown, if it is on screen now. */
    private fun shownPart(): Part? = partFor(SettingsPane.path)?.takeIf { it.backdrop || view(it) != null }

    private fun pathOf(part: Part): String = when {
        part.path != null -> part.path
        part.label != null -> "home/status/${part.id}"
        part.id == "wallpaper" -> "wall"
        else -> "home/${part.id}"
    }

    /**
     * Where the page opens when nothing was asked for: the mode's own section, or in Classic the first status line
     * on screen, else the status section.
     */
    private fun firstPath(): String = ohi.andre.consolelauncher.managers.settings.SettingsMap.MODE_SECTION[LauncherMode.current()]
        ?: parts().firstOrNull { it.label != null && view(it) != null }?.let { pathOf(it) } ?: "home/status"

    private val RESULT_SECTIONS = setOf("home/search", "home/chips")

    /** The mode the page was last built in; a section left from another mode gives way to this one's. */
    private var builtFor: String? = null

    /** Shows the settings at [path]; on the home tab the matching part lights up in the preview. */
    fun go(path: String, openRow: String? = null) {
        SettingsPane.go(path, openRow)
        manual = Float.NaN
        selected = partFor(path)
        refresh()
    }

    /** Opens the settings page, from `settings` and the launcher's settings buttons; [tabOrPath] may name a tab or section. */
    fun openSettings(activity: Activity, tabOrPath: String? = null): Boolean {
        val want = tabOrPath?.trim().orEmpty()
        if (want.isNotEmpty()) {
            val target = SettingsPane.find(want)
            if (target != null) SettingsPane.go(target) else SettingsPane.search(want)
            selected = partFor(SettingsPane.path)
        }
        return enter(activity)
    }

    /** Set while a screen the page opened is in front (a picker, a tool), so the page is still there on return. */
    private var toolInFront = false

    /** Something of the page's own (a permission prompt) is about to cover the launcher: keep the page through it. */
    fun keepOpen() { toolInFront = isOn() }

    /** Opens [intent] from the page, keeping the page for when it closes. */
    fun startTool(act: Activity, intent: Intent) {
        toolInFront = isOn()
        try { act.startActivity(intent) } catch (e: Exception) {
            toolInFront = false
            android.widget.Toast.makeText(act, e.message ?: act.getString(R.string.output_error), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** The launcher went to the background: the page closes, unless one of its own tools is what came in front. */
    fun onLauncherPaused(changingConfigurations: Boolean = false) {
        // Android is recreating the launcher (a wallpaper change can recolour the system): keep the page, its place
        // and its undo, and open it again on the new screen.
        if (changingConfigurations && isOn()) { detach(); pending = SettingsPane.path; rebuilding = true; return }
        if (!toolInFront) exit()
    }

    /** The launcher is back in front; opens the page if something asked for it while the launcher was behind. */
    fun onLauncherResumed(act: Activity) {
        toolInFront = false
        // Kept through a tool, but the launcher was recreated meanwhile: put the page on the new screen.
        if (isOn() && !rebuilding && stale(act)) { detach(); enter(act) }
        // A preset was imported or downloaded from the page: back to the presets, where its apply sheet opens.
        if (SettingsPane.offer != null && isOn() && pending == null) act.window.decorView.post { go("look/presets") }
        val want = pending ?: return
        pending = null
        // Back from a rebuild: open now, so the new screen's first frame already has the page (no flash of the home).
        if (rebuilding) { rebuilding = false; openSettings(act, want.ifEmpty { null }); return }
        act.window.decorView.post { openSettings(act, want.ifEmpty { null }) }
    }

    /** Set while Android rebuilds the launcher with the page open. */
    private var rebuilding = false

    /** A section asked for from another screen, opened when the launcher comes back. */
    private var pending: String? = null

    /**
     * Opens the page at [tabOrPath] (a tab, a section path or a search) from anywhere: over the launcher when that is
     * [context], else by bringing the launcher to the front, which opens it on resume.
     */
    fun openSettingsFrom(context: Context, tabOrPath: String?): Boolean {
        val launcher = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is LauncherActivity }
        if (launcher != null) return openSettings(launcher as Activity, tabOrPath)
        pending = tabOrPath.orEmpty()
        context.startActivity(android.content.Intent(context, LauncherActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP))
        return true
    }

    /** Rebuilds the frame now, keeping the pane's scroll. */
    fun repaint() = refresh()

    /** Rebuilds after a change has had time to reach the home screen. */
    fun repaintSoon() { overlay?.let { f -> f.removeCallbacks(repaintLater); f.postDelayed(repaintLater, 250) } }

    private val repaintLater = Runnable { refresh() }

    /**
     * The frame drawn over the launcher: an opaque background with a window cut out for the preview, the preview's
     * box border, and a dim over the preview everywhere but the chosen part.
     */
    private class Frame(context: Context) : FrameLayout(context) {
        val hole = RectF()
        var lit: RectF? = null
        /** The lit part's whole area, also what is scrolled out of the box. */
        var whole = 0f
        /** The slider beside the box: how much of the home the box shows (0 hides it) and where, 0 top to 1 bottom. */
        var seen = 0f
        var at = 0f
        var sliding = false
        /** Seen at least once: until then nothing slides into place, it is put there. */
        var drawn = false
        var bg = 0xFF000000.toInt()
        var line = 0xFF3A3452.toInt()
        /** Shown in a short strip in place of the preview, on sections that do not change the home screen. */
        var note: String? = null
        var ink = 0xFFFFFFFF.toInt()
        var typeface: android.graphics.Typeface? = null
        private val words = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val fill = Paint()
        private val dim = Paint().apply { color = 0x8C000000.toInt() }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        /** Fills [outer] except [inner], as four strips: an even-odd path with a hole fills solid on some phones (Android 12, OnePlus). */
        private fun around(canvas: Canvas, outer: RectF, inner: RectF, paint: Paint) {
            if (inner.isEmpty) { canvas.drawRect(outer, paint); return }
            canvas.drawRect(outer.left, outer.top, outer.right, inner.top, paint)
            canvas.drawRect(outer.left, inner.bottom, outer.right, outer.bottom, paint)
            canvas.drawRect(outer.left, inner.top, inner.left, inner.bottom, paint)
            canvas.drawRect(inner.right, inner.top, outer.right, inner.bottom, paint)
        }

        init {
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            stroke.strokeWidth = Tuils.dpToPx(context, 1).toFloat().coerceAtLeast(2f)
        }

        override fun onDraw(canvas: Canvas) {
            drawn = true
            fill.color = bg
            note?.let { text ->
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
                stroke.color = line; canvas.drawRect(hole, stroke)
                words.color = ink; words.typeface = typeface; words.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
                val pad = Tuils.dpToPx(context, 12)
                val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, words, (hole.width() - 2 * pad).toInt().coerceAtLeast(1))
                    .setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
                canvas.save(); canvas.translate(hole.left + pad, hole.centerY() - layout.height / 2f); layout.draw(canvas); canvas.restore()
                return
            }
            around(canvas, RectF(0f, 0f, width.toFloat(), height.toFloat()), hole, fill)
            val l = lit
            // Dim the preview around the lit part.
            if (l != null) around(canvas, hole, RectF(l).apply { if (!intersect(hole)) setEmpty() }, dim)
            stroke.color = line
            canvas.drawRect(hole, stroke)
            // Only the part of it inside the box; none when it has slid out.
            val inBox = l?.let { RectF(it) }?.takeIf { it.intersect(hole) }
            if (inBox != null) {
                // Reverse video: the lit part's colours are inverted, the way a terminal marks a selection.
                // Inverting by the accent turns the dark background into the accent and the text dark.
                invert.color = accent or (0xFF shl 24)
                // Not while a colour is open: inverted, the part would not show the colour being picked.
                val colour = SettingsPane.openRow?.let { SettingsPane.setting(it) }?.type() == ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave.COLOR
                // Nor on a part that fills most of the box (Terminal's fetch): the whole preview would turn to the
                // accent. The outline and the dim around it mark it instead. Its whole size counts, so scrolling it
                // half out of the box does not switch the highlight on.
                val big = maxOf(whole, inBox.width() * inBox.height()) > 0.4f * hole.width() * hole.height()
                if (android.os.Build.VERSION.SDK_INT >= 29 && !colour && !big) canvas.drawRect(inBox, invert)
                // A part taller than the box is cut at its edge, outline too.
                stroke.color = accent; canvas.drawRect(inBox, stroke)
            }
            if (seen > 0f) {
                val x = hole.right + Tuils.dpToPx(context, 7)
                fill.color = line
                canvas.drawRect(x - 1f, hole.top, x + 1f, hole.bottom, fill)
                val h = (hole.height() * seen).coerceAtLeast(Tuils.dpToPx(context, 24).toFloat())
                val y = hole.top + (hole.height() - h) * at
                fill.color = accent
                canvas.drawRect(x - Tuils.dpToPx(context, 3), y, x + Tuils.dpToPx(context, 3), y + h, fill)
            }
        }

        /** Moves the slider's thumb to [y] (its centre), and the home with it. */
        private fun slideTo(y: Float) {
            val h = (hole.height() * seen).coerceAtLeast(Tuils.dpToPx(context, 24).toFloat())
            val room = hole.height() - h
            manual = if (room > 0f) ((y - hole.top - h / 2) / room).coerceIn(0f, 1f) else 0f
            place()
        }

        private val invert = Paint().apply {
            color = 0xFFFFFFFF.toInt()
            if (android.os.Build.VERSION.SDK_INT >= 29) blendMode = android.graphics.BlendMode.DIFFERENCE
        }

        var accent = 0xFFA99BF0.toInt()

        /** A drag on the preview itself scrolls it, like the slider, instead of picking a part. */
        var dragging = false
        private var downX = 0f
        private var downY = 0f
        private var downAt = 0f
        /** The whole home fits the box: the slider scrolls the home's own list rather than sliding the home. */
        var fits = false
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; downAt = at; dragging = false
                    // The slider is thin: a finger near it, even just inside the box, takes it.
                    val reach = Tuils.dpToPx(context, 20)
                    sliding = seen > 0f && e.x > hole.right - reach && e.y >= hole.top - reach && e.y <= hole.bottom + reach
                }
                android.view.MotionEvent.ACTION_MOVE ->
                    // Not when the whole home fits (sideways): its list scrolls by the slider only, as a swipe on the
                    // preview fights the system's back gesture.
                    if (!sliding && !dragging && !fits && seen > 0f && hole.contains(downX, downY) && kotlin.math.abs(e.y - downY) > slop) dragging = true
                android.view.MotionEvent.ACTION_CANCEL -> { sliding = false; dragging = false }
            }
            if (sliding) {
                slideTo(e.y)
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP) sliding = false
                return true
            }
            if (dragging) {
                // The home follows the finger: the part of it that is out of view, spread over the drag.
                val range = hole.height() * (1f / seen - 1f)
                if (range > 0f) { manual = (downAt - (e.y - downY) / range).coerceIn(0f, 1f); place() }
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP) dragging = false
                return true
            }
            // Only a tap picks a part: a touch that moved was meant to scroll.
            val still = kotlin.math.abs(e.x - downX) <= slop && kotlin.math.abs(e.y - downY) <= slop
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP && still && hole.contains(e.x, e.y) && note == null) {
                partAt(e.x, e.y)?.let { select(it) }
            }
            return true
        }
    }

    private fun refresh() {
        val frame = overlay ?: return
        val act = activity ?: return
        SettingsPane.keepScroll((frame.findViewWithTag<View>("body") as? android.widget.ScrollView)?.scrollY)
        frame.removeAllViews()
        val k = HomeEditPopup.Kit(act)
        frame.bg = k.page
        frame.accent = k.accent
        frame.line = k.dim
        frame.ink = k.dim
        frame.typeface = k.font
        frame.note = SettingsPane.placeholder(act)
        val mode = LauncherMode.current()
        if (SettingsPane.path.isEmpty() || (builtFor != null && builtFor != mode && !SettingsPane.fits(SettingsPane.path))) SettingsPane.go(firstPath())
        builtFor = mode
        // The output section needs the output on screen, even when it hides itself. Only Classic draws that pane;
        // the search bar homes put answers in their own tray and Mono in its panel.
        LauncherActivity.instance?.uiManager?.holdTrayForPreview(SettingsPane.path == "home/output" && mode == LauncherMode.CLASSIC)
        LauncherActivity.instance?.uiManager?.holdModulesForPreview(SettingsPane.path == "home/dock" && mode == LauncherMode.CLASSIC)
        // Search's results only show while typing; the sections that style them hold a sample up.
        LauncherActivity.instance?.uiManager?.holdResultsForPreview(mode == LauncherMode.SEARCH && SettingsPane.path in RESULT_SECTIONS)
        selected = shownPart()

        // ┌─ settings ─ ~/home/status/battery ──────  [d]one
        val title = k.line(
            k.text("┌─ ", k.dim),
            k.text(act.getString(R.string.home_edit_frame_title), k.ink, bold = true),
            // A long path loses its start, never the section's own name; the dashes only fill what is left.
            k.text(" ─ ~/" + SettingsPane.path, k.dim).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.START },
            k.text(" ─────────────────────────", k.dim).apply { isSingleLine = true; ellipsize = null },
        ).apply {
            tag = "title"; setPadding(Tuils.dpToPx(act, 14), 0, Tuils.dpToPx(act, 14), 0)
            getChildAt(childCount - 1).layoutParams = android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        frame.addView(title, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Built at the size and place it had, so its first layout is final and the scroll comes back where it was.
        frame.addView(SettingsPane.build(act, k, frame.bg).apply {
            if (paneHeight > 0) { translationY = paneTop; translationX = paneLeft; val m = Tuils.dpToPx(act, 14); setPadding(m, 0, m, 0) }
        }, FrameLayout.LayoutParams(if (paneWidth > 0) paneWidth else ViewGroup.LayoutParams.MATCH_PARENT,
            if (paneHeight > 0) paneHeight else ViewGroup.LayoutParams.WRAP_CONTENT))
        // Placed before this is drawn: a posted place() comes a frame late, with the title at the top of the screen until then.
        androidx.core.view.OneShotPreDrawListener.add(frame) { place() }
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
        val margin = Tuils.dpToPx(frame.context, 14).toFloat()
        val titleH = Tuils.dpToPx(frame.context, 48)
        // What isn't under the navigation bar or the keyboard. The visible frame still counts the gesture bar as
        // visible, so the bar also keeps the home's own bottom room: the navigation bar or keyboard plus the margin.
        val visible = android.graphics.Rect().also { frame.getWindowVisibleDisplayFrame(it) }
        val origin = IntArray(2).also { frame.getLocationInWindow(it) }
        val seen = (visible.bottom - origin[1]).coerceIn(titleH * 3, frame.height)
        val typing = frame.height - seen > Tuils.dpToPx(frame.context, 160)
        val homeBottom = frame.height - (LauncherActivity.instance?.uiManager?.bottomBarInset ?: 0)
        val usable = minOf(seen, homeBottom).coerceAtLeast(titleH * 3)
        // Half the screen for the pane; nearly all of what is left while typing, so the field stays in view.
        // A section that does not change the home gets a short strip in place of the preview, and the room goes to the pane.
        val strip = Tuils.dpToPx(frame.context, 64)
        // Sideways, the preview takes the left half and the pane the right, under the title, split where the
        // Terminal and Mono halves split.
        val wide = DualScreen.splitsPages(frame)
        val split = if (wide) frame.width / 2 else 0
        val paneH = if (wide) usable - top - titleH
            else if (typing) usable - top - titleH - Tuils.dpToPx(frame.context, 72)
            else if (frame.note != null) usable - top - titleH - strip - margin.toInt()
            else (frame.height * 0.50f).toInt() - (frame.height - usable)
        for (i in 0 until frame.childCount) {
            val child = frame.getChildAt(i)
            when (child.tag) {
                "title" -> child.translationY = (top + (titleH - child.height) / 2).toFloat()
                "done" -> { child.translationY = (top + (titleH - child.height) / 2).toFloat(); child.translationX = -margin }
                "pane" -> {
                    val paneW = if (wide) frame.width - split else ViewGroup.LayoutParams.MATCH_PARENT
                    if (child.layoutParams.height != paneH || child.layoutParams.width != paneW)
                        child.layoutParams = child.layoutParams.apply { height = paneH; width = paneW }
                    child.translationY = (usable - paneH).toFloat()
                    child.translationX = split.toFloat()
                    paneHeight = paneH; paneTop = child.translationY; paneWidth = if (wide) paneW else 0; paneLeft = child.translationX
                    child.setPadding(margin.toInt(), 0, margin.toInt(), 0)
                }
            }
        }
        val gutter = Tuils.dpToPx(frame.context, 14).toFloat()
        if (wide) frame.hole.set(margin, (top + titleH).toFloat(), split - margin / 2 - gutter, usable - margin)
        else frame.hole.set(margin, (top + titleH).toFloat(), frame.width - margin - gutter, (usable - paneH).toFloat() - margin / 2)
        // The home fills the box's width; it is taller than the box, so it slides to keep the chosen part in view
        // (the frame covers what falls outside the box).
        val scale = frame.hole.width() / root.width
        if (scaledRoot !== root) { unscale(); scaledRoot = root; target = Float.NaN }
        root.pivotX = 0f; root.pivotY = 0f
        if (root.scaleX != scale) { root.scaleX = scale; root.scaleY = scale }
        if (root.translationX != frame.hole.left) root.translationX = frame.hole.left
        // A mode can add views next to the home after the frame went on; the frame stays on top, and they shrink too.
        val content = frame.parent as? ViewGroup
        if (content != null && content.getChildAt(content.childCount - 1) !== frame) frame.bringToFront()
        val beside = homeViews().drop(1)
        scaledBeside.filter { it !in beside }.forEach { it.apply { scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f } }
        scaledBeside = beside
        val shown = root.height * scale
        val range = shown - frame.hole.height()
        // Turning the phone changes what the slider moves; its old place means nothing to the other.
        if (frame.fits != (range <= 0f)) manual = Float.NaN
        frame.fits = range <= 0f
        val list = if (frame.fits) homeScroller() else null
        if (list != null) {
            // The slider shows and moves the home's list: how much of it shows, and where.
            val room = (list.getChildAt(0).height - list.height).coerceAtLeast(0)
            if (frame.sliding && !manual.isNaN()) list.scrollTo(0, (manual * room).toInt())
            frame.seen = if (room > 0) list.height / (room + list.height).toFloat() else 0f
            frame.at = if (room > 0) list.scrollY / room.toFloat() else 0f
        }
        // After a rebuild a status line has no size until its first update; light it once it has one.
        if (selected == null) selected = shownPart()
        val ty = if (range > 0f && !manual.isNaN()) frame.hole.top - manual * range else previewOffset(root, scale, frame.hole)
        if (list == null) {
            frame.seen = if (range > 0f) frame.hole.height() / shown else 0f
            frame.at = if (range > 0f) ((frame.hole.top - ty) / range).coerceIn(0f, 1f) else 0f
        }
        for (v in beside) {
            v.pivotX = 0f; v.pivotY = 0f; v.scaleX = scale; v.scaleY = scale
            v.translationX = frame.hole.left + (v.left - root.left) * scale - v.left
            v.translationY = ty + (v.top - root.top) * scale - v.top
        }
        if (ty != target) {
            val first = target.isNaN() || !frame.drawn
            target = ty
            root.animate().cancel()
            if (first || frame.sliding || frame.dragging) root.translationY = ty
            else root.animate().translationY(ty).setDuration(180)
                .setUpdateListener { overlay?.let { f -> light(f); f.invalidate() } }.start()
        }
        light(frame)
        frame.invalidate()
    }

    /** The home's main list: the biggest view on it that scrolls up or down (Terminal's tiles); null if none does. */
    private fun homeScroller(): ViewGroup? {
        var best: ViewGroup? = null
        fun walk(v: View) {
            if (!v.isShown) return
            if ((v is android.widget.ScrollView || v is androidx.core.widget.NestedScrollView) && (v as ViewGroup).childCount > 0 &&
                (v.canScrollVertically(1) || v.canScrollVertically(-1)) && v.width * v.height > (best?.let { it.width * it.height } ?: 0)) best = v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        homeViews().forEach(::walk)
        return best
    }

    /** Where the scaled home sits so the chosen part is centred in the box, without leaving empty space above or below. */
    private fun previewOffset(root: View, scale: Float, hole: RectF): Float {
        val shown = root.height * scale
        if (shown <= hole.height()) return hole.top + (hole.height() - shown) / 2f
        // Search's home is its bar and the results over it: keep the bottom in view.
        if ((selected == null || selected?.backdrop == true) && LauncherMode.isSearch()) return hole.bottom - shown
        // The chosen part, or with none chosen (the other tabs) what the home shows, so the box isn't empty space.
        // A status line switched off has no view: keep the status pane in the box rather than the middle of the home.
        val chosen = selected?.let { view(it) }
            ?: LauncherActivity.instance?.uiManager?.statusPaneView()?.takeIf { selected == null && SettingsPane.path.startsWith("home/status/") }
        val shownParts = if (chosen != null) listOf(chosen) else parts().filter { !it.backdrop }.mapNotNull { view(it) }
        val box = android.graphics.Rect()
        for (v in shownParts) {
            if (!v.isAttachedToWindow || v.height == 0) continue
            val r = android.graphics.Rect(0, 0, v.width, v.height)
            runCatching { (root as? ViewGroup)?.offsetDescendantRectToMyCoords(v, r) }.onSuccess { box.union(r) }
        }
        val centre = if (box.isEmpty) 0f else box.exactCenterY() * scale
        return (hole.centerY() - centre).coerceIn(hole.bottom - shown, hole.top)
    }

    /** Where the slider beside the box put the home, 0 (top) to 1 (bottom); NaN while the page centres the chosen part. */
    private var manual = Float.NaN

    /** The offset the home is sliding to; NaN until the first placement, which jumps instead of sliding. */
    private var target = Float.NaN
    /** The pane's last size and place, for the next rebuild. */
    private var paneHeight = 0
    private var paneTop = 0f
    private var paneWidth = 0
    private var paneLeft = 0f

    private fun set(values: Map<XMLPrefsSave, String?>) {
        val act = activity ?: return
        LauncherSettings.applyChanges(act, values)
        repaintSoon()
    }

    /** The status lines in their order on the home screen, each with show/hide and a ≡ handle to drag it. */
    fun statusOrder(act: Activity, k: HomeEditPopup.Kit): View {
        val col = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL }
        col.addView(k.text(act.getString(R.string.home_edit_drag_hint), k.dim).apply { setPadding(0, Tuils.dpToPx(act, 4), 0, Tuils.dpToPx(act, 2)) })
        val list = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL }
        for (part in parts().filter { it.label != null }.sortedBy { indexOf(it) }) {
            val row = android.widget.LinearLayout(act).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Tuils.dpToPx(act, 2), 0, Tuils.dpToPx(act, 2))
                tag = part
            }
            val key = StatusPresentation.descriptors[part.label!!.ordinal].visible
            val on = LauncherSettings.getBoolean(key)
            row.addView(k.button((if (on) "■ " else "□ ") + part.id) {
                SettingsPane.change(act, mapOf(key to (!on).toString()), "set ${key.label()} ${!on}")
            }.apply { setTextColor(if (on) k.ink else k.dim); gravity = Gravity.START or Gravity.CENTER_VERTICAL; minWidth = Tuils.dpToPx(act, 200) })
            row.addView(k.text("  ≡  ", k.accent, bold = true).apply {
                minWidth = Tuils.dpToPx(act, 48); minHeight = Tuils.dpToPx(act, 44); gravity = Gravity.CENTER
                contentDescription = act.getString(R.string.home_edit_drag, act.getString(part.nameRes))
                setOnTouchListener(DragHandle(list, row))
            })
            list.addView(row)
        }
        col.addView(list)
        return col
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
