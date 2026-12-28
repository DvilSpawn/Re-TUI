package ohi.andre.consolelauncher.managers.termux

import ohi.andre.consolelauncher.tuils.onEnter
import android.content.*
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.UIManager
import ohi.andre.consolelauncher.managers.RetuiThemeBridge
import ohi.andre.consolelauncher.tuils.LauncherFontScale
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.frame.TerminalBorderRuntime
import ohi.andre.consolelauncher.managers.lua.LuaWidgetManager
import ohi.andre.consolelauncher.managers.lua.BundledWidgets
import ohi.andre.consolelauncher.managers.settings.AppearanceSettings
import ohi.andre.consolelauncher.managers.settings.ThemeColorResolver
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.mono.MonoHomeView
import ohi.andre.consolelauncher.mono.MonoKit
import ohi.andre.consolelauncher.mono.MonoLayout
import ohi.andre.consolelauncher.mono.MonoPanel
import ohi.andre.consolelauncher.mono.MonoPanelHost
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Terminal mode's home: the launcher's fetch on top, then a free grid of terminal sessions and widgets the user
 * arranges. Sessions own views/connections (tmux owns processes even while this surface is paused) and keep their
 * size; widgets are Mono's panels and come in the sizes their kind allows.
 */
class TerminalHomeView(context: Context) : LinearLayout(context) {
    /** The launcher's double tap, for double taps on the pane's free space (gaps, the fetch, display-only widgets). */
    var doubleTap: ohi.andre.consolelauncher.managers.modes.HomeDoubleTap? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        doubleTap?.watch(this, ev)
        return super.dispatchTouchEvent(ev)
    }

    internal companion object {
        /** The colours a Lua widget is drawn in on Terminal home; the widget creator previews in the same. */
        fun homeTheme(): ohi.andre.consolelauncher.managers.lua.LuaCanvasView.Theme {
            val fg = ThemeColorResolver.color(Theme.workspace_output_text_color)
            val accent = ThemeColorResolver.color(Theme.workspace_panel_border_color)
            // Borderless themes make the panel border transparent; the accent falls back to the text colour.
            val edit = accent.let { if (it and 0xffffff == 0) fg else it } or 0xFF000000.toInt()
            // The background made solid enough to read over the wallpaper.
            val paper = ThemeColorResolver.color(Theme.workspace_output_background_color).let {
                if (Color.alpha(it) < 0xC0) androidx.core.graphics.ColorUtils.compositeColors(Color.argb(0xE0, Color.red(it), Color.green(it), Color.blue(it)), Color.BLACK) else it
            }
            return ohi.andre.consolelauncher.managers.lua.LuaCanvasView.Theme(fg or 0xFF000000.toInt(), paper, edit)
        }
        const val COLS = 4
        /** Every pill on the pane, sessions' and widgets' alike: small, so the names mark tiles without crowding them. */
        const val PILL_SP = 12f
        /** The sessions' text size before the font offset (LauncherFontScale.terminalTextSizeSp); widgets match it. */
        const val TERMINAL_TEXT_SP = 12f
        /** A Lua widget's faces that need the full width: `-- wide = "world|dashboard"`. */
        /** How long a preview gets to draw itself live before it is pictured. */
        const val PREVIEW_SETTLE_MS = 450L
        /** A card's button slots, side by side under its dropdown, and the gap between them: add, edit, delete for your own. */
        const val CARD_SLOTS = 3
        const val CARD_GAP_DP = 8
        val WIDE_HEADER = Regex("""(?m)^--\s*wide\s*=\s*"([^"]*)"""")
        /** A Lua widget that wears no name pill, so it sits bare on the pane: `-- bare = "true"`. */
        val BARE_HEADER = Regex("""(?m)^--\s*bare\s*=\s*"true"""")
        /** A Lua widget's size when it is added, if not 2×2: `-- size = "4x2"`. */
        val SIZE_HEADER = Regex("""(?m)^--\s*size\s*=\s*"([1-4])x([1-4])"""")
        /** Rows a session may span. */
        val SESSION_ROWS = 1..12
        /** Heights a session can be given in its settings or by dragging its edge. */
        val SESSION_SIZES = (1..4).map { COLS to it }
        /** Saved before the grid, sessions were stacked on a 6-column board with 65dp rows. */
        const val OLD_ROW_DP = 65f
        /**
         * A Lua widget takes any size up to the full width and four rows but 1×1, too small to show anything; it is
         * told its size and draws to fit.
         */
        val LUA_SIZES = (1..4).flatMap { h -> (1..COLS).map { w -> w to h } } - (1 to 1)
        /** The Lua sizes the hold menu offers (any other stays settable by the widget's current size). */
        val MENU_LUA_SIZES = listOf(2 to 1, 4 to 1, 2 to 2, 4 to 2, 4 to 4)
    }
    private val prefs = context.getSharedPreferences("terminal_home", Context.MODE_PRIVATE)
    /** The widget kind of each widget tile, set before its tile is placed so the grid knows its sizes. */
    private val kinds = HashMap<String, MonoLayout.Kind>()
    /** The Lua widget id of each Lua tile, set before its tile is placed, as [kinds] is. */
    private val luaIds = HashMap<String, String>()
    private val layout = TerminalHomeLayout(COLS) { tile ->
        kinds[tile.id]?.let { (tile.width to tile.height) in it.sizes }
            ?: if (tile.id in luaIds) (tile.width to tile.height) in LUA_SIZES else (tile.width == COLS && tile.height in SESSION_ROWS)
    }
    private inner class WidgetRuntime(val tile: TerminalHomeLayout.Tile, val kind: MonoLayout.Kind) {
        val box = HoldFrame { arrange(tile.id) }
        var panel: MonoPanel? = null
    }
    private val widgets = linkedMapOf<String, WidgetRuntime>()
    private inner class LuaRuntime(val tile: TerminalHomeLayout.Tile, val view: TerminalLuaTile) {
        val box = HoldFrame { arrange(tile.id) }
        /** The size the widget was last started at; a resize starts it again at the new one. */
        var started: Pair<Int, Int>? = null
        /** Whether it was last dressed bare, so a pill switched in the creator shows on return. */
        var bare: Boolean? = null
    }
    private val luaTiles = linkedMapOf<String, LuaRuntime>()
    private var panelHost: MonoPanelHost? = null
    private var kit: MonoKit? = null
    private val panelState = HashMap<String, String>()
    private val tick = object : Runnable {
        override fun run() {
            val again = (widgets.values.map { runCatching { it.panel?.tick() == true }.getOrDefault(false) } +
                luaTiles.values.map { runCatching { it.view.tick() }.getOrDefault(false) }).any { it }
            main.postDelayed(this, if (again) 1000L else untilTick(15000L))
        }
    }
    /** What the grid places, sessions and widgets alike: its tile, its view, and whether it may change size. */
    private class Item(val tile: TerminalHomeLayout.Tile, val view: View, val sizes: List<Pair<Int, Int>>, val title: String)
    private fun item(id: String?): Item? = runtimes[id]?.let { Item(it.tile, it.panel, SESSION_SIZES, it.title) }
        ?: widgets[id]?.let { Item(it.tile, it.box, it.kind.sizes, it.kind.key) }
        ?: luaTiles[id]?.let { Item(it.tile, it.box, LUA_SIZES, it.view.title) }
    /** A held tile's menu, over the pane, as Mono's: tapping outside it closes it. */
    private val chooser = FrameLayout(context).apply { visibility = GONE; isClickable = true; setOnClickListener { visibility = GONE } }
    private val main = Handler(Looper.getMainLooper())
    private val board = FrameLayout(context)
    /** One terminal pane: the header (the launcher's fetch) on top, then the sessions stacked full width. */
    private val column = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context)
    /** The focused session, lifted out of the pane to fill it while typing, as Mono lifts its terminals. */
    private val lift = FrameLayout(context).apply { visibility = GONE }
    private var lifted: TileRuntime? = null
    private var liftedFromY = 0
    private val status = TextView(context)
    private val runtimes = linkedMapOf<String, TileRuntime>()
    private var label: String? = null
    private var running = false
    private var registered = false
    private var active: TileRuntime? = null
    val hasTerminalFocus get() = active != null
    private var keyboardShown = false
    private var revealPending = false
    private var revealListener: androidx.core.view.OneShotPreDrawListener? = null
    private fun cancelReveal() { revealListener?.removeListener(); revealListener = null }
    private fun scheduleReveal() {
        if (!keyboardShown || !revealPending || revealListener != null) return
        revealListener = androidx.core.view.OneShotPreDrawListener.add(scroll) {
            revealListener = null
            val r = active
            if (keyboardShown && revealPending && r != null) {
                scroll.scrollTo(0, board.top + r.panel.top)
                revealPending = false
            }
        }
        scroll.invalidate()
    }
    private var creating: String? = null
    private val reconnectAsked = mutableSetOf<String>()
    private var connection: TermuxWorkspaceSshConnection? = null
    private var nextChannel = 0
    private val syncRunnable = Runnable { syncTiles() }
    private var windows = emptyList<Pair<String, String>>()
    private val fg get() = ThemeColorResolver.color(Theme.workspace_output_text_color)
    private val bg get() = ThemeColorResolver.color(Theme.workspace_output_background_color)
    private val accent get() = ThemeColorResolver.color(Theme.workspace_panel_border_color)
    // Borderless themes make the panel border transparent; edit guides and handles must stay visible.
    private val editAccent get() = accent.let { if (it and 0xffffff == 0) fg else it } or 0xFF000000.toInt()
    private inner class TileRuntime(val tile: TerminalHomeLayout.Tile, var title: String, var command: String, var target: String?) {
        val panel = LinearLayout(context).apply { orientation = VERTICAL }
        val heading = TextView(context)
        /** The tmux window, as the second pill after the title (`Shell ▶ @3 ▶`). */
        val window = TextView(context)
        /** Top right while lifted: back to the pane. */
        val done = TextView(context).apply { visibility = GONE }
        val grid = TerminalGridView(context)
        val channel = nextChannel++
        var attached = false
        var epoch = 0
        var terminal: TermuxWorkspaceTerminal? = null
        var renderPending = false
        var ended = false
        var lastGeometry: Pair<Int, Int>? = null
        val sessionName get() = "retui-home-${tile.id}"
    }
    private val edgeMask = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    private var bottomChromeHeight = 0
    private var edgeMaskStart = -1f
    private var edgeMaskEnd = -1f
    private var edgeBlurNode: android.graphics.RenderNode? = null
    private var edgeSourceNode: android.graphics.RenderNode? = null
    private val edgeCut = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
    }
    private val edgeAdd = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)
    }
    private val modifiers = linkedSetOf<String>()
    private var fnMode = prefs.getBoolean("fn", false)
    private var specialKeys: View? = null
    var onTerminalFocusChanged: ((Boolean) -> Unit)? = null
    fun updateKeyboardVisibility(visible: Boolean) {
        if (keyboardShown == visible) return
        if (visible && !keyboardShown && active != null) revealPending = true
        keyboardShown = visible
        onTerminalFocusChanged?.invoke(visible && active != null)
        placeTiles(); scheduleReveal()
    }
    fun bindSpecialKeys(view: View) {
        specialKeys = view
        view.setBackgroundColor(ThemeColorResolver.color(Theme.workspace_output_background_color))
        refreshKeys()
    }
    private fun refreshKeys() {
        specialKeys?.let { TermuxSpecialKeys.bind(it, fnMode, modifiers,
            ThemeColorResolver.color(Theme.workspace_control_text_color),
            { fnMode = it; prefs.edit().putBoolean("fn", it).apply(); refreshKeys() },
            { active?.let { r -> detach(r); scheduleSync() } }, { sendKey(it) }) }
    }
    private val input = TermuxWorkspaceInputEditText(context)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || !running || label == null || intent.getStringExtra(UIManager.EXTRA_TERMUX_RESULT_PATH) != label) return
            label = null
            val raw = intent.getStringExtra(UIManager.EXTRA_TERMUX_RESULT_STDOUT).orEmpty()
            if (intent.getIntExtra(UIManager.EXTRA_TERMUX_RESULT_EXIT_CODE, -1) != 0) {
                status.setText(R.string.terminal_home_setup); return
            }
            try {
                val info = TermuxWorkspaceSshSetup.parse(this@TerminalHomeView.context, raw)
                TermuxBridgeManager.startRunCommand(this@TerminalHomeView.context, TermuxBridgeManager.TERMUX_SH,
                    TermuxBridgeManager.TERMUX_HOME, null, TermuxWorkspaceSshSetup.daemonArguments(this@TerminalHomeView.context))
                openSsh(info)
            } catch (_: Exception) { status.setText(R.string.terminal_home_setup) }
        }
    }
    init {
        orientation = VERTICAL
        status.setTextColor(fg); status.setPadding(dp(10), 0, dp(10), dp(6)); status.setText(R.string.terminal_home_hint)
        status.setOnClickListener { pause(); resume() }
        addView(status)
        column.addView(board, LayoutParams(-1, -2))
        scroll.addView(column)
        addView(FrameLayout(context).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(chooser, FrameLayout.LayoutParams(-1, -1))
        }, LayoutParams(-1, 0, 1f))
        addView(lift, LayoutParams(-1, 0, 1f))
        // The hint line is gone in the one-pane look; status only shows setup and connection problems.
        status.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                status.visibility = if (s.toString() == context.getString(R.string.terminal_home_hint)) GONE else VISIBLE
            }
        })
        status.visibility = GONE
        input.setSingleLine(true); input.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
        input.background = null; input.hint = ""; input.alpha = 0f; input.minHeight = 1; input.setPadding(0, 0, 0, 0)
        RetuiThemeBridge.applyToKeyboardInput(input, TermuxBridgeManager.TERMUX_HOME, "termux")
        input.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.visibility = GONE
        input.setTextListener { text -> typeText(text) }
        input.setBackspaceListener { sendKey("BSpace") }
        input.setOnEditorActionListener { _, action, event ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_GO || (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP)) { sendKey("Enter"); true } else false
        }
        input.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) keyCode == KeyEvent.KEYCODE_ENTER else when (keyCode) {
                KeyEvent.KEYCODE_ENTER -> { sendKey("Enter"); true }
                KeyEvent.KEYCODE_DEL -> { sendKey("BSpace"); true }
                KeyEvent.KEYCODE_TAB -> { sendKey("Tab"); true }
                KeyEvent.KEYCODE_ESCAPE -> { sendKey("Escape"); true }
                KeyEvent.KEYCODE_DPAD_UP -> { sendKey("Up"); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { sendKey("Down"); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { sendKey("Left"); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { sendKey("Right"); true }
                else -> {
                    val unicode = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv())
                    if (unicode > 0 && !Character.isISOControl(unicode)) {
                        val text = String(Character.toChars(unicode))
                        if ((event.isCtrlPressed || event.isAltPressed) && text.length == 1 && text[0].code in 32..126)
                            sendKey((if (event.isCtrlPressed) "C-" else "") + (if (event.isAltPressed) "M-" else "") + if (text == " ") "Space" else text)
                        else typeText(text)
                        true
                    } else false
                }
            }
        }
        addView(input, LayoutParams(1, 1))
        scroll.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (revealPending && bottom - top != oldBottom - oldTop) { placeTiles(); scheduleReveal() }
        }
        scroll.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                revealPending = false; cancelReveal()
            }
            false
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> scheduleSync() }
        restore()
        // A new width (as on rotating) changes every cell; placed after this layout pass, since a size set during it
        // leaves the board's scroll height at the old one and cuts off the tiles below.
        board.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ -> if (r - l != oldR - oldL) board.post { placeTiles() } }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun cols(r: TileRuntime) = (r.grid.width / r.grid.characterWidth()).toInt().coerceIn(20, 240)
    private fun rows(r: TileRuntime) = (r.grid.height / r.grid.lineHeight()).coerceIn(4, 120)
    private fun sendKey(key: String) {
        val r = active ?: return
        val terminal = r.terminal ?: return
        val prefix = modifiers.joinToString("") { "$it-" }
        modifiers.clear(); refreshKeys()
        write(r, terminal.key(prefix + key))
    }
    private fun typeText(text: String) {
        val r = active ?: return
        if (modifiers.isNotEmpty()) {
            if (text.length == 1 && text[0].code in 32..126) { sendKey(if (text == " ") "Space" else text); return }
            modifiers.clear(); refreshKeys()
        }
        if (text.length > 1 && (text.contains('\n') || text.contains('\r'))) r.terminal?.paste(text)
        else write(r, text.toByteArray(Charsets.UTF_8))
    }
    private fun write(r: TileRuntime, bytes: ByteArray) {
        if (!r.ended && r.attached && connection?.write(r.channel, bytes) != true) status.setText(R.string.workspace_bridge_input_not_sent)
    }
    fun releaseInput(): Boolean {
        val hadFocus = active != null || chooser.visibility == VISIBLE
        revealPending = false; cancelReveal()
        chooser.visibility = GONE
        status.setText(R.string.terminal_home_hint)
        drop()
        active = null; input.clearFocus(); input.visibility = GONE
        modifiers.clear(); refreshKeys(); onTerminalFocusChanged?.invoke(false)
        scheduleSync()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        return hadFocus
    }
    private fun activate(r: TileRuntime) {
        if (r.ended || r.target == null) return
        if (active !== r || !keyboardShown) revealPending = true
        if (active !== r) { modifiers.clear(); refreshKeys() }
        active = r; onTerminalFocusChanged?.invoke(true); input.visibility = VISIBLE; input.showSoftInputOnFocus = true; input.requestFocus()
        RetuiThemeBridge.sendToKeyboard(context, input, "retui_home:${r.target}", "termux")
        liftUp(r)
        scheduleSync()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }
    /** Moves [r]'s own panel over the pane; nothing is rebuilt, and the grid's resize gives tmux the bigger size. */
    private fun liftUp(r: TileRuntime) {
        if (lifted === r) return
        drop()
        revealPending = false; cancelReveal()
        liftedFromY = scroll.scrollY
        board.removeView(r.panel)
        lift.addView(r.panel, FrameLayout.LayoutParams(-1, -1))
        lifted = r; r.done.visibility = VISIBLE
        (scroll.parent as View).visibility = GONE; lift.visibility = VISIBLE
    }
    /** Puts the lifted panel back in its place in the pane. */
    private fun drop() {
        val r = lifted ?: return
        lifted = null; r.done.visibility = GONE
        lift.removeView(r.panel)
        board.addView(r.panel)
        lift.visibility = GONE; (scroll.parent as View).visibility = VISIBLE
        placeTiles()
        // Requests made while the pane was hidden stop at the board and its column, which stay marked; the scroll view
        // above them never hears of it, so without this the panel keeps its full-screen frame and leaves a gap.
        scroll.requestLayout()
        // Back where it was: the pane comes back at the same place, not wherever the keyboard's resize left it.
        val y = liftedFromY
        androidx.core.view.OneShotPreDrawListener.add(scroll) { scroll.scrollTo(0, y) }
        scroll.postDelayed({ if (lifted == null) scroll.scrollTo(0, y) }, 350)
    }
    fun resume() {
        if (running) return
        running = true
        main.removeCallbacks(tick); main.post(tick); refreshWidgets()
        // A widget just made in the creator, which you asked to put here.
        ohi.andre.consolelauncher.managers.lua.WidgetPlacement.take(ohi.andre.consolelauncher.managers.lua.WidgetPlacement.TERMINAL)?.let { id ->
            val (cols, rows) = ohi.andre.consolelauncher.managers.lua.WidgetPlacement.size(LuaWidgetManager.readScript(id).orEmpty())
            addLua(id, cols = cols, rows = rows)
        }
        luaTiles.values.forEach { l -> runCatching { if (l.bare != bareScript(l)) dressLua(l); l.view.resume() } }
        LocalBroadcastManager.getInstance(context).registerReceiver(receiver, IntentFilter(UIManager.ACTION_TERMUX_RESULT)); registered = true
        val ready = TermuxBridgeManager.status(context)
        if (!ready.termuxInstalled || !ready.runCommandDeclared || !ready.runCommandGranted) { status.setText(R.string.terminal_home_setup); return }
        if (!TermuxWorkspaceSshSetup.isPaired(context)) { status.setText(R.string.terminal_home_setup); return }
        label = "terminal-home:${UUID.randomUUID()}"
        try {
            TermuxBridgeManager.startRunCommand(context, TermuxBridgeManager.TERMUX_SH, TermuxBridgeManager.TERMUX_HOME,
                TermuxBridgeManager.createResultPendingIntent(context, label!!, null), TermuxWorkspaceSshSetup.commandArguments(context, false))
            val request = label
            main.postDelayed({ if (running && label == request) { label = null; status.setText(R.string.terminal_home_setup) } }, 15000)
        } catch (_: Exception) { label = null; status.setText(R.string.terminal_home_setup) }
    }
    fun pause() {
        runtimes[creating]?.ended = true
        running = false; label = null; creating = null
        releaseInput()
        connection?.close(); connection = null
        runtimes.values.forEach { detach(it) }
        if (registered) LocalBroadcastManager.getInstance(context).unregisterReceiver(receiver)
        registered = false; main.removeCallbacksAndMessages(null); save()
    }
    /** The home screen is going away for good: each widget's engine would otherwise keep this whole screen in memory. */
    fun dispose() {
        pause()
        widgets.values.forEach { it.panel?.release(); it.panel = null }
        luaTiles.values.forEach { it.view.release() }
    }
    private fun connectTiles() { scheduleSync() }
    private fun openSsh(info: TermuxWorkspaceSshSetup.ConnectionInfo) {
        lateinit var client: TermuxWorkspaceSshConnection
        fun valid() = running && connection === client
        client = TermuxWorkspaceSshConnection(info, object : TermuxWorkspaceSshConnection.Listener {
            override fun onReady(windows: List<Pair<String, String>>) {
                if (!valid()) return
                // A tile the user tapped whose window died with Termux gets a fresh shell instead of "Session ended".
                runtimes.values.filter { it.tile.id in reconnectAsked && it.target != null && windows.none { w -> w.first == it.target } }
                    .forEach { it.target = null; it.ended = false }
                reconnectAsked.clear()
                runtimes.values.filter { it.target == null }.forEach { r ->
                    windows.firstOrNull { it.second.substringAfter(':') == r.sessionName }?.first?.let {
                        r.target = it; r.ended = false
                    }
                }
                updateWindows(windows, fresh = true)
                status.setText(R.string.terminal_home_hint); save(); scheduleSync()
            }
            override fun onWindows(windows: List<Pair<String, String>>) {
                if (valid()) { updateWindows(windows); scheduleSync() }
            }
            // The session's shell exited (typed exit, or its command finished): it leaves the pane, as a closed tab would.
            override fun onTargetGone(target: String) {
                if (!valid()) return
                runtimes.values.filter { it.target == target }.forEach(::remove)
            }
            override fun onError(message: String) {
                if (!valid()) return
                runtimes[creating]?.ended = true; creating = null
                client.close(); connection = null
                runtimes.values.forEach { detach(it); it.heading.setText(R.string.terminal_home_disconnected) }
                status.setText(R.string.terminal_home_background_help); save()
            }
        }, "retui_home")
        connection = client
        client.connect(runtimes.values.mapNotNull { r -> r.target?.let { it to r.sessionName } }.toMap())
    }
    private fun detach(r: TileRuntime) {
        r.epoch++; r.attached = false; r.renderPending = false
        connection?.detach(r.channel); r.terminal = null
    }
    private fun attach(r: TileRuntime, client: TermuxWorkspaceSshConnection) {
        val target = r.target ?: return
        val epoch = ++r.epoch
        val terminal = TermuxWorkspaceTerminal(cols(r), rows(r), r.grid) { bytes ->
            if (connection === client && r.epoch == epoch) write(r, bytes)
        }
        r.terminal = terminal; r.attached = true; r.lastGeometry = cols(r) to rows(r)
        fun valid() = running && connection === client && r.epoch == epoch
        client.attach(r.channel, target, cols(r), rows(r), { bytes ->
            if (valid()) {
                terminal.append(bytes); r.heading.text = r.title; showWindow(r)
                if (!r.renderPending) {
                    r.renderPending = true
                    r.grid.postOnAnimation {
                        r.renderPending = false
                        if (valid()) r.grid.setEmulatorFrame(terminal.emulator)
                    }
                }
            }
        }, {
            if (valid()) {
                detach(r)
                main.postDelayed({ if (running && connection === client) scheduleSync() }, 500)
            }
        })
    }
    /**
     * A session whose window was alive on this connection and is now gone has exited: it leaves the pane. One missing
     * from a fresh connection's first list (Termux restarted, the phone rebooted) may only need a new shell: it stays,
     * marked ended, to tap and reconnect.
     */
    private fun updateWindows(alive: List<Pair<String, String>>, fresh: Boolean = false) {
        val before = if (fresh) emptyList() else windows
        windows = alive
        runtimes.values.filter { it.target != null && alive.none { w -> w.first == it.target } }.forEach {
            if (before.any { w -> w.first == it.target }) { remove(it); return@forEach }
            it.ended = true; it.heading.setText(R.string.terminal_home_exited)
            if (it === active) releaseInput()
        }
    }
    private fun scheduleSync() {
        main.removeCallbacks(syncRunnable)
        if (running) main.post(syncRunnable)
    }
    private fun syncTiles() {
        val client = connection ?: return
        if (!running || !client.connected) return
        if (creating == null) runtimes.values.firstOrNull { it.target == null && !it.ended }?.let { r ->
            creating = r.tile.id
            client.newWindow(r.sessionName, r.command.ifBlank { null }) { target ->
                if (!running || connection !== client || runtimes[r.tile.id] !== r) return@newWindow
                r.target = target; r.ended = false
                creating = null; save(); scheduleSync()
            }
        }
        runtimes.values.forEach { r ->
            val visible = !r.ended && r.target != null && r.grid.width > 0 &&
                (r === active || board.top + r.panel.bottom > scroll.scrollY && board.top + r.panel.top < scroll.scrollY + scroll.height)
            if (!visible) { if (r.attached) detach(r) }
            else if (!r.attached) attach(r, client)
            else {
                val size = cols(r) to rows(r)
                if (r.lastGeometry != size) {
                    r.lastGeometry = size
                    r.terminal?.resize(size.first, size.second, r.grid)
                    client.resize(r.channel, size.first, size.second)
                }
            }
        }
    }
    fun setSearchBarClearance(bottom: Int, chromeHeight: Int = bottom, push: Boolean = false) {
        if (bottomChromeHeight != chromeHeight) {
            bottomChromeHeight = chromeHeight
            invalidate()
        }
        // The pane runs on under the bar for its soft edge, but never under open search results.
        scroll.clipToPadding = push
        if (scroll.paddingBottom != bottom) {
            // Room taken at the bottom (search results opening) pushes the pane up rather than covering it.
            val grew = bottom - scroll.paddingBottom
            scroll.setPadding(0, 0, 0, bottom)
            lift.setPadding(0, 0, 0, bottom)
            if (push && grew > 0) scroll.post { scroll.scrollBy(0, grew) }
            invalidate()
        }
    }
    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        if (android.os.Build.VERSION.SDK_INT < 31 || !canvas.isHardwareAccelerated ||
            width <= 0 || height <= 0 || scroll.paddingBottom == 0 || bottomChromeHeight <= 0) {
            super.dispatchDraw(canvas); return
        }
        val start = (height - scroll.paddingBottom).coerceAtLeast(0).toFloat()
        val end = (start + bottomChromeHeight).coerceAtMost(height.toFloat())
        if (end <= start) { super.dispatchDraw(canvas); return }
        if (edgeMaskStart != start || edgeMaskEnd != end) {
            edgeMask.shader = android.graphics.LinearGradient(0f, start, 0f, end,
                Color.TRANSPARENT, Color.WHITE, android.graphics.Shader.TileMode.CLAMP)
            edgeCut.shader = edgeMask.shader
            edgeMaskStart = start; edgeMaskEnd = end
        }
        // Record children once: sharp and blurred layers must show the same scrolling frame.
        val source = edgeSourceNode ?: android.graphics.RenderNode("terminal-edge-source").also { edgeSourceNode = it }
        source.setPosition(0, 0, width, height)
        val frame = source.beginRecording(width, height)
        try { super.dispatchDraw(frame) } finally { source.endRecording() }
        val node = edgeBlurNode ?: android.graphics.RenderNode("terminal-bottom-blur").also {
            it.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                dp(18).toFloat(), dp(18).toFloat(), android.graphics.Shader.TileMode.CLAMP))
            edgeBlurNode = it
        }
        val top = (start.toInt() - dp(36)).coerceAtLeast(0)
        node.setPosition(0, top, width, height)
        val recording = node.beginRecording(width, height - top)
        try {
            recording.translate(0f, -top.toFloat())
            recording.drawRenderNode(source)
        } finally { node.endRecording() }
        val sharp = canvas.save()
        canvas.clipOutRect(0f, start, width.toFloat(), end)
        canvas.drawRenderNode(source)
        canvas.restoreToCount(sharp)
        val bottom = canvas.saveLayer(0f, start, width.toFloat(), end, null)
        canvas.clipRect(0f, start, width.toFloat(), end)
        canvas.drawRenderNode(source)
        canvas.drawRect(0f, start, width.toFloat(), height.toFloat(), edgeCut)
        // Add complementary premultiplied layers: no sharp border underneath, no opacity dip.
        val blur = canvas.saveLayer(0f, start, width.toFloat(), height.toFloat(), edgeAdd)
        canvas.drawRenderNode(node)
        canvas.drawRect(0f, start, width.toFloat(), height.toFloat(), edgeMask)
        canvas.restoreToCount(blur)
        canvas.restoreToCount(bottom)
    }
    /** The status line's +: a terminal session, or a widget. */
    /** The + on the status line: a sheet with a tab for terminal sessions and one for widgets. */
    fun showAdd() {
        releaseInput()
        ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showSheet(context, context.getString(R.string.terminal_home_add_title), 1f) { dialog -> AddSheet(dialog!!).view }
    }
    /** A bottom sheet's rows: headings, notes, tappable rows and rows that open a field. */
    private open inner class Sheet(protected val dialog: android.app.Dialog) {
        val view = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        protected val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        protected val ink = ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.dialogTextColor()
        private val face = Tuils.getTypeface(context)
        private var field: View? = null
        init { view.addView(list, LinearLayout.LayoutParams(-1, -2)) }
        protected fun text(value: String, sp: Float, alpha: Int = 0xFF, bold: Boolean = false) = TextView(context).apply {
            text = value; textSize = sp; setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, alpha))
            setTypeface(face, if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
        protected fun heading(value: String) {
            list.addView(text(value.uppercase(), 10f, bold = true).apply { letterSpacing = 0.12f; setPadding(0, dp(12), 0, dp(2)) })
        }
        protected fun note(value: String) {
            list.addView(text(value, 10f, 0xA0).apply { setPadding(0, dp(10), 0, dp(4)) })
        }
        protected fun row(name: String, description: String, tag: String? = null, enabled: Boolean = true, tap: () -> Unit): View {
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44)
                isEnabled = enabled; alpha = if (enabled) 1f else 0.45f
                if (enabled) { isClickable = true; isFocusable = true; setOnClickListener { tap() } }
                contentDescription = "$name $description"
                // A dashed line under the row only: the box's other sides sit outside it.
                background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 0x40), dp(3).toFloat(), dp(3).toFloat())
                }, -dp(2), -dp(2), -dp(2), 0)
                setPadding(dp(2), dp(4), dp(2), dp(4)) // after the background, whose negative insets would become padding
            }
            // A gap after the name, so a long one never runs into its description.
            row.addView(text(name, 13f, bold = true).apply { minWidth = dp(84) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) })
            row.addView(text(description, 11f, 0xB0).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            if (tag != null) row.addView(text(tag, 10f).apply {
                setPadding(dp(5), dp(2), dp(5), dp(2))
                background = android.graphics.drawable.GradientDrawable().apply { setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 0x80)) }
            })
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
            return row
        }
        /** A row of choices, the current one marked; tapping one applies it at once. */
        protected fun choices(name: String, options: List<String>, selected: Int, pick: (Int) -> Unit) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44); setPadding(dp(2), dp(4), dp(2), dp(4)) }
            row.addView(text(name, 13f, bold = true).apply { minWidth = dp(84) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) })
            val chips = options.mapIndexed { i, label -> TextView(context).apply { text = label } }
            fun mark(at: Int) = chips.forEachIndexed { i, chip -> ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleChoice(context, chip, i == at) }
            // Chips wrap onto more lines rather than squeezing when a list (a clock's faces) outgrows the row.
            val flow = ohi.andre.consolelauncher.presentation.SettingsPane.FlowLayout(context, dp(6))
            chips.forEachIndexed { i, chip ->
                chip.setOnClickListener { mark(i); pick(i) }
                flow.addView(chip, ViewGroup.LayoutParams(-2, -2))
            }
            row.addView(flow, LinearLayout.LayoutParams(0, -2, 1f))
            mark(selected)
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        /**
         * A row that opens a field under itself, holding [initial]; its button (or the keyboard's done) hands over what
         * was typed. [closes] shuts the sheet as it does.
         */
        protected fun fieldRow(name: String, description: String, hint: String, initial: String = "", closes: Boolean = true, submit: (String) -> Unit) {
            lateinit var row: View
            row = row(name, description) {
                val open = field
                field?.let { list.removeView(it) }; field = null
                if (open?.tag == name) return@row
                val input = EditText(context).apply {
                    this.hint = hint; setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleInput(context, this)
                    setText(initial); setSelection(initial.length)
                }
                val go = TextView(context).apply { setText(if (closes) R.string.terminal_home_add_go else R.string.terminal_home_settings_apply); ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleButton(context, this, true) }
                fun done() {
                    val value = input.text.toString().trim(); if (value.isEmpty()) return
                    // The keyboard opened for this field would otherwise stay up over home once the sheet is gone.
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
                    if (closes) dialog.dismiss() else { list.removeView(field); field = null }
                    submit(value)
                }
                go.setOnClickListener { done() }
                input.onEnter { done() }
                val box = LinearLayout(context).apply {
                    tag = name; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(8))
                    addView(input, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(go, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                }
                list.addView(box, list.indexOfChild(row) + 1); field = box
                input.requestFocus()
                input.post { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0) }
            }
        }
    }
    /**
     * The + pane: terminal sessions as rows, and widgets as cards that show each one at its tile's shape before it goes
     * on home. A preview is drawn once, live, when its card first shows, then kept as a still picture so scrolling stays
     * smooth.
     */
    private inner class AddSheet(dialog: android.app.Dialog) : Sheet(dialog) {
        private val tabs = LinearLayout(context)
        private var tab = 0
        /**
         * A card's preview: when it first scrolls into view the widget is built live, given a moment to draw, then
         * pictured and released. The picture is kept for the pane's life under [key], so coming back to it, or a tab laid
         * out again for another card's face, costs nothing.
         */
        private inner class Preview(val key: String, val frame: FrameLayout, val build: (Preview) -> Unit) {
            var release: (() -> Unit)? = null
            private var live = false
            fun start() {
                if (live || frame.childCount > 0 && release == null) return
                stills[key]?.let { still(it); return }
                live = true; release = {}
                build(this)
                frame.postDelayed({ freeze() }, PREVIEW_SETTLE_MS)
            }
            /** Pictures what the live widget drew, then lets it go. */
            private fun freeze() {
                if (!live) return
                if (frame.width > 0 && frame.height > 0) runCatching {
                    val picture = android.graphics.Bitmap.createBitmap(frame.width, frame.height, android.graphics.Bitmap.Config.ARGB_8888)
                    frame.draw(android.graphics.Canvas(picture))
                    stills[key] = picture
                }
                stop()
                stills[key]?.let(::still)
            }
            private fun still(picture: android.graphics.Bitmap) {
                frame.removeAllViews()
                frame.addView(android.widget.ImageView(context).apply { setImageBitmap(picture) }, FrameLayout.LayoutParams(-1, -1))
            }
            /** Releases a live widget that has not been pictured yet (scrolled away, tab changed, pane shut). */
            fun stop() {
                if (!live) return
                live = false; release?.invoke(); release = null; frame.removeAllViews()
            }
        }
        private val previews = ArrayList<Preview>()
        private val stills = HashMap<String, android.graphics.Bitmap>()
        private val seen = android.graphics.Rect()
        /** Each Lua widget's face picked on its card, kept across tab changes. */
        private val chosen = HashMap<String, String>()
        init {
            listOf(R.string.terminal_home_tab_session, R.string.terminal_home_tab_widget, R.string.terminal_home_tab_library).forEachIndexed { i, name ->
                tabs.addView(TextView(context).apply { setText(name); setOnClickListener { show(i) } },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
            view.addView(tabs, 0)
            (list.layoutParams as LinearLayout.LayoutParams).topMargin = dp(6)
            list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sync() }
            list.post {
                var parent = list.parent
                while (parent != null && parent !is android.widget.ScrollView) parent = parent.parent
                (parent as? android.widget.ScrollView)?.setOnScrollChangeListener { _, _, _, _, _ -> sync() }
            }
            dialog.setOnDismissListener { stopPreviews(); stills.clear() }
            show(0)
        }
        private fun stopPreviews() { previews.forEach { it.stop() }; previews.clear() }
        /** A preview is drawn once any part of its card shows; one scrolled away before it was pictured is dropped. */
        private fun sync() = previews.forEach { p -> if (p.frame.isAttachedToWindow && p.frame.width > 0 && p.frame.getLocalVisibleRect(seen)) p.start() else p.stop() }
        private fun show(tab: Int) {
            this.tab = tab
            for (i in 0 until tabs.childCount) ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleChoice(context, tabs.getChildAt(i) as TextView, i == tab)
            stopPreviews()
            list.removeAllViews()
            when (tab) {
                0 -> sessions()
                1 -> widgetList()
                else -> luaList()
            }
            list.post { sync() }
        }
        private fun sessions() {
            if (connection == null) {
                row(context.getString(R.string.terminal_home_row_setup), context.getString(R.string.terminal_home_row_setup_desc), context.getString(R.string.terminal_home_tag_open)) { dialog.dismiss(); TermuxWorkspaceActivity.open(context) }
                note(context.getString(R.string.terminal_home_add_no_termux)); return
            }
            heading(context.getString(R.string.terminal_home_add_new))
            row("shell", context.getString(R.string.terminal_home_row_shell)) { dialog.dismiss(); add("Shell", "", null) }
            row("clock", context.getString(R.string.terminal_home_row_clock)) { dialog.dismiss(); add("Clock", widgetCommand("clock", ""), null) }
            fieldRow("weather", context.getString(R.string.terminal_home_row_weather), context.getString(R.string.terminal_home_location)) { add("Weather", widgetCommand("weather", it), null) }
            fieldRow("dashboard", context.getString(R.string.terminal_home_row_dashboard), context.getString(R.string.terminal_home_location)) { add("Dashboard", widgetCommand("dashboard", it), null) }
            fieldRow("command", context.getString(R.string.terminal_home_row_command), "htop") { add("Terminal", it, null) }
            val available = windows.filter { w -> runtimes.values.none { it.target == w.first } }
            if (available.isNotEmpty()) heading(context.getString(R.string.terminal_home_add_running, available.size))
            available.forEach { (target, name) -> row(name, "", context.getString(R.string.terminal_home_tag_attach)) { dialog.dismiss(); add(name, "", target) } }
            row(context.getString(R.string.terminal_home_row_setup), context.getString(R.string.terminal_home_row_setup_desc), context.getString(R.string.terminal_home_tag_open)) { dialog.dismiss(); TermuxWorkspaceActivity.open(context) }
            note(context.getString(R.string.terminal_home_add_session_hint))
        }
        /** One home grid cell inside the pane: the pane is narrower than home, so previews keep the shape, a little smaller. */
        private fun cell() = (if (list.width > 0) list.width else context.resources.displayMetrics.widthPixels - dp(64)) / COLS
        /** Every card button is the same size, so they line up from card to card. */
        private fun button(label: String, tap: () -> Unit) = TextView(context).apply {
            text = label; ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleChoice(context, this, false)
            setPadding(0, paddingTop, 0, paddingBottom); maxLines = 1
            setOnClickListener { tap() }
        }
        /**
         * A widget's card: its live preview at [cols]×[rows] cells, then its name, what it is, its faces to pick from, and
         * what can be done with it. Narrow widgets sit beside their words, wide ones above them.
         */
        private fun card(key: String, name: String, description: String, cols: Int, rows: Int, tag: String?, faces: List<String>?, face: Int,
                         pick: ((Int) -> Unit)?, actions: List<Pair<String, () -> Unit>>, build: (Preview) -> Unit) {
            val gap = dp(8)
            // The preview only shows: touches go to the pane, so it scrolls, and a tap on a widget does nothing.
            val frame = object : FrameLayout(context) {
                override fun onInterceptTouchEvent(ev: android.view.MotionEvent) = true
                override fun onTouchEvent(event: android.view.MotionEvent) = false
            }
            previews += Preview("$key|${cols}x$rows", frame, build)
            val wide = cols > 2
            val info = LinearLayout(context).apply { orientation = VERTICAL }
            // The dropdown and the buttons are as wide as a narrow card's words column, on wide cards too.
            val controls = 2 * cell() - dp(4)
            info.addView(text(name, 13f, bold = true))
            if (description.isNotEmpty()) info.addView(text(description, 11f, 0xB0).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
            // The same order on every card: name, what it is, whether it is on home, its face, then its buttons.
            if (tag != null) info.addView(text(tag, 10f, 0xA0).apply { letterSpacing = 0.08f; setPadding(0, dp(6), 0, 0) })
            if (faces != null && faces.size > 1 && pick != null) {
                info.addView(faceDropdown(faces, face, pick), LinearLayout.LayoutParams(controls, -2).apply { topMargin = dp(8) })
            }
            // Button slots of one size under the dropdown, add always in the first, so nothing moves between cards.
            if (actions.isNotEmpty()) {
                val foot = LinearLayout(context).apply { weightSum = CARD_SLOTS.toFloat() }
                val slot = (controls - (CARD_SLOTS - 1) * dp(CARD_GAP_DP)) / CARD_SLOTS - dp(4)
                actions.take(CARD_SLOTS).forEachIndexed { i, (label, tap) ->
                    // A word too long for its slot is set a little smaller rather than cut.
                    val b = button(label, tap).apply { val w = paint.measureText(label); if (w > slot) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSize * slot / w) }
                    foot.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(CARD_GAP_DP) })
                }
                info.addView(foot, LinearLayout.LayoutParams(controls, -2).apply { topMargin = dp(8) })
            }
            val card = LinearLayout(context).apply {
                orientation = if (wide) VERTICAL else HORIZONTAL
                background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 0x40), dp(3).toFloat(), dp(3).toFloat())
                }, -dp(2), -dp(2), -dp(2), 0)
                setPadding(0, dp(10), 0, dp(12)) // after the background, whose negative insets would become padding
            }
            val c = cell()
            card.addView(frame, LinearLayout.LayoutParams(cols * c - gap, rows * c - gap))
            card.addView(info, if (wide) LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                else LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            list.addView(card, LinearLayout.LayoutParams(-1, -2))
        }
        /** The face in use, slim and outlined; a tap lists the faces under it, the current one marked. */
        private fun faceDropdown(faces: List<String>, face: Int, pick: (Int) -> Unit): View {
            // Framed like the buttons and the list it opens: one frame style across the card.
            val drop = TextView(context).apply {
                text = faces[face] + "  ▾"; maxLines = 1
                ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleChoice(context, this, false)
                contentDescription = context.getString(R.string.terminal_home_face_pick, faces[face])
            }
            drop.setOnClickListener {
                val items = LinearLayout(context).apply {
                    orientation = VERTICAL; setPadding(0, dp(4), 0, dp(4))
                    background = ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.rect(context,
                        ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.color(Theme.dialog_panel_background_color), ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.borderColor(), 1.25f)
                }
                val popup = android.widget.PopupWindow(items, maxOf(drop.width, dp(140)), ViewGroup.LayoutParams.WRAP_CONTENT, true)
                faces.forEachIndexed { i, name ->
                    items.addView(TextView(context).apply {
                        text = name; textSize = 12f; typeface = Tuils.getTypeface(context)
                        ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleListItem(context, this, i == face)
                        setPadding(dp(10), dp(8), dp(10), dp(8)); minHeight = dp(36)
                        setOnClickListener { popup.dismiss(); if (i != face) pick(i) }
                    }, LinearLayout.LayoutParams(-1, -2))
                }
                popup.elevation = dp(6).toFloat()
                popup.showAsDropDown(drop, 0, dp(2))
            }
            return drop
        }
        /** Making a widget starts at the top of both the widget and library tabs, above everything you can add. */
        private fun makeYourOwn() {
            row(context.getString(R.string.widget_creator_new_widget), context.getString(R.string.widget_pane_create_hint)) {
                dialog.dismiss()
                ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.open(context, null, ohi.andre.consolelauncher.managers.lua.WidgetPlacement.TERMINAL)
            }
        }
        private fun widgetList() {
            makeYourOwn()
            val kinds = MonoLayout.Kind.values().filter { it != MonoLayout.Kind.TERM }
            val onHome = widgets.values.map { it.kind }.toSet()
            heading(context.getString(R.string.terminal_home_add_built_in, kinds.size))
            kinds.forEach { kind ->
                val here = kind in onHome
                // A built-in panel goes on home once: one already there shows, but cannot be added again.
                card("built-in:${kind.key}", kind.key, widgetDescription(kind), kind.columns, kind.rows,
                    if (here) context.getString(R.string.terminal_home_tag_on_home) else null, null, 0, null,
                    if (here) emptyList() else listOf(context.getString(R.string.terminal_home_action_add) to { dialog.dismiss(); addWidget(kind) })) { p ->
                    val kit = kit; val host = panelHost
                    val panel = if (kit == null || host == null) null else runCatching { MonoPanel.create(kind, kit, host) }.getOrNull()
                    if (kit != null && panel != null) {
                        p.frame.addView(dressPanel(kind, panel, kit), FrameLayout.LayoutParams(-1, -1))
                        runCatching { panel.refresh() }
                        p.release = { panel.release() }
                    }
                }
            }
            note(context.getString(R.string.terminal_home_add_widget_hint))
        }
        /** The library: your own Lua first, then the widgets that ship with Re:TUI, always listed. */
        private fun luaList() {
            val bundled = BundledWidgets.entries(context)
            val shipped = bundled.map { it.id }.toSet()
            val own = LuaWidgetManager.listIds().filterNotNull().filter { it !in shipped && LuaWidgetManager.getScriptType(it) != "app" }
            makeYourOwn()
            if (bundled.isEmpty() && own.isEmpty()) { note(context.getString(R.string.terminal_home_library_empty)); return }
            // Your own come first: they are what you came for after making one.
            if (own.isNotEmpty()) heading(context.getString(R.string.terminal_home_add_yours, own.size))
            own.forEach { id ->
                val name = LuaWidgetManager.getName(id) ?: id
                val edit = listOf(context.getString(R.string.terminal_home_action_edit) to { dialog.dismiss(); ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.edit(context, id) },
                    context.getString(R.string.terminal_home_action_delete) to {
                        ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showConfirm(context, context.getString(R.string.widget_creator_delete_widget),
                            context.getString(R.string.widget_creator_delete_widget_ask, name), context.getString(R.string.widget_creator_delete),
                            context.getString(R.string.widget_creator_stay)) { LuaWidgetManager.delete(id); show(2) }
                    })
                luaCard(id, name, id, LuaWidgetManager.readScript(id).orEmpty(), edit) { true }
            }
            if (bundled.isNotEmpty()) heading(context.getString(R.string.terminal_home_add_retui, bundled.size))
            bundled.forEach { entry ->
                val state = BundledWidgets.state(context, entry)
                val installed = state != BundledWidgets.State.NOT_INSTALLED
                val update = state == BundledWidgets.State.UPDATE || state == BundledWidgets.State.EDITED_UPDATE
                val permissions = LuaWidgetManager.requiredPermissions(entry.script).filterNotNull()
                // What an update does comes first: losing your edits must not be cut off.
                val description = listOfNotNull(
                    when (state) {
                        BundledWidgets.State.UPDATE -> context.getString(R.string.terminal_home_bundled_update)
                        BundledWidgets.State.EDITED_UPDATE -> context.getString(R.string.terminal_home_bundled_update_edited)
                        else -> null
                    },
                    entry.description,
                    context.getString(R.string.terminal_home_bundled_permissions, permissions.joinToString(", ")).takeIf { !installed && permissions.isNotEmpty() }
                ).joinToString(" · ")
                fun install(): Boolean {
                    val result = runCatching { BundledWidgets.install(context, entry) }
                    result.exceptionOrNull()?.let { android.widget.Toast.makeText(context, it.message, android.widget.Toast.LENGTH_LONG).show(); return false }
                    luaTiles.values.filter { it.view.widgetId == entry.id }.forEach { it.view.resume() }
                    return true
                }
                val extra = if (update) listOf(context.getString(R.string.terminal_home_tag_update) to { if (install()) show(2) }) else emptyList()
                luaCard(entry.id, entry.name, description, if (installed) LuaWidgetManager.readScript(entry.id).orEmpty() else entry.script, extra) {
                    installed || install()
                }
            }
            note(context.getString(R.string.terminal_home_add_lua_hint))
        }
        /**
         * A Lua widget's card: previewed with sample data, its faces as chips (a face the script marks wide previews and
         * goes on home at 4×2), and add, which may stay on offer while one is on home: two copies can wear different faces.
         */
        private fun luaCard(id: String, name: String, description: String, script: String, extra: List<Pair<String, () -> Unit>>, ready: () -> Boolean) {
            val face = LuaWidgetManager.options(script).firstOrNull { it.key == "face" && it.choices != null }
            val faces = face?.choices
            val current = chosen[id]?.takeIf { faces?.contains(it) == true } ?: face?.default
            val wide = WIDE_HEADER.find(script)?.groupValues?.get(1)?.split('|')?.map { it.trim() }.orEmpty()
            val size = SIZE_HEADER.find(script)?.groupValues?.takeIf { it[1] != "1" || it[2] != "1" }
            val cols = if (current != null && current in wide) 4 else size?.get(1)?.toInt() ?: 2
            val rows = size?.get(2)?.toInt() ?: 2
            val bare = BARE_HEADER.containsMatchIn(script)
            val options = if (current != null) mapOf("face" to current) else emptyMap()
            val here = luaTiles.values.any { it.view.widgetId == id }
            card("lua:$id:${current.orEmpty()}:${script.hashCode()}", name, description, cols, rows, if (here) context.getString(R.string.terminal_home_tag_on_home) else null,
                faces, faces?.indexOf(current)?.coerceAtLeast(0) ?: 0, { i ->
                    chosen[id] = faces!![i]
                    // A face of another width changes the card's shape: the tab is laid out again where it was.
                    val scroll = generateSequence(list.parent) { it.parent }.firstOrNull { it is android.widget.ScrollView } as? android.widget.ScrollView
                    val y = scroll?.scrollY ?: 0
                    show(2); scroll?.post { scroll.scrollTo(0, y) }
                },
                listOf(context.getString(R.string.terminal_home_action_add) to { if (ready()) { dialog.dismiss(); addLua(id, options, cols, rows) } }) + extra) { p ->
                val tile = TerminalLuaTile(context, id, script) { luaTheme() }
                tile.options = options
                tile.chipKit = { kit }
                p.frame.addView(kit?.takeIf { !bare }?.let { named(it, name, tile) } ?: tile, FrameLayout.LayoutParams(-1, -1))
                tile.start(cols, rows)
                p.release = { tile.release() }
            }
        }
    }
    private fun widgetDescription(kind: MonoLayout.Kind) = context.getString(when (kind) {
        MonoLayout.Kind.SCENE -> R.string.terminal_home_widget_scene
        MonoLayout.Kind.CLOCK -> R.string.terminal_home_widget_clock
        MonoLayout.Kind.APPS -> R.string.terminal_home_widget_apps
        MonoLayout.Kind.MEDIA -> R.string.terminal_home_widget_media
        MonoLayout.Kind.QUICK -> R.string.terminal_home_widget_quick
        MonoLayout.Kind.TASKS -> R.string.terminal_home_widget_tasks
        MonoLayout.Kind.NEXT -> R.string.terminal_home_widget_next
        MonoLayout.Kind.ALERTS -> R.string.terminal_home_widget_alerts
        MonoLayout.Kind.READ -> R.string.terminal_home_widget_read
        MonoLayout.Kind.TERM, MonoLayout.Kind.LUA -> R.string.terminal_home_add_session
    })
    /** A held tile's own settings, from the edit bar: changes apply at once and the sheet stays open. */
    private fun showSettings(id: String) {
        val title = runtimes[id]?.title ?: widgets[id]?.kind?.key ?: luaTiles[id]?.view?.title ?: return
        ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showSheet(context, context.getString(R.string.terminal_home_settings_title, title)) { dialog ->
            SettingsSheet(dialog!!, id).view
        }
    }
    private inner class SettingsSheet(dialog: android.app.Dialog, private val id: String) : Sheet(dialog) {
        init {
            runtimes[id]?.let(::session) ?: widgets[id]?.let(::widget) ?: luaTiles[id]?.let(::lua)
        }
        private fun lua(l: LuaRuntime) {
            heading(context.getString(R.string.terminal_home_settings_widget))
            note(context.getString(R.string.terminal_home_lua_settings_desc, l.view.widgetId))
            fun set(key: String, value: String) { l.view.options = l.view.options + (key to value); save() }
            LuaWidgetManager.options(LuaWidgetManager.readScript(l.view.widgetId)).forEach { option ->
                val current = l.view.options[option.key] ?: option.default
                val choices = option.choices
                if (choices != null) choices(option.key, choices, choices.indexOf(current).coerceAtLeast(0)) { i -> set(option.key, choices[i]) }
                else fieldRow(option.key, current, option.default, current, closes = false) { set(option.key, it) }
            }
            heading(context.getString(R.string.terminal_home_settings_actions))
            row(context.getString(R.string.terminal_home_edit_remove), context.getString(R.string.terminal_home_settings_remove_widget)) { dialog.dismiss(); removeLua(l) }
        }
        private fun session(r: TileRuntime) {
            val bundled = bundledWidget(r.command)
            heading(context.getString(R.string.terminal_home_settings_session))
            fieldRow(context.getString(R.string.terminal_home_settings_name), r.title, r.title, r.title, closes = false) { value ->
                r.title = value; r.heading.text = value; save()
                refill()
            }
            when {
                bundled == null -> fieldRow(context.getString(R.string.terminal_home_settings_command),
                    r.command.ifBlank { context.getString(R.string.terminal_home_settings_shell) }, "htop", r.command, closes = false) { value ->
                    r.command = value; save(); restart(r); refill()
                }
                bundled.first != "clock" -> fieldRow(context.getString(R.string.terminal_home_settings_location), bundled.second,
                    context.getString(R.string.terminal_home_location), bundled.second, closes = false) { value ->
                    r.command = widgetCommand(bundled.first, value); save(); restart(r); refill()
                }
            }
            choices(context.getString(R.string.terminal_home_settings_height), SESSION_SIZES.map { "${it.second}" },
                SESSION_SIZES.indexOfFirst { it.second == r.tile.height }) { i -> resizeTile(r.tile, SESSION_SIZES[i]) }
            heading(context.getString(R.string.terminal_home_settings_actions))
            row(context.getString(R.string.terminal_home_settings_restart), context.getString(R.string.terminal_home_settings_restart_desc)) { restart(r) }
            row(context.getString(R.string.terminal_home_settings_termux), context.getString(R.string.terminal_home_settings_termux_desc), context.getString(R.string.terminal_home_tag_open)) {
                dialog.dismiss(); releaseInput()
                context.packageManager.getLaunchIntentForPackage("com.termux")?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            row(context.getString(R.string.terminal_home_edit_remove), context.getString(R.string.terminal_home_settings_remove_widget)) { dialog.dismiss(); remove(r) }
        }
        private fun widget(w: WidgetRuntime) {
            heading(context.getString(R.string.terminal_home_settings_widget))
            note(widgetDescription(w.kind))
            if (w.kind.sizes.size > 1) choices(context.getString(R.string.terminal_home_settings_size), w.kind.sizes.map { "${it.first}×${it.second}" },
                w.kind.sizes.indexOf(w.tile.width to w.tile.height)) { i -> resizeTile(w.tile, w.kind.sizes[i]) }
            heading(context.getString(R.string.terminal_home_settings_shared))
            note(context.getString(R.string.terminal_home_settings_shared_desc))
            sharedSettings(w.kind).forEach { (name, path) ->
                row(name, "", context.getString(R.string.terminal_home_tag_open)) {
                    dialog.dismiss(); releaseInput()
                    ohi.andre.consolelauncher.presentation.HomeEditMode.openSettingsFrom(context, path)
                }
            }
            heading(context.getString(R.string.terminal_home_settings_actions))
            row(context.getString(R.string.terminal_home_edit_remove), context.getString(R.string.terminal_home_settings_remove_widget)) { dialog.dismiss(); removeWidget(w) }
        }
        /** Redraws the sheet so rows show what was just saved. */
        private fun refill() { list.removeAllViews(); runtimes[id]?.let(::session) }
    }
    /** Where the launcher keeps the settings a widget draws from; they change Mono's panels too. */
    private fun sharedSettings(kind: MonoLayout.Kind): List<Pair<String, String>> = buildList {
        when (kind) {
            MonoLayout.Kind.APPS -> add(context.getString(R.string.terminal_home_settings_link_apps) to "apps/drawer")
            MonoLayout.Kind.MEDIA -> add(context.getString(R.string.terminal_home_settings_link_music) to "more/music")
            MonoLayout.Kind.ALERTS -> add(context.getString(R.string.terminal_home_settings_link_notifications) to "more/notifications")
            MonoLayout.Kind.NEXT -> add(context.getString(R.string.terminal_home_settings_link_calendar) to "more/calendar")
            MonoLayout.Kind.SCENE, MonoLayout.Kind.CLOCK -> add(context.getString(R.string.terminal_home_settings_link_weather) to "weather")
            else -> Unit
        }
        add(context.getString(R.string.terminal_home_settings_link_terminal) to "home/terminal")
    }
    /** The bundled clock / weather / dashboard script's mode and place, or null for anything else. */
    private fun bundledWidget(command: String): Pair<String, String>? {
        val tail = command.substringAfterLast("' retui-widget ", "").takeIf { command.startsWith("bash -c '") && it.isNotEmpty() } ?: return null
        val args = Regex("'((?:[^']|'\\\\'')*)'").findAll(tail).map { it.groupValues[1].replace("'\\''", "'") }.toList()
        return if (args.size == 2) args[0] to args[1] else null
    }
    /** Gives a tile one of its sizes, the others flowing around it in order. */
    private fun resizeTile(tile: TerminalHomeLayout.Tile, size: Pair<Int, Int>) {
        if (tile.width == size.first && tile.height == size.second) return
        if (!layout.resize(tile.id, size.first, size.second)) return
        placeTiles(); scroll.requestLayout(); save(); scheduleSync()
    }
    /** Stops what the session runs (Ctrl-C) and starts its command again, in the same tmux window. */
    private fun restart(r: TileRuntime) {
        val terminal = r.terminal
        if (r.ended || r.target == null || !r.attached || terminal == null) { reconnect(r); return }
        write(r, terminal.key("C-c"))
        write(r, ((r.command.ifBlank { "clear" }) + "\r").toByteArray(Charsets.UTF_8))
    }
    private fun addWidget(kind: MonoLayout.Kind) {
        val id = UUID.randomUUID().toString()
        kinds[id] = kind
        val tile = layout.add(id, kind.columns, kind.rows) ?: run { kinds.remove(id); Toast.makeText(context, R.string.terminal_home_full, Toast.LENGTH_SHORT).show(); return }
        layout.settle(); renderWidget(WidgetRuntime(tile, kind)); placeTiles(); save(); reveal(widgets[id]?.box)
    }
    private fun addLua(widgetId: String, options: Map<String, String> = emptyMap(), cols: Int = 2, rows: Int = 2) {
        val id = UUID.randomUUID().toString()
        luaIds[id] = widgetId
        val tile = layout.add(id, cols, rows) ?: run { luaIds.remove(id); Toast.makeText(context, R.string.terminal_home_full, Toast.LENGTH_SHORT).show(); return }
        layout.settle(); renderLua(tile, widgetId, options); placeTiles(); save(); reveal(luaTiles[id]?.box)
    }
    /**
     * A tile just added: the pane scrolls so it sits mid-screen, clear of the command bar, and it blinks twice so the eye
     * finds it. With animations off it only scrolls.
     */
    private fun reveal(view: View?) {
        view ?: return
        androidx.core.view.OneShotPreDrawListener.add(scroll) {
            val child = scroll.getChildAt(0) ?: return@add
            val rect = android.graphics.Rect(0, 0, view.width, view.height)
            runCatching { (child as ViewGroup).offsetDescendantRectToMyCoords(view, rect) }.onFailure { return@add }
            // The bar's clearance is the scroll view's bottom padding: centre in what is left above it.
            val seen = scroll.height - scroll.paddingBottom
            val y = (rect.top - (seen - rect.height()) / 2).coerceIn(0, (child.height + scroll.paddingBottom - scroll.height).coerceAtLeast(0))
            val still = android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            if (still) { scroll.scrollTo(0, y); return@add }
            scroll.smoothScrollTo(0, y)
            android.animation.ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0.2f, 1f, 0.2f, 1f).apply {
                duration = 900; startDelay = 250
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) { view.alpha = 1f }
                    override fun onAnimationCancel(a: android.animation.Animator) { view.alpha = 1f }
                })
                start()
            }
        }
    }
    private fun renderLua(tile: TerminalHomeLayout.Tile, widgetId: String, options: Map<String, String> = emptyMap()) {
        val l = LuaRuntime(tile, TerminalLuaTile(context, widgetId, null) { luaTheme() }.also { it.options = options; it.chipKit = { kit } })
        luaTiles[tile.id] = l
        board.addView(l.box)
        dressLua(l)
    }
    /** A Lua tile under its name pill, once the pill style is known. */
    private fun dressLua(l: LuaRuntime) {
        (l.view.parent as? ViewGroup)?.removeView(l.view)
        l.box.removeAllViews()
        val bare = bareScript(l).also { l.bare = it }
        l.box.addView(kit?.takeIf { !bare }?.let { named(it, l.view.title, l.view) } ?: l.view, FrameLayout.LayoutParams(-1, -1))
    }
    private fun bareScript(l: LuaRuntime) = BARE_HEADER.containsMatchIn(LuaWidgetManager.readScript(l.view.widgetId).orEmpty())
    /**
     * [content] under a name pill, as the titled panels and the sessions wear theirs, so where one tile ends and the
     * next begins reads at a glance.
     */
    private fun named(kit: MonoKit, label: String, content: View) = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(kit.tab(label), LinearLayout.LayoutParams(-2, -2))
        addView(kit.rule(), LinearLayout.LayoutParams(-1, kit.line))
        addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    /** The name pill of a built-in panel that draws no title of its own (Mono shows these bare). */
    private fun pillLabel(kind: MonoLayout.Kind): String? = when (kind) {
        MonoLayout.Kind.SCENE -> context.getString(R.string.terminal_home_pill_scene)
        MonoLayout.Kind.CLOCK -> context.getString(R.string.terminal_home_pill_clock)
        else -> null
    }
    private fun removeLua(l: LuaRuntime) {
        l.view.release()
        luaTiles.remove(l.tile.id); luaIds.remove(l.tile.id); layout.tiles.remove(l.tile); board.removeView(l.box)
        layout.settle()
        releaseInput(); save(); placeTiles()
    }
    private fun luaTheme() = homeTheme()
    private fun renderWidget(w: WidgetRuntime) {
        widgets[w.tile.id] = w
        board.addView(w.box)
        buildPanel(w)
    }
    private fun buildPanel(w: WidgetRuntime) {
        val kit = kit ?: return; val host = panelHost ?: return
        w.panel?.release(); w.box.removeAllViews()
        w.panel = runCatching { MonoPanel.create(w.kind, kit, host) }.getOrNull()?.also { panel ->
            w.box.addView(dressPanel(w.kind, panel, kit), FrameLayout.LayoutParams(-1, -1))
            runCatching { panel.refresh() }
        }
    }
    /** A built-in panel as home shows it: under its name pill, or with the name leading its own chip. */
    private fun dressPanel(kind: MonoLayout.Kind, panel: MonoPanel, kit: MonoKit): View {
        val label = pillLabel(kind)
        val chip = panel.chip
        val row = chip?.parent as? LinearLayout
        if (label != null && chip != null && row != null) {
            // A panel with its own chip (the clock's date) wears the name as the chip's first segment, as a
            // session's pill shows its title then its window: one line, two colours.
            row.addView(kit.tab(label), row.indexOfChild(chip), LinearLayout.LayoutParams(-2, -1))
            PowerlinePill.terminal(chip, ThemeColorResolver.color(Theme.terminal_pill2_color), notched = true)
            (chip.layoutParams as? LinearLayout.LayoutParams)?.marginStart = -dp(5)
        }
        return if (label != null && (chip == null || row == null)) named(kit, label, panel.view) else panel.view
    }
    private fun removeWidget(w: WidgetRuntime) {
        w.panel?.release(); w.panel = null
        widgets.remove(w.tile.id); kinds.remove(w.tile.id); layout.tiles.remove(w.tile); board.removeView(w.box)
        layout.settle()
        releaseInput(); save(); placeTiles()
    }
    /**
     * Gives the widgets their data: Mono's panel source, and where a panel puts text for the command line. Their colours
     * follow the Terminal theme.
     */
    fun setPanels(source: MonoHomeView.Source, prefill: (String) -> Unit) {
        // Panels scroll themselves first (the apps list runs long) and hand the rest of a drag on to the page.
        panelHost = MonoPanelHost(source, panelState, prefill, panelsScroll = true)
        rebuildKit()
    }
    /** The Terminal theme's background made solid enough to read over the wallpaper: widgets and the edit bar sit on it. */
    private fun paper() = homeTheme().bg
    private fun rebuildKit() {
        // Widgets look like the sessions beside them: no box of their own, titles in the session's pill. Buttons and
        // badges inside them wear the launcher's own borders (dashed or solid, radius, colour, frame packs).
        val borderColor = ohi.andre.consolelauncher.managers.settings.AppearanceSettings.terminalBorderColor()
        val radius = Tuils.dpToPx(context, ohi.andre.consolelauncher.managers.settings.AppearanceSettings.moduleCornerRadius().toFloat())
        val dashed = ohi.andre.consolelauncher.managers.settings.AppearanceSettings.dashedBorders()
        val face = Tuils.getTypeface(context) ?: android.graphics.Typeface.MONOSPACE
        kit = MonoKit(context, fg or 0xFF000000.toInt(), paper(), face, MonoKit.Chrome(
            border = { fill -> TerminalBorderRuntime.panelDrawablePx(context, fill, borderColor, 1.5f, radius, dashed, cyberdeckNotch = false) },
            pill = { pill ->
                // The same face and size as a session's title pill.
                pill.typeface = face; pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, PILL_SP)
                PowerlinePill.terminal(pill, ThemeColorResolver.color(Theme.terminal_pill_color), notched = false)
            }), textSp = TERMINAL_TEXT_SP)
        widgets.values.forEach(::buildPanel)
        luaTiles.values.forEach { it.view.refreshTheme(); dressLua(it) }
    }
    /** New data for the widgets (weather, music, notifications…). */
    fun refreshWidgets() = widgets.values.forEach { w -> runCatching { w.panel?.refresh() } }
    private fun widgetCommand(mode: String, location: String): String {
        val source = context.assets.open("terminal-widgets/dashboard.sh").bufferedReader().use { it.readText() }
        return TerminalWidgetCommand.create(source, mode, location)
    }
    private fun add(title: String, command: String, target: String?) {
        val tile = layout.add(UUID.randomUUID().toString(), COLS, 4) ?: run { Toast.makeText(context, R.string.terminal_home_full, Toast.LENGTH_SHORT).show(); return }
        layout.settle(); render(TileRuntime(tile, title, command, target)); placeTiles(); save(); connectTiles(); reveal(runtimes[tile.id]?.panel)
    }
    fun refreshAppearance() {
        // One pane: the wallpaper and the Terminal overlay show through; only the sessions draw their own background.
        background = null
        status.setTextColor(fg)
        runtimes.values.forEach(::styleTile)
        if (panelHost != null) rebuildKit()
        refreshKeys()
        RetuiThemeBridge.applyToKeyboardInput(input, TermuxBridgeManager.TERMUX_HOME, "termux")
        if (input.hasFocus()) RetuiThemeBridge.sendToKeyboard(context,input,TermuxBridgeManager.TERMUX_HOME,"termux")
    }

    private fun styleTile(r: TileRuntime) {
        r.heading.text = r.title; r.heading.typeface = Tuils.getTypeface(context)
        r.heading.gravity = Gravity.CENTER_VERTICAL; r.heading.maxLines = 1
        // The pills hug their text: no font padding and only a sliver above and below.
        for (pill in listOf(r.heading, r.window)) {
            pill.includeFontPadding = false; pill.setPadding(0, dp(2), 0, dp(2))
            pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, PILL_SP)
        }
        PowerlinePill.terminal(r.heading, ThemeColorResolver.color(Theme.terminal_pill_color), notched = false)
        r.window.typeface = Tuils.getTypeface(context); r.window.gravity = Gravity.CENTER_VERTICAL; r.window.maxLines = 1
        PowerlinePill.terminal(r.window, ThemeColorResolver.color(Theme.terminal_pill2_color), notched = true)
        r.done.setText(R.string.mono_term_done); r.done.typeface = Tuils.getTypeface(context); r.done.gravity = Gravity.CENTER_VERTICAL
        r.done.includeFontPadding = false; r.done.setPadding(0, dp(2), 0, dp(2))
        PowerlinePill.fill(r.done, ThemeColorResolver.color(Theme.terminal_pill_color))
        showWindow(r)
        // One pane: no tile background or frame, the session sits straight on the pane.
        r.panel.background = null; r.panel.foreground = null
        r.grid.updateThemeColors(fg, bg, accent)
        r.grid.setTerminalTypeface(Tuils.getTypeface(context)); r.grid.setTerminalTextSizeSp(LauncherFontScale.terminalTextSizeSp())
    }

    private fun render(r: TileRuntime) {
        runtimes[r.tile.id] = r
        styleTile(r)
        r.panel.addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(r.heading, LayoutParams(-2, -2))
            // The notch tucks under the title's chevron, as in a powerline prompt.
            addView(r.window, LayoutParams(-2, -2).apply { marginStart = -dp(5) })
            addView(View(context), LayoutParams(0, 0, 1f))
            addView(r.done, LayoutParams(-2, -2))
        }, LayoutParams(-1, -2).apply { bottomMargin = dp(4) }); r.panel.addView(r.grid, LayoutParams(-1, 0, 1f))
        fun bindGesture(view: View, editOnLongPress: Boolean, tap: () -> Unit) {
            val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true
                override fun onSingleTapUp(e: MotionEvent): Boolean { tap(); return true }
                override fun onLongPress(e: MotionEvent) { if (editOnLongPress) arrange(r.tile.id) }
            })
            ohi.andre.consolelauncher.managers.modes.HomeDoubleTap.markControl(view)
            view.setOnTouchListener { _, event ->
                detector.onTouchEvent(event)
                true
            }
        }
        // A long press on the terminal selects text; the tile menu stays on its heading.
        bindGesture(r.heading, true) { if (r.ended || connection == null) reconnect(r) }
        bindGesture(r.grid, false) { activate(r) }
        r.done.setOnClickListener { releaseInput() }
        r.grid.onPasteText = { text -> r.terminal?.paste(text) }
        r.grid.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val geometry = cols(r) to rows(r)
            if (geometry != r.lastGeometry) {
                scheduleSync()
            }
        }
        board.addView(r.panel)
    }
    /** Takes a session off the pane for good. */
    private fun remove(r: TileRuntime) {
        if (active === r || lifted === r) releaseInput()
        detach(r); if (creating == r.tile.id) creating = null
        runtimes.remove(r.tile.id); layout.tiles.remove(r.tile); board.removeView(r.panel)
        layout.settle()
        chooser.visibility = GONE; save(); placeTiles(); scheduleSync()
    }
    private fun reconnect(r: TileRuntime) {
        if (r.target !in windows.map { it.first }) { r.target = null; r.ended = false }
        // While disconnected the window list is stale; the fresh one decides in onReady whether this tile needs a new shell.
        reconnectAsked += r.tile.id
        pause(); resume()
    }
    /**
     * A held tile's menu, as Mono's: its sizes, moving it up or down the order, its settings, and remove. Tiles
     * flow in order, so moving and resizing never leave gaps, and the two halves sideways follow the same order.
     */
    private fun arrange(id: String) {
        val it = item(id) ?: return
        val kit = kit ?: run { showSettings(id); return }
        releaseInput()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val rows = ArrayList<View>()
        fun heading(label: String) {
            rows += View(context).apply { setBackgroundColor(kit.dim) }.also { v -> v.tag = "rule" }
            if (label.isNotEmpty()) rows += kit.text(label, MonoKit.SMALL_SP, kit.dim).apply { setPadding(dp(6), dp(4), dp(6), dp(2)) }
        }
        fun choice(label: String, current: Boolean = false, run: () -> Unit) {
            rows += LinearLayout(context).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(5), dp(6), dp(5))
                addView(kit.text((if (current) "> " else "  ") + label, color = if (current) kit.dim else kit.ink), LayoutParams(0, -2, 1f))
                if (!current) { kit.pressable(this, framed = false); setOnClickListener { chooser.visibility = GONE; run() } }
            }
        }
        val sizes = if (id in luaIds) (MENU_LUA_SIZES + (it.tile.width to it.tile.height)).distinct().sortedWith(compareBy({ s -> s.second }, { s -> s.first })) else it.sizes
        if (sizes.size > 1) {
            heading(context.getString(R.string.mono_menu_size))
            sizes.forEach { size -> choice("${size.first}×${size.second}", it.tile.width == size.first && it.tile.height == size.second) { resizeTile(it.tile, size) } }
        }
        val up = layout.canMove(id, -1); val down = layout.canMove(id, 1)
        if (up || down) {
            heading(context.getString(R.string.mono_menu_move))
            if (up) choice(context.getString(R.string.mono_move_up)) { moveTile(id, -1) }
            if (down) choice(context.getString(R.string.mono_move_down)) { moveTile(id, 1) }
        }
        heading("")
        choice(context.getString(R.string.terminal_home_edit_settings)) { showSettings(id) }
        luaTiles[id]?.view?.widgetId?.takeIf { w -> ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.editable(context, w) }?.let { w ->
            choice(context.getString(R.string.terminal_home_action_edit)) { ohi.andre.consolelauncher.commands.tuixt.WidgetCreatorActivity.edit(context, w) }
        }
        choice(context.getString(R.string.terminal_home_edit_remove)) { runtimes[id]?.let(::remove) ?: widgets[id]?.let(::removeWidget) ?: luaTiles[id]?.let(::removeLua) }
        val list = LinearLayout(context).apply {
            orientation = VERTICAL; background = kit.box(); isClickable = true
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(kit.text("${it.title} · ${it.tile.width}×${it.tile.height}"), LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
            rows.forEach { row ->
                if (row.tag == "rule") addView(row, LayoutParams(-1, maxOf(1, dp(1))).apply { topMargin = dp(8) })
                else addView(row, LayoutParams(-1, -2))
            }
        }
        chooser.removeAllViews()
        chooser.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) },
            FrameLayout.LayoutParams(if (sideways()) dp(360) else -1, -2, Gravity.CENTER).apply { setMargins(dp(32), dp(32), dp(32), dp(32)) })
        chooser.visibility = VISIBLE
    }
    private fun moveTile(id: String, by: Int) {
        if (!layout.move(id, by)) return
        placeTiles(); save(); scheduleSync()
    }
    /** A widget's frame: a long press anywhere in it starts arranging, even over the panel's own buttons. */
    private inner class HoldFrame(private val onHold: () -> Unit) : FrameLayout(context) {
        private var downX = 0f; private var downY = 0f; private var held = false
        private val hold = Runnable { held = true; onHold() }
        // The hold is timed here, where every event of the gesture passes, rather than in onInterceptTouchEvent: once
        // the pane's scroll takes a gesture over a widget that does not take touches itself, interception is never
        // asked again, and the hold would fire mid-scroll.
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { held = false; downX = e.x; downY = e.y; postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.x - downX, e.y - downY) > ViewConfiguration.get(context).scaledTouchSlop) removeCallbacks(hold)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
            }
            return super.dispatchTouchEvent(e)
        }
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean = held
        // Claims a touch nothing inside took, so its moves and cancel still come through here.
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) held = false
            return true
        }
        // A panel scrolling its own list is not a hold.
        override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
            if (disallow) removeCallbacks(hold)
            super.requestDisallowInterceptTouchEvent(disallow)
        }
    }

    /**
     * A phone held sideways, as Mono judges it: the pane then shows the grid as two halves side by side, each the
     * portrait grid's 4 columns, so tiles keep their portrait size instead of doubling.
     */
    private fun sideways() = ohi.andre.consolelauncher.presentation.DualScreen.splitsPages(this)
    private fun cellWidth() = (board.width.coerceAtLeast(dp(300)) / (if (sideways()) COLS * 2f else COLS.toFloat()))
    /** Square cells, as on Mono's grid, so its panels keep their shapes. */
    private fun cellHeight() = cellWidth()
    /** Every tile at its place on the grid; the pane scrolls through them. */
    private fun placeTiles() {
        val cw = cellWidth(); val ch = cellHeight(); val gap = dp(8)
        // Sideways, the tiles are dealt into the two halves.
        val halves = sideways()
        val spots = if (halves) halfSpots(cw, ch)
            else layout.tiles.associate { it.id to (it.x * cw to it.y * ch) }
        var bottom = 0f
        layout.tiles.forEach { tile ->
            val (left, top) = spots[tile.id] ?: return@forEach
            bottom = maxOf(bottom, top + tile.height * ch)
            val it = item(tile.id) ?: return@forEach
            if (runtimes[tile.id]?.let { r -> r === lifted } == true) return@forEach
            it.view.translationX = 0f; it.view.translationY = 0f
            it.view.layoutParams = FrameLayout.LayoutParams((tile.width * cw).roundToInt() - gap, (tile.height * ch).roundToInt() - gap).apply {
                leftMargin = left.roundToInt() + gap / 2; topMargin = top.roundToInt() + gap / 2
            }
            luaTiles[tile.id]?.let { l -> (tile.width to tile.height).takeIf { size -> size != l.started }?.let { size -> l.started = size; l.view.start(size.first, size.second) } }
        }
        val boardHeight = bottom.roundToInt()
        if (board.minimumHeight != boardHeight) board.minimumHeight = boardHeight
        if (board.layoutParams?.height != boardHeight) {
            board.layoutParams = (board.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-1, boardHeight)).apply { height = boardHeight }
        }
    }

    /**
     * Sideways, where each tile goes, as Mono splits a page into halves: in saved order, runs of rows no tile
     * crosses fill the left half, then the right, about a screen at a time; the next band starts under both, so no
     * tile is ever cut in two.
     */
    private fun halfSpots(cw: Float, ch: Float): Map<String, Pair<Float, Float>> {
        val blocks = mutableListOf<MutableList<TerminalHomeLayout.Tile>>()
        var end = -1
        for (t in layout.tiles.sortedWith(compareBy({ it.y }, { it.x }))) {
            if (blocks.isEmpty() || t.y >= end) blocks += mutableListOf(t) else blocks.last() += t
            end = maxOf(end, t.y + t.height)
        }
        val screen = (scroll.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels).toFloat().coerceAtLeast(ch)
        var bandTop = 0f
        val sideTop = floatArrayOf(0f, 0f)
        var side = 0
        fun fits(s: Int, h: Float) = sideTop[s] == bandTop || sideTop[s] - bandTop + h <= screen
        val spots = HashMap<String, Pair<Float, Float>>()
        for (block in blocks) {
            val first = block.minOf { it.y }
            val h = (block.maxOf { it.y + it.height } - first) * ch
            if (side == 0 && !fits(0, h)) side = 1
            if (side == 1 && !fits(1, h)) { bandTop = maxOf(sideTop[0], sideTop[1]); sideTop.fill(bandTop); side = 0 }
            block.forEach { t -> spots[t.id] = (side * COLS + t.x) * cw to sideTop[side] + (t.y - first) * ch }
            sideTop[side] += h
        }
        return spots
    }

    private var header: View? = null

    private fun showWindow(r: TileRuntime) {
        r.window.text = r.target.orEmpty()
        r.window.visibility = if (r.target.isNullOrEmpty()) GONE else VISIBLE
    }

    /** The launcher's own header (its fetch) at the top of the pane, above the sessions. */
    fun setHeader(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        header = view
        column.addView(view, 0, LayoutParams(-1, -2))
        board.post { placeTiles() }
    }
    private fun save() {
        val array = JSONArray()
        layout.tiles.forEach { tile ->
            val o = JSONObject().put("id", tile.id).put("x", tile.x).put("y", tile.y).put("w", tile.width).put("h", tile.height).put("g", COLS)
            runtimes[tile.id]?.let { r -> o.put("title", r.title).put("command", r.command).put("target", r.target).put("ended", r.ended) }
            widgets[tile.id]?.let { w -> o.put("widget", w.kind.key) }
            luaTiles[tile.id]?.let { l -> o.put("lua", l.view.widgetId); if (l.view.options.isNotEmpty()) o.put("opts", JSONObject(l.view.options)) }
            array.put(o)
        }
        prefs.edit().putString("tiles", array.toString()).putBoolean("ordered", true).apply()
    }
    private fun restore() {
        val array = runCatching { JSONArray(prefs.getString("tiles", "[]")) }.getOrDefault(JSONArray())
        val saved = (0 until array.length()).mapNotNull { runCatching { array.getJSONObject(it) }.getOrNull() }
        // Sessions saved before the grid were stacked full width in order; they keep that order and about their height.
        val cellDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density / COLS
        var stackY = 0
        // Lua tiles saved at 1×1, before that size was taken away: added again at 2×1 once the rest are placed.
        val tooSmall = ArrayList<Pair<String, JSONObject>>()
        // Saved in order since tiles flow; a layout saved by dragging is read top to bottom instead.
        val ordered = prefs.getBoolean("ordered", false)
        for (o in if (ordered) saved else saved.sortedWith(compareBy({ it.optInt("y") }, { it.optInt("x") }))) runCatching {
            val id = o.getString("id")
            val tile = if (o.optInt("g") == COLS) TerminalHomeLayout.Tile(id, o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"))
            else TerminalHomeLayout.Tile(id, 0, stackY, COLS, (o.getInt("h") * OLD_ROW_DP / cellDp).roundToInt().coerceIn(SESSION_ROWS))
                .also { stackY += it.height }
            val kind = o.optString("widget").takeIf { it.isNotEmpty() }?.let { key -> MonoLayout.Kind.values().firstOrNull { it.key == key } }
            val lua = o.optString("lua").takeIf { it.isNotEmpty() }
            if (kind != null) kinds[id] = kind
            if (lua != null && tile.width == 1 && tile.height == 1) { tooSmall += id to o; return@runCatching }
            if (lua != null) luaIds[id] = lua
            // A tile this build cannot show (a kind it does not know, a session without its title) is dropped, not
            // placed as an empty block the others cannot settle past.
            val known = kind != null || lua != null || o.has("title")
            if (!known || id in runtimes || id in widgets || id in luaTiles || !layout.fits(tile)) { kinds.remove(id); luaIds.remove(id); return@runCatching }
            layout.tiles += tile
            if (kind != null) renderWidget(WidgetRuntime(tile, kind))
            else if (lua != null) renderLua(tile, lua, o.optJSONObject("opts")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } }.orEmpty())
            else render(TileRuntime(tile, o.getString("title"), o.getString("command"), o.optString("target").takeIf { it.matches(Regex("@[0-9]+")) }).apply {
                ended = o.optBoolean("ended", false)
            })
        }
        for ((id, o) in tooSmall) {
            if (id in luaTiles) continue
            val lua = o.getString("lua")
            luaIds[id] = lua
            val tile = layout.add(id, 2, 1) ?: run { luaIds.remove(id); null } ?: continue
            renderLua(tile, lua, o.optJSONObject("opts")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } }.orEmpty())
        }
        layout.settle()
        board.post { placeTiles() }
    }
}
