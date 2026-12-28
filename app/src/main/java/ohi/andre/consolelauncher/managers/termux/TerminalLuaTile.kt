package ohi.andre.consolelauncher.managers.termux

import android.content.Context
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.lua.LuaCanvasView
import ohi.andre.consolelauncher.managers.lua.LuaWidgetEngine
import ohi.andre.consolelauncher.managers.lua.LuaWidgetManager
import ohi.andre.consolelauncher.managers.lua.LuaWorker
import org.json.JSONArray
import org.json.JSONObject

/** How long a home may wait before it ticks its widgets again: [most], or less when the minute turns before that. */
internal fun untilTick(most: Long, now: Long = System.currentTimeMillis()): Long = minOf(most, 60_050L - now % 60_000L)

/**
 * A Lua widget on a Terminal tile: its own engine, told the tile's size, and drawn as the canvas its layout holds
 * (or its text when it has none). Taps on the canvas go to the widget's on_touch.
 */
internal class TerminalLuaTile(
    context: Context,
    val widgetId: String,
    /** When set, the tile is a preview of this script: sample data, nothing saved, no approval needed. */
    private val previewScript: String? = null,
    private val theme: () -> LuaCanvasView.Theme
) : FrameLayout(context) {
    /** Only touched on [LuaWorker]'s thread, except for previews, which run where they are drawn. */
    private var engine: LuaWidgetEngine? = null
    /** Set for good on release: work queued before it is dropped, and a late redraw cannot start the widget again. */
    @Volatile private var released = false
    private val canvas = LuaCanvasView(context).apply { onTouch = { x, y, kind -> call { it.touch(x, y, kind) } } }
    private val text = TextView(context).apply {
        gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = ohi.andre.consolelauncher.tuils.Tuils.getTypeface(context) ?: android.graphics.Typeface.MONOSPACE
    }
    /** This tile's own option values (ui:option); a change redraws the widget at once. */
    var options: Map<String, String> = emptyMap()
        set(value) { field = value; if (cols > 0) call { it.render(false) } }
    private var cols = 0
    private var rows = 0
    /** Set by a host whose cells are not square (Mono): the widget is told the cells' real shape once laid out. */
    var fitCells = false
    private var cellAspect = 1f
    private var lastTickMs = 0L
    private var lastMinute = 0L
    private var tickMs = -1L

    /** Text rows in the terminal font around canvases, for a layout that holds words as well as drawing. */
    private val mixed = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL; visibility = GONE }
    /** The canvases a mixed layout draws into, kept so their sprites run on across updates. */
    private val extraCanvases = ArrayList<LuaCanvasView>()

    init {
        addView(canvas, LayoutParams(-1, -1, Gravity.CENTER))
        addView(text, LayoutParams(-1, -1))
        addView(mixed, LayoutParams(-1, -1))
    }

    /** The words its canvas draws, one for each text op, in order. */
    val words: List<String> get() = canvas.words

    val title: String get() = LuaWidgetManager.getName(widgetId) ?: widgetId

    /**
     * Starts (or restarts, after a resize) the widget at [cols]×[rows] cells. With [draw] false it only learns its
     * size, and runs at the first [resume]: a host with pages starts what is off screen once it is looked at.
     */
    fun start(cols: Int, rows: Int, draw: Boolean = true) {
        this.cols = cols; this.rows = rows
        if (!draw) return
        if (fitCells) {
            // The shape these cells had last time (the home rebuilds after every layout change), so the first
            // drawing is already the right one; before any layout at all, wait for it rather than guess.
            KNOWN_ASPECT["${cols}x$rows"]?.let { cellAspect = it }
            if (width == 0 && KNOWN_ASPECT["${cols}x$rows"] == null) return
        }
        call { it.render(false) }
    }

    /** Lines of text and characters a line that fit this tile in its font and size: what a text widget lays out for. */
    private fun textFit(): Pair<Int, Int> {
        val w = width - paddingLeft - paddingRight; val h = height - paddingTop - paddingBottom
        if (w <= 0 || h <= 0) return 0 to 0
        val paint = android.text.TextPaint().apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, resources.displayMetrics)
            typeface = font ?: ohi.andre.consolelauncher.tuils.Tuils.getTypeface(context) ?: android.graphics.Typeface.MONOSPACE
        }
        val lineHeight = paint.getFontMetricsInt(null).coerceAtLeast(1)
        return (h / lineHeight).coerceAtLeast(1) to (w / paint.measureText("M").coerceAtLeast(1f)).toInt().coerceAtLeast(1)
    }
    private var fitted = 0 to 0

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // A text widget lays out for the lines it holds: when that changes, it draws again.
        val fit = textFit()
        if (!started) {
            // Not running yet: remember the shape, so the first drawing is already the right one.
            fitted = fit
            if (fitCells && w > 0 && h > 0 && cols > 0 && rows > 0)
                cellAspect = ((h.toFloat() / rows) / (w.toFloat() / cols)).also { KNOWN_ASPECT["${cols}x$rows"] = it }
            return
        }
        val refit = fit != fitted && cols > 0
        if (refit) { fitted = fit; if (!fitCells) { post { start(cols, rows) }; return } }
        if (!fitCells || w <= 0 || h <= 0 || cols <= 0 || rows <= 0) return
        val aspect = (h.toFloat() / rows) / (w.toFloat() / cols)
        KNOWN_ASPECT["${cols}x$rows"] = aspect
        if (started && !refit && kotlin.math.abs(aspect - cellAspect) < 0.03f) return
        cellAspect = aspect
        // After this layout pass: the widget draws again for the cells it really has.
        post { start(cols, rows) }
    }

    /** What the widget is told about where it is drawn, read on the main thread for the script's turn. */
    private data class Host(val cols: Int, val rows: Int, val aspect: Float, val lines: Int, val chars: Int, val options: Map<String, String>)
    private fun host(): Host { val (l, c) = textFit(); return Host(cols, rows, cellAspect, l, c, options) }
    /** Set once a drawing was asked for, so a later size change knows the widget runs. */
    private var started = false

    /** The engine, made again when the script was saved or approved since: it reads both when it starts. */
    private var engineKey = ""
    private fun freshEngine(host: Host): LuaWidgetEngine {
        val key = if (previewScript != null) "preview" else "${LuaWidgetManager.version(widgetId)}|${LuaWidgetManager.approvedPermissions(widgetId)}"
        val current = engine
        val made = if (current != null && key == engineKey) current else {
            current?.dispose()
            engineKey = key
            val listener = LuaWidgetEngine.UpdateListener { _, result -> post { if (!released) show(result) } }
            (if (previewScript != null) LuaWidgetEngine(context, widgetId, previewScript, 0, listener, preview = true)
                else LuaWidgetEngine(context, widgetId, LuaWidgetManager.readScript(widgetId), LuaWidgetManager.version(widgetId), listener,
                    callbackLooper = LuaWorker.looper))
                .also { engine = it }
        }
        made.setHostSize(host.cols, host.rows, host.aspect, host.lines, host.chars)
        made.setHostOptions(host.options)
        return made
    }

    /** The pane is back on screen: the widget redraws (on_resume), and picks up an approval given meanwhile. */
    fun resume() { if (cols > 0) call { it.render(false) } }

    /** Called by the pane's shared tick; true while the widget wants a tick every second. */
    fun tick(): Boolean {
        if (tickMs <= 0L) return false
        val now = SystemClock.uptimeMillis()
        // A clock turns with the minute, wherever a widget that ticks every few seconds is in its count.
        val minute = System.currentTimeMillis() / 60_000L
        if (now - lastTickMs >= tickMs - 250L || (minute != lastMinute && tickMs <= 15_000L)) { lastTickMs = now; lastMinute = minute; call { it.tick() } }
        return tickMs <= 1500L
    }

    fun refreshTheme() { canvas.theme = theme(); canvas.invalidate(); text.setTextColor(canvas.theme.fg) }

    fun release() {
        released = true
        started = false
        if (previewScript != null) { engine?.dispose(); engine = null }
        else LuaWorker.run { engine?.dispose(); engine = null; engineKey = "" }
        canvas.release(); extraCanvases.forEach { it.release() }
    }

    /**
     * Runs [op] on the widget: its script on [LuaWorker]'s thread, so two dozen widgets never hold up the screen,
     * and what it drew back here. A preview stays on this thread: its still is taken right after.
     */
    private fun call(op: (LuaWidgetEngine) -> LuaWidgetEngine.RenderResult) {
        if (released) return
        started = true
        val host = host()
        if (previewScript != null) {
            show(runCatching { op(freshEngine(host)) }.getOrElse { LuaWidgetEngine.RenderResult.error(it.message) }); return
        }
        LuaWorker.run {
            if (released) return@run
            val outcome: Any = when {
                !LuaWidgetManager.exists(widgetId) -> context.getString(R.string.terminal_home_lua_missing, widgetId)
                !LuaWidgetManager.isEnabled(widgetId) || !LuaWidgetManager.isTrusted(widgetId) ->
                    context.getString(R.string.terminal_home_lua_untrusted, title)
                else -> runCatching { op(freshEngine(host)) }.getOrElse { LuaWidgetEngine.RenderResult.error(it.message) }
            }
            post {
                if (released) return@post
                if (outcome is LuaWidgetEngine.RenderResult) show(outcome) else message(outcome as String)
            }
        }
    }

    private fun show(result: LuaWidgetEngine.RenderResult) {
        tickMs = result.tickIntervalMs
        if (!TextUtils.isEmpty(result.error)) { message(result.error.orEmpty()); return }
        nodes(result.layoutJson)?.takeIf { list -> list.any { it.optString("type") in TEXT_TYPES } }?.let { showMixed(it); return }
        val spec = canvasIn(result.layoutJson)
        if (spec == null) { message(listOf(result.title, result.body).filterNot { it.isNullOrBlank() }.joinToString("\n")); return }
        if (!spec.has("w")) spec.put("w", cols * 32)
        if (!spec.has("h")) spec.put("h", Math.round(rows * 32 * cellAspect))
        if (canvas.parent !== this) { (canvas.parent as? android.view.ViewGroup)?.removeView(canvas); addView(canvas, 0, LayoutParams(-1, -1, Gravity.CENTER)) }
        canvas.theme = theme()
        canvas.allowNetwork = previewScript == null && "network" in LuaWidgetManager.approvedPermissions(widgetId)
        canvas.setSpec(spec)
        canvas.visibility = VISIBLE; text.visibility = GONE; mixed.visibility = GONE
    }

    /** A column's children (or a list's items), or null when the layout is something else. */
    private fun nodes(raw: String?): List<JSONObject>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val t = raw.trim()
            val list = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).let { o -> if (o.optString("type") == "column") o.optJSONArray("children") else null }
            list?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
        }.getOrNull()
    }

    private fun showMixed(children: List<JSONObject>) {
        val theme = theme()
        mixed.removeAllViews()
        var canvasIndex = 0
        for (node in children) {
            when (node.optString("type")) {
                "canvas" -> {
                    val view = if (canvasIndex == 0) canvas else extraCanvases.getOrElse(canvasIndex - 1) {
                        LuaCanvasView(context).apply { onTouch = { x, y, kind -> call { it.touch(x, y, kind) } } }.also { extraCanvases += it }
                    }
                    canvasIndex++
                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                    if (!node.has("w")) node.put("w", cols * 32)
                    if (!node.has("h")) node.put("h", rows * 16)
                    view.theme = theme
                    view.allowNetwork = previewScript == null && "network" in LuaWidgetManager.approvedPermissions(widgetId)
                    view.setSpec(node); view.visibility = VISIBLE
                    mixed.addView(view, android.widget.LinearLayout.LayoutParams(-1, 0, node.optDouble("weight", 1.0).toFloat()))
                }
                "spacer" -> mixed.addView(android.view.View(context), android.widget.LinearLayout.LayoutParams(-1, 0, node.optDouble("weight", 1.0).toFloat()))
                "row" -> {
                    val row = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
                    val parts = node.optJSONArray("children")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
                    val density = resources.displayMetrics.density
                    parts.forEachIndexed { i, part ->
                        val grow = part.optBoolean("grow", i == parts.lastIndex)
                        val button = part.optBoolean("button")
                        val view = line(part, theme).also { actions(it, part) }
                        // Slim outlined buttons, as the video player's controls.
                        if (button) view.apply {
                            gravity = android.view.Gravity.CENTER
                            setPadding((density * 12).toInt(), (density * 4).toInt(), (density * 12).toInt(), (density * 4).toInt())
                            background = android.graphics.drawable.GradientDrawable().apply {
                                setStroke(maxOf(1, density.toInt()), ink(part.optString("color", "fg"), theme))
                            }
                        }
                        row.addView(view, android.widget.LinearLayout.LayoutParams(if (grow) 0 else -2, -2, if (grow) 1f else 0f).apply {
                            if (i < parts.lastIndex) marginEnd = (density * if (button) 12 else 8).toInt()
                            if (button) topMargin = (density * 6).toInt()
                        })
                    }
                    actions(row, node)
                    mixed.addView(row, android.widget.LinearLayout.LayoutParams(-1, -2))
                }
                "text" -> mixed.addView(line(node, theme).also { actions(it, node) }, android.widget.LinearLayout.LayoutParams(-1, -2))
                "chips" -> {
                    val items = node.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
                    val kit = chipKit()
                    if (kit == null) items.forEach { item -> mixed.addView(line(item, theme).also { actions(it, item) }, android.widget.LinearLayout.LayoutParams(-1, -2)) }
                    else mixed.addView(ohi.andre.consolelauncher.mono.ChipFlow(context, kit.dp(6)).apply {
                        items.forEach { item -> addView(kit.chip(item.optString("text")).also { actions(it, item) }) }
                    }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(4); bottomMargin = kit.dp(6) })
                }
            }
        }
        mixed.visibility = VISIBLE; text.visibility = GONE
        if (canvas.parent !== mixed) canvas.visibility = GONE
    }

    /** One line in the terminal font and size, cut short with an ellipsis rather than wrapped. */
    private fun line(node: JSONObject, theme: LuaCanvasView.Theme) = TextView(context).apply {
        text = node.optString("text"); setSingleLine(); ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
        typeface = font ?: ohi.andre.consolelauncher.tuils.Tuils.getTypeface(context) ?: android.graphics.Typeface.MONOSPACE
        setTextColor(ink(node.optString("color", "fg"), theme))
    }

    /** The host's panel kit, for app-name chips drawn like the built-in Apps widget's; without one they are text. */
    var chipKit: () -> ohi.andre.consolelauncher.mono.MonoKit? = { null }

    /** The font text rows use; Mono hands in its own. */
    var font: android.graphics.Typeface? = null
    /** Text rows' size in sp; Mono hands in its own. */
    var textSp: Float = TerminalHomeView.TERMINAL_TEXT_SP

    private fun ink(name: String, theme: LuaCanvasView.Theme): Int = if (theme.mono) {
        // One ink: dim words stay dim, everything else is the ink.
        if (name == "dim" || name == "soft") ohi.andre.consolelauncher.wallpaper.pixel.PixelDither.mix(theme.bg, theme.fg, 0.55f) else theme.fg
    } else when (name) {
        "fg", "" -> theme.fg
        "accent" -> theme.accent
        "soft" -> (theme.fg and 0x00FFFFFF) or 0x99000000.toInt()
        "dim" -> ohi.andre.consolelauncher.wallpaper.pixel.PixelDither.mix(theme.bg, theme.fg, 0.4f)
        else -> runCatching { android.graphics.Color.parseColor(name) }.getOrDefault(theme.fg)
    }

    /** A row's tap sends its action to on_action; a sideways swipe sends its swipe action, a long press its hold action. */
    private fun actions(view: android.view.View, node: JSONObject) {
        val tap = node.optString("action").takeIf { it.isNotEmpty() }
        val swipe = node.optString("swipe").takeIf { it.isNotEmpty() }
        val hold = node.optString("hold").takeIf { it.isNotEmpty() }
        if (tap == null && swipe == null && hold == null) return
        var downX = 0f
        var downY = 0f
        var held = false
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        val far = resources.displayMetrics.density * 56
        val press = Runnable { held = true; view.alpha = 1f; view.isPressed = false; view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); hold?.let { value -> call { it.action(value) } } }
        ohi.andre.consolelauncher.managers.modes.HomeDoubleTap.markControl(view)
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.x; held = false; if (v.background != null) v.isPressed = true else v.alpha = 0.6f
                    // The hold is this row's: the tile's own hold (size, move) stands aside, until the finger travels.
                    if (hold != null) { v.parent?.requestDisallowInterceptTouchEvent(true); v.postDelayed(press, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
                    downY = e.y
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (hold != null && !held && kotlin.math.hypot(e.x - downX, e.y - downY) > slop) {
                        v.removeCallbacks(press); v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> { v.removeCallbacks(press); v.alpha = 1f; v.isPressed = false; true }
                android.view.MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(press); v.alpha = 1f; v.isPressed = false
                    if (!held) {
                        val sent = if (kotlin.math.abs(e.x - downX) > far) swipe else tap
                        sent?.let { value -> call { it.action(value) } }
                    }
                    true
                }
                else -> true
            }
        }
    }

    private companion object {
        /** Each Mono panel size's real cell shape (height over width per cell), kept across home rebuilds. */
        val KNOWN_ASPECT = HashMap<String, Float>()
        val TEXT_TYPES = setOf("text", "row", "spacer", "chips")
    }

    private fun message(value: String) {
        text.setTextColor(theme().fg); text.text = value
        text.visibility = VISIBLE; canvas.visibility = GONE; mixed.visibility = GONE
    }

    /** The first canvas node in a layout, however deep. */
    private fun canvasIn(raw: String?): JSONObject? {
        if (raw.isNullOrBlank()) return null
        fun find(node: Any?): JSONObject? = when (node) {
            is JSONObject -> if (node.optString("type") == "canvas") node else find(node.optJSONArray("children"))
            is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { find(node.opt(it)) }
            else -> null
        }
        return runCatching { find(if (raw.trim().startsWith("[")) JSONArray(raw) else JSONObject(raw)) }.getOrNull()
    }
}
