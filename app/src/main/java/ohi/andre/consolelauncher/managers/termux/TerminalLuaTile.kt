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
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Lua widget on a Terminal tile: its own engine, told the tile's size, and drawn as the canvas its layout holds
 * (or its text when it has none). Taps on the canvas go to the widget's on_touch.
 */
internal class TerminalLuaTile(
    context: Context,
    val widgetId: String,
    private val theme: () -> LuaCanvasView.Theme
) : FrameLayout(context) {
    private var engine: LuaWidgetEngine? = null
    private val canvas = LuaCanvasView(context).apply { onTouch = { x, y, kind -> call { it.touch(x, y, kind) } } }
    private val text = TextView(context).apply {
        gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = ohi.andre.consolelauncher.tuils.Tuils.getTypeface(context) ?: android.graphics.Typeface.MONOSPACE
    }
    /** This tile's own option values (ui:option); a change redraws the widget at once. */
    var options: Map<String, String> = emptyMap()
        set(value) { field = value; engine?.setHostOptions(value); if (cols > 0) call { it.render(false) } }
    private var cols = 0
    private var rows = 0
    private var lastTickMs = 0L
    private var tickMs = -1L

    init {
        addView(canvas, LayoutParams(-1, -1, Gravity.CENTER))
        addView(text, LayoutParams(-1, -1))
    }

    val title: String get() = LuaWidgetManager.getName(widgetId) ?: widgetId

    /** Starts (or restarts, after a resize) the widget at [cols]×[rows] cells. */
    fun start(cols: Int, rows: Int) {
        this.cols = cols; this.rows = rows
        freshEngine()?.setHostSize(cols, rows)
        call { it.render(false) }
    }

    /** The engine, made again when the script was saved or approved since: it reads both when it starts. */
    private var engineKey = ""
    private fun freshEngine(): LuaWidgetEngine? {
        val key = "${LuaWidgetManager.version(widgetId)}|${LuaWidgetManager.approvedPermissions(widgetId)}"
        if (engine != null && key == engineKey) return engine
        engine?.dispose()
        engineKey = key
        return LuaWidgetEngine(context, widgetId, LuaWidgetManager.readScript(widgetId), LuaWidgetManager.version(widgetId),
            LuaWidgetEngine.UpdateListener { _, result -> post { show(result) } }).also { engine = it; it.setHostSize(cols, rows); it.setHostOptions(options) }
    }

    /** The pane is back on screen: the widget redraws (on_resume), and picks up an approval given meanwhile. */
    fun resume() { if (cols > 0) call { it.render(false) } }

    /** Called by the pane's shared tick; true while the widget wants a tick every second. */
    fun tick(): Boolean {
        if (tickMs <= 0L) return false
        val now = SystemClock.uptimeMillis()
        if (now - lastTickMs >= tickMs - 250L) { lastTickMs = now; call { it.tick() } }
        return tickMs <= 1500L
    }

    fun refreshTheme() { canvas.theme = theme(); canvas.invalidate(); text.setTextColor(canvas.theme.fg) }

    fun release() { engine?.dispose(); engine = null; canvas.release() }

    private fun call(op: (LuaWidgetEngine) -> LuaWidgetEngine.RenderResult) {
        if (!LuaWidgetManager.exists(widgetId)) { message(context.getString(R.string.terminal_home_lua_missing, widgetId)); return }
        if (!LuaWidgetManager.isEnabled(widgetId) || !LuaWidgetManager.isTrusted(widgetId)) {
            message(context.getString(R.string.terminal_home_lua_untrusted, title)); return
        }
        val engine = freshEngine() ?: return
        show(runCatching { op(engine) }.getOrElse { LuaWidgetEngine.RenderResult.error(it.message) })
    }

    private fun show(result: LuaWidgetEngine.RenderResult) {
        tickMs = result.tickIntervalMs
        if (!TextUtils.isEmpty(result.error)) { message(result.error.orEmpty()); return }
        val spec = canvasIn(result.layoutJson)
        if (spec == null) { message(listOf(result.title, result.body).filterNot { it.isNullOrBlank() }.joinToString("\n")); return }
        if (!spec.has("w")) spec.put("w", cols * 32)
        if (!spec.has("h")) spec.put("h", rows * 32)
        canvas.theme = theme()
        canvas.setSpec(spec)
        canvas.visibility = VISIBLE; text.visibility = GONE
    }

    private fun message(value: String) {
        text.setTextColor(theme().fg); text.text = value
        text.visibility = VISIBLE; canvas.visibility = GONE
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
