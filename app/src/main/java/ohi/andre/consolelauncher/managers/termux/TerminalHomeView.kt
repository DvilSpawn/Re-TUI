package ohi.andre.consolelauncher.managers.termux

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
import ohi.andre.consolelauncher.tuils.frame.FrameTarget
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
    private companion object {
        const val COLS = 4
        /** Rows a session may span. */
        val SESSION_ROWS = 1..12
        /** Heights a session can be given in its settings or by dragging its edge. */
        val SESSION_SIZES = (1..4).map { COLS to it }
        /** Saved before the grid, sessions were stacked on a 6-column board with 65dp rows. */
        const val OLD_ROW_DP = 65f
    }
    private val prefs = context.getSharedPreferences("terminal_home", Context.MODE_PRIVATE)
    /** The widget kind of each widget tile, set before its tile is placed so the grid knows its sizes. */
    private val kinds = HashMap<String, MonoLayout.Kind>()
    private val layout = TerminalHomeLayout(COLS) { tile ->
        kinds[tile.id]?.let { (tile.width to tile.height) in it.sizes }
            ?: owlSizes[tile.id]?.let { (tile.width to tile.height) in it }
            ?: (tile.width == COLS && tile.height in SESSION_ROWS)
    }
    /** An OWL widget on the grid: the bundled file it came from, its running program and its view. */
    private inner class OwlRuntime(val tile: TerminalHomeLayout.Tile, val file: String, val widget: ohi.andre.consolelauncher.owl.OwlWidget) {
        val box = HoldFrame { arrange(tile.id) }
        val view = ohi.andre.consolelauncher.owl.OwlView(context, widget, Tuils.getTypeface(context), cells = { tile.width * 6 / COLS to tile.height * 6 / COLS })
        /** The widget's screen page while it's open. */
        var screen: android.app.Dialog? = null
    }
    private val owls = linkedMapOf<String, OwlRuntime>()
    private val owlSizes = HashMap<String, List<Pair<Int, Int>>>()
    private inner class WidgetRuntime(val tile: TerminalHomeLayout.Tile, val kind: MonoLayout.Kind) {
        val box = HoldFrame { arrange(tile.id) }
        var panel: MonoPanel? = null
    }
    private val widgets = linkedMapOf<String, WidgetRuntime>()
    private var panelHost: MonoPanelHost? = null
    private var kit: MonoKit? = null
    private val panelState = HashMap<String, String>()
    private val tick = object : Runnable {
        override fun run() {
            val again = widgets.values.map { runCatching { it.panel?.tick() == true }.getOrDefault(false) }.any { it }
            main.postDelayed(this, if (again) 1000L else 15000L)
        }
    }
    /** What the grid places, sessions and widgets alike: its tile, its view, and whether it may change size. */
    private class Item(val tile: TerminalHomeLayout.Tile, val view: View, val sizes: List<Pair<Int, Int>>, val title: String) {
        /** Sides that can move: only those along which the kind has another size (Media is always 4 wide). */
        val edges: Int get() = (if (sizes.any { it.first != tile.width }) 1 or 2 else 0) or (if (sizes.any { it.second != tile.height }) 4 or 8 else 0)
        val resizable get() = edges != 0
    }
    private fun item(id: String?): Item? = runtimes[id]?.let { Item(it.tile, it.panel, SESSION_SIZES, it.title) }
        ?: widgets[id]?.let { Item(it.tile, it.box, it.kind.sizes, it.kind.key) }
        ?: owls[id]?.let { Item(it.tile, it.box, owlSizes[id].orEmpty(), it.widget.program.name) }
    /** Shown while a tile is held: what it is, and remove / done. */
    private val editBar = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = GONE }
    private val editName = TextView(context)
    private val editRemove = TextView(context)
    private val editSettings = TextView(context)
    private val editDone = TextView(context)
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
    private var editing: String? = null
    private val editor by lazy { TileEditor().apply { visibility = GONE } }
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
        for (v in listOf(editSettings, editRemove, editDone)) { v.includeFontPadding = false; v.setPadding(0, dp(2), 0, dp(2)); v.gravity = Gravity.CENTER_VERTICAL }
        editName.setPadding(dp(10), 0, dp(10), 0); editName.maxLines = 1; editName.ellipsize = android.text.TextUtils.TruncateAt.END
        editBar.addView(editName, LayoutParams(0, -2, 1f))
        editBar.addView(editSettings, LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        editBar.addView(editRemove, LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        editBar.addView(editDone, LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        editRemove.setText(R.string.terminal_home_edit_remove); editDone.setText(R.string.mono_term_done)
        editSettings.setText(R.string.terminal_home_edit_settings)
        editSettings.setOnClickListener { editing?.let(::showSettings) }
        editRemove.setOnClickListener { editing?.let { id -> runtimes[id]?.let(::remove) ?: widgets[id]?.let(::removeWidget) ?: owls[id]?.let(::removeOwl) } }
        editDone.setOnClickListener { releaseInput() }
        editBar.setPadding(0, dp(6), 0, dp(6))
        styleEditBar()
        column.addView(board, LayoutParams(-1, -2))
        scroll.addView(column)
        // The bar lies over the top of the pane while a tile is held, so nothing moves under the finger.
        addView(FrameLayout(context).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(editBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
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
        board.addView(editor, FrameLayout.LayoutParams(-1, -1))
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
        board.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ -> if (r - l != oldR - oldL) placeTiles() }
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
        val hadFocus = active != null || editing != null
        revealPending = false; cancelReveal()
        editor.finishGesture(); editor.visibility = GONE; editBar.visibility = GONE
        status.setText(R.string.terminal_home_hint)
        drop()
        active = null; editing = null; input.clearFocus(); input.visibility = GONE
        modifiers.clear(); refreshKeys(); onTerminalFocusChanged?.invoke(false)
        scheduleSync()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        return hadFocus
    }
    private fun activate(r: TileRuntime) {
        if (r.ended || r.target == null) return
        if (active !== r || !keyboardShown) revealPending = true
        if (active !== r) { modifiers.clear(); refreshKeys() }
        editing = null; active = r; onTerminalFocusChanged?.invoke(true); input.visibility = VISIBLE; input.showSoftInputOnFocus = true; input.requestFocus()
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
        owls.values.forEach { it.widget.start() }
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
        owls.values.forEach { it.widget.stop() }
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
        ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showSheet(context, context.getString(R.string.terminal_home_add_title)) { dialog -> AddSheet(dialog!!).view }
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
            chips.forEachIndexed { i, chip ->
                chip.setOnClickListener { mark(i); pick(i) }
                row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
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
                input.setOnEditorActionListener { _, _, _ -> done(); true }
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
    private inner class AddSheet(dialog: android.app.Dialog) : Sheet(dialog) {
        private val tabs = LinearLayout(context)
        init {
            listOf(R.string.terminal_home_tab_session, R.string.terminal_home_tab_widget, R.string.terminal_home_tab_library).forEachIndexed { i, name ->
                tabs.addView(TextView(context).apply { setText(name); setOnClickListener { show(i) } },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
            view.addView(tabs, 0)
            (list.layoutParams as LinearLayout.LayoutParams).topMargin = dp(6)
            show(0)
        }
        private fun show(tab: Int) {
            for (i in 0 until tabs.childCount) ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleChoice(context, tabs.getChildAt(i) as TextView, i == tab)
            list.removeAllViews()
            when (tab) {
                0 -> sessions()
                1 -> widgetList()
                else -> owlList()
            }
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
        private fun owlList() {
            val lib = ohi.andre.consolelauncher.owl.OwlLibrary
            val files = lib.files(context)
            val onHome = owls.values.map { it.file }.toSet()
            fun tag(file: String, size: Pair<Int, Int>) = if (file in onHome) context.getString(R.string.terminal_home_tag_on_home) else "${size.first}×${size.second}"
            heading(context.getString(R.string.terminal_home_add_library, files.size))
            files.forEach { file ->
                val program = lib.program(context, file) ?: return@forEach
                val source = lib.source(context, file).orEmpty()
                row(program.name, lib.description(program), tag(file, lib.sizes(program, COLS).first()), enabled = file !in onHome) {
                    offer(program.name, file, ohi.andre.consolelauncher.owl.OwlSupport.online(program, source), ohi.andre.consolelauncher.owl.OwlSupport.hosts(source), null)
                }
            }
            // The store, by its own categories, biggest first.
            val store = ohi.andre.consolelauncher.owl.OwlStore.entries(context)
            store.groupBy { it.category }.entries.sortedByDescending { it.value.size }.forEach { (category, entries) ->
                heading(context.getString(R.string.terminal_home_add_store, category, entries.size))
                entries.sortedBy { it.name.lowercase() }.forEach { e ->
                    row(e.name, e.description, tag(e.file, lib.sizes(e.size, e.minSize, COLS).first()), enabled = e.file !in onHome) {
                        offer(e.name, e.file, e.online, e.hosts, e)
                    }
                }
            }
            note(context.getString(R.string.terminal_home_add_library_hint, ohi.andre.consolelauncher.owl.OwlStore.PIN.take(8)))
        }
        /**
         * Adding a widget: one that goes online first says where, and adding it allows those hosts; a store widget is
         * downloaded before it's added.
         */
        private fun offer(name: String, file: String, online: Boolean, hosts: List<String>, entry: ohi.andre.consolelauncher.owl.OwlStore.Entry?) {
            fun add() {
                if (entry == null || ohi.andre.consolelauncher.owl.OwlStore.downloaded(context, file)) { allowHosts(file, hosts); dialog.dismiss(); addOwl(file); return }
                list.removeAllViews()
                note(context.getString(R.string.terminal_home_add_downloading, name))
                ohi.andre.consolelauncher.owl.OwlStore.download(context, entry) { ok ->
                    if (!dialog.isShowing) return@download
                    if (ok) { allowHosts(file, hosts); dialog.dismiss(); addOwl(file); return@download }
                    list.removeAllViews()
                    note(context.getString(R.string.terminal_home_add_download_failed, name))
                    row(context.getString(R.string.terminal_home_add_back), "") { show(2) }
                }
            }
            if (!online) { add(); return }
            list.removeAllViews()
            heading(context.getString(R.string.terminal_home_add_online, name))
            note(if (hosts.isEmpty()) context.getString(R.string.terminal_home_add_online_unknown) else context.getString(R.string.terminal_home_add_online_hosts))
            hosts.forEach { list.addView(text(it, 12f).apply { setPadding(dp(8), dp(2), 0, dp(2)) }) }
            note(context.getString(R.string.terminal_home_add_online_rest))
            row(context.getString(R.string.terminal_home_add_allow), if (hosts.isEmpty()) "" else context.getString(R.string.terminal_home_add_allow_desc)) { add() }
            row(context.getString(R.string.terminal_home_add_back), "") { show(2) }
        }
        private fun widgetList() {
            val kinds = MonoLayout.Kind.values().filter { it != MonoLayout.Kind.TERM }
            val onHome = widgets.values.map { it.kind }.toSet()
            heading(context.getString(R.string.terminal_home_add_built_in, kinds.size))
            kinds.forEach { kind ->
                val here = kind in onHome
                val tag = if (here) context.getString(R.string.terminal_home_tag_on_home) else "${kind.columns}×${kind.rows}" + if (kind.sizes.size > 1) " ↔" else ""
                row(kind.key, widgetDescription(kind), tag, enabled = !here) { dialog.dismiss(); addWidget(kind) }
            }
            note(context.getString(R.string.terminal_home_add_widget_hint))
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
        MonoLayout.Kind.TERM -> R.string.terminal_home_add_session
    })
    /** A held tile's own settings, from the edit bar: changes apply at once and the sheet stays open. */
    private fun showSettings(id: String) {
        val title = runtimes[id]?.title ?: widgets[id]?.kind?.key ?: owls[id]?.widget?.program?.name ?: return
        ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showSheet(context, context.getString(R.string.terminal_home_settings_title, title)) { dialog ->
            SettingsSheet(dialog!!, id).view
        }
    }
    private inner class SettingsSheet(dialog: android.app.Dialog, private val id: String) : Sheet(dialog) {
        init {
            runtimes[id]?.let(::session) ?: widgets[id]?.let(::widget) ?: owls[id]?.let(::owl)
        }
        private fun session(r: TileRuntime) {
            val bundled = bundledWidget(r.command)
            heading(context.getString(R.string.terminal_home_settings_session))
            fieldRow(context.getString(R.string.terminal_home_settings_name), r.title, r.title, r.title, closes = false) { value ->
                r.title = value; r.heading.text = value; editName.text = "$value · ${r.tile.width}×${r.tile.height}"; save()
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
        private fun owl(o: OwlRuntime) {
            val program = o.widget.program
            heading(context.getString(R.string.terminal_home_settings_widget))
            note(ohi.andre.consolelauncher.owl.OwlLibrary.description(program))
            val sizes = owlSizes[o.tile.id].orEmpty()
            val widths = sizes.map { it.first }.distinct().sorted(); val heights = sizes.map { it.second }.distinct().sorted()
            choices(context.getString(R.string.terminal_home_settings_width), widths.map { "$it" }, widths.indexOf(o.tile.width)) { i ->
                resizeTile(o.tile, (widths[i] to o.tile.height).takeIf { it in sizes } ?: sizes.first { it.first == widths[i] })
            }
            choices(context.getString(R.string.terminal_home_settings_height), heights.map { "$it" }, heights.indexOf(o.tile.height)) { i ->
                resizeTile(o.tile, (o.tile.width to heights[i]).takeIf { it in sizes } ?: sizes.first { it.second == heights[i] })
            }
            heading(context.getString(R.string.terminal_home_settings_actions))
            row(context.getString(R.string.terminal_home_settings_refresh), context.getString(R.string.terminal_home_settings_refresh_desc)) { o.widget.refresh() }
            val allowed = owlHosts(o.file)
            if (allowed.isNotEmpty() || o.widget.blocked.isNotEmpty()) {
                heading(context.getString(R.string.terminal_home_settings_internet))
                if (allowed.isNotEmpty()) note(context.getString(R.string.terminal_home_settings_allowed, allowed.sorted().joinToString(", ")))
                o.widget.blocked.filter { it !in allowed }.forEach { host ->
                    lateinit var r: View
                    r = row(context.getString(R.string.terminal_home_settings_allow_host), host) {
                        allowHosts(o.file, listOf(host)); o.widget.blocked.remove(host); r.visibility = View.GONE; o.widget.refresh()
                    }
                }
            }
            row(context.getString(R.string.terminal_home_edit_remove), context.getString(R.string.terminal_home_settings_remove_widget)) { dialog.dismiss(); removeOwl(o) }
            val author = program.meta["author"]?.toString() ?: o.file.substringBefore("--")
            note(context.getString(R.string.terminal_home_settings_owl_credit, program.name, author, program.meta["license"]?.toString() ?: "MIT"))
            o.widget.problem?.let { note(it) }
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
    /** Gives a tile one of its sizes, moving the others out of the way; nothing changes when it cannot fit. */
    private fun resizeTile(tile: TerminalHomeLayout.Tile, size: Pair<Int, Int>) {
        val (w, h) = size
        if (tile.width == w && tile.height == h) return
        val flow = layout.reflow(tile.copy(x = tile.x.coerceIn(0, COLS - w), width = w, height = h)) ?: run {
            Toast.makeText(context, R.string.terminal_home_full, Toast.LENGTH_SHORT).show(); return
        }
        layout.applyPlacement(layout.compact(flow))
        item(tile.id)?.let { editName.text = "${it.title} · ${tile.width}×${tile.height}" }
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
        renderWidget(WidgetRuntime(tile, kind)); placeTiles(); save()
    }
    private fun renderWidget(w: WidgetRuntime) {
        widgets[w.tile.id] = w
        board.addView(w.box)
        buildPanel(w)
    }
    private fun buildPanel(w: WidgetRuntime) {
        val kit = kit ?: return; val host = panelHost ?: return
        w.panel?.release(); w.box.removeAllViews()
        w.panel = runCatching { MonoPanel.create(w.kind, kit, host) }.getOrNull()?.also { panel ->
            w.box.addView(panel.view, FrameLayout.LayoutParams(-1, -1))
            runCatching { panel.refresh() }
        }
    }
    private fun addOwl(file: String) {
        val program = ohi.andre.consolelauncher.owl.OwlLibrary.program(context, file) ?: return
        val id = UUID.randomUUID().toString()
        val sizes = ohi.andre.consolelauncher.owl.OwlLibrary.sizes(program, COLS)
        owlSizes[id] = sizes
        val tile = layout.add(id, sizes[0].first, sizes[0].second) ?: run { owlSizes.remove(id); Toast.makeText(context, R.string.terminal_home_full, Toast.LENGTH_SHORT).show(); return }
        renderOwl(tile, file, program); placeTiles(); save()
    }
    private val owlHostPrefs get() = context.getSharedPreferences("owl_hosts", Context.MODE_PRIVATE)
    /** The hosts the person let a widget contact, kept per widget file so every tile of it shares them. */
    private fun owlHosts(file: String): Set<String> = owlHostPrefs.getStringSet(file, null).orEmpty()
    private fun allowHosts(file: String, hosts: List<String>) {
        owlHostPrefs.edit().putStringSet(file, owlHosts(file) + hosts).apply()
    }
    private fun renderOwl(tile: TerminalHomeLayout.Tile, file: String, program: dev.omalauncher.widgets.lang.Program) {
        val saved = context.getSharedPreferences("owl_widgets", Context.MODE_PRIVATE)
        // Tiles added before widgets asked keep what their source names.
        if (!owlHostPrefs.contains(file)) allowHosts(file, ohi.andre.consolelauncher.owl.OwlSupport.hosts(ohi.andre.consolelauncher.owl.OwlLibrary.source(context, file).orEmpty()))
        val o = OwlRuntime(tile, file, ohi.andre.consolelauncher.owl.OwlWidget(context, program, ::owlColor, saved, tile.id) { host -> host in owlHosts(file) })
        owls[tile.id] = o
        o.widget.onScreen = { showOwlScreen(o) }
        o.widget.onClose = { o.screen?.dismiss() }
        o.box.addView(o.view, FrameLayout.LayoutParams(-1, -1))
        board.addView(o.box)
        if (running) o.widget.start()
    }
    /** A widget's `screen { }`: its full page, for settings and detail, in a sheet over home. */
    private fun showOwlScreen(o: OwlRuntime) {
        if (o.screen?.isShowing == true) return
        releaseInput()
        val program = o.widget.program
        val title = program.screenTitle?.let { o.widget.eval(it, o.widget.root, "screen title").toString() } ?: program.name
        ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showSheet(context, title) { dialog ->
            o.screen = dialog
            val page = ohi.andre.consolelauncher.owl.OwlView(context, o.widget, Tuils.getTypeface(context), cells = { 6 to 6 }, screen = true)
            dialog!!.setOnDismissListener { page.release(); if (o.screen === dialog) o.screen = null }
            page.layoutParams = ViewGroup.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.55f).toInt())
            page
        }
    }
    private fun removeOwl(o: OwlRuntime) {
        o.screen?.dismiss()
        o.widget.release()
        context.getSharedPreferences("owl_widgets", Context.MODE_PRIVATE).edit().remove(o.tile.id).apply()
        owls.remove(o.tile.id); owlSizes.remove(o.tile.id); layout.tiles.remove(o.tile); board.removeView(o.box)
        layout.applyPlacement(layout.compact())
        releaseInput(); save(); placeTiles()
    }
    /** OWL's colour names in the Terminal theme: its ink, the pill colour as accent, the ANSI colours for the rest. */
    private fun owlColor(name: String): Int? {
        val ink = fg or 0xFF000000.toInt()
        fun ansi(i: Int) = ThemeColorResolver.ansi(i, false)
        return when (name) {
            "foreground" -> ink
            "background" -> paper()
            "accent" -> ThemeColorResolver.color(Theme.terminal_pill_color)
            "muted" -> androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 0x99)
            "surface" -> androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 0x26)
            "border" -> editAccent
            "white" -> Color.WHITE
            "black" -> Color.BLACK
            "red" -> ansi(1); "green" -> ansi(2); "yellow" -> ansi(3); "blue" -> ansi(4)
            "magenta", "purple", "pink" -> ansi(5); "cyan", "teal" -> ansi(6); "gray", "grey" -> ThemeColorResolver.ansi(0, true)
            "orange" -> androidx.core.graphics.ColorUtils.blendARGB(ansi(1), ansi(3), 0.5f)
            else -> null
        }
    }
    private fun removeWidget(w: WidgetRuntime) {
        w.panel?.release(); w.panel = null
        widgets.remove(w.tile.id); kinds.remove(w.tile.id); layout.tiles.remove(w.tile); board.removeView(w.box)
        layout.applyPlacement(layout.compact())
        releaseInput(); save(); placeTiles()
    }
    /**
     * Gives the widgets their data: Mono's panel source, and where a panel puts text for the command line. Their colours
     * follow the Terminal theme.
     */
    fun setPanels(source: MonoHomeView.Source, prefill: (String) -> Unit) {
        panelHost = MonoPanelHost(source, panelState, prefill, panelsScroll = false)
        rebuildKit()
    }
    /** The Terminal theme's background made solid enough to read over the wallpaper: widgets and the edit bar sit on it. */
    private fun paper() = ThemeColorResolver.color(Theme.workspace_output_background_color).let {
        if (Color.alpha(it) < 0xC0) androidx.core.graphics.ColorUtils.compositeColors(Color.argb(0xE0, Color.red(it), Color.green(it), Color.blue(it)), Color.BLACK) else it
    }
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
                pill.typeface = face; pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, TextView(context).textSize)
                PowerlinePill.style(pill, ThemeColorResolver.color(Theme.terminal_pill_color), notched = false)
            }))
        widgets.values.forEach(::buildPanel)
    }
    /** New data for the widgets (weather, music, notifications…). */
    fun refreshWidgets() = widgets.values.forEach { w -> runCatching { w.panel?.refresh() } }
    private fun widgetCommand(mode: String, location: String): String {
        val source = context.assets.open("terminal-widgets/dashboard.sh").bufferedReader().use { it.readText() }
        return TerminalWidgetCommand.create(source, mode, location)
    }
    private fun add(title: String, command: String, target: String?) {
        val tile = layout.add(UUID.randomUUID().toString(), COLS, 4) ?: run { Toast.makeText(context, R.string.terminal_home_full, Toast.LENGTH_SHORT).show(); return }
        render(TileRuntime(tile, title, command, target)); placeTiles(); save(); connectTiles()
    }
    fun refreshAppearance() {
        // One pane: the wallpaper and the Terminal overlay show through; only the sessions draw their own background.
        background = null
        status.setTextColor(fg)
        runtimes.values.forEach(::styleTile)
        styleEditBar()
        if (panelHost != null) rebuildKit()
        owls.values.forEach { it.view.render() }
        refreshKeys()
        RetuiThemeBridge.applyToKeyboardInput(input, TermuxBridgeManager.TERMUX_HOME, "termux")
        if (input.hasFocus()) RetuiThemeBridge.sendToKeyboard(context,input,TermuxBridgeManager.TERMUX_HOME,"termux")
    }

    private fun styleTile(r: TileRuntime) {
        r.heading.text = r.title; r.heading.typeface = Tuils.getTypeface(context)
        r.heading.gravity = Gravity.CENTER_VERTICAL; r.heading.maxLines = 1
        // The pills hug their text: no font padding and only a sliver above and below.
        for (pill in listOf(r.heading, r.window)) { pill.includeFontPadding = false; pill.setPadding(0, dp(2), 0, dp(2)) }
        PowerlinePill.style(r.heading, ThemeColorResolver.color(Theme.terminal_pill_color), notched = false)
        r.window.typeface = Tuils.getTypeface(context); r.window.gravity = Gravity.CENTER_VERTICAL; r.window.maxLines = 1
        PowerlinePill.style(r.window, ThemeColorResolver.color(Theme.terminal_pill2_color), notched = true)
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
            view.setOnTouchListener { _, event ->
                detector.onTouchEvent(event)
                if (editing == r.tile.id && event.actionMasked != MotionEvent.ACTION_DOWN) editor.touch(event)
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
        layout.applyPlacement(layout.compact())
        editing = null; save(); placeTiles(); scheduleSync()
    }
    private fun reconnect(r: TileRuntime) {
        editing = null
        if (r.target !in windows.map { it.first }) { r.target = null; r.ended = false }
        // While disconnected the window list is stale; the fresh one decides in onReady whether this tile needs a new shell.
        reconnectAsked += r.tile.id
        pause(); resume()
    }
    /** Holds a tile: the grid shows, the tile can be dragged (and resized, if its kind allows), the bar offers remove. */
    private fun arrange(id: String) {
        val it = item(id) ?: return
        releaseInput(); editing = id
        editName.text = "${it.title} · ${it.tile.width}×${it.tile.height}"
        // A session can also be reconnected from here: tapping its title does that too.
        editBar.visibility = VISIBLE
        editor.visibility = VISIBLE; editor.bringToFront(); placeTiles()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
    private fun styleEditBar() {
        editBar.setBackgroundColor(paper())
        editName.setTextColor(fg); editName.typeface = Tuils.getTypeface(context)
        for (v in listOf(editSettings, editRemove, editDone)) v.typeface = Tuils.getTypeface(context)
        PowerlinePill.fill(editRemove, ThemeColorResolver.color(Theme.terminal_pill2_color))
        PowerlinePill.fill(editSettings, ThemeColorResolver.color(Theme.terminal_pill2_color))
        PowerlinePill.fill(editDone, ThemeColorResolver.color(Theme.terminal_pill_color))
    }
    /** A widget's frame: a long press anywhere in it starts arranging, even over the panel's own buttons. */
    private inner class HoldFrame(private val onHold: () -> Unit) : FrameLayout(context) {
        private var downX = 0f; private var downY = 0f; private var held = false
        private val hold = Runnable { held = true; onHold() }
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { held = false; downX = e.x; downY = e.y; postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.x - downX, e.y - downY) > ViewConfiguration.get(context).scaledTouchSlop) removeCallbacks(hold)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
            }
            return held
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) held = false
            return held
        }
        // A panel scrolling its own list is not a hold.
        override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
            if (disallow) removeCallbacks(hold)
            super.requestDisallowInterceptTouchEvent(disallow)
        }
    }

    /** Dashboard-owned editing layer keeps gestures out of terminal input. */
    private inner class TileEditor : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private var origin: TerminalHomeLayout.Tile? = null
        private var preview: TerminalHomeLayout.Tile? = null
        private var original = emptyList<TerminalHomeLayout.Tile>()
        private var flow = emptyList<TerminalHomeLayout.Tile>()
        val previewBottom get() = flow.maxOfOrNull { it.y + it.height } ?: 0
        fun previewTile(id: String) = if (dragging && edges == 0) flow.firstOrNull { it.id == id } else null
        private var startX = 0f; private var startY = 0f
        private var fingerX = 0f; private var fingerY = 0f
        private var scrollStart = 0
        private var edges = 0
        private var dragging = false
        private var held = false
        private var edgeStep = 0
        private val edgeScroll = object : Runnable {
            override fun run() {
                if (!held || edgeStep == 0) return
                scroll.scrollBy(0, edgeStep)
                updateGesture(); postDelayed(this, 16)
            }
        }
        private fun rect(t: TerminalHomeLayout.Tile) = android.graphics.RectF(
            t.x * cellWidth() + dp(4), t.y * cellHeight() + dp(4),
            (t.x + t.width) * cellWidth() - dp(4), (t.y + t.height) * cellHeight() - dp(4))
        private fun stroke(canvas: android.graphics.Canvas, r: android.graphics.RectF, color: Int, thickness: Int) {
            paint.color = color; paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = dp(thickness).toFloat()
            canvas.drawRect(r, paint)
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            val selected = item(editing) ?: return
            val cw = cellWidth(); val ch = cellHeight()
            val phase = (android.os.SystemClock.uptimeMillis() % 1600L) / 1600.0
            val alpha = (64 + 80 * (0.5 - 0.5 * kotlin.math.cos(phase * 2 * Math.PI))).roundToInt()
            paint.color = (editAccent and 0x00ffffff) or (alpha shl 24)
            paint.style = android.graphics.Paint.Style.FILL
            val half = resources.displayMetrics.density * 1.5f
            val firstRow = ((scroll.scrollY - board.top) / ch).toInt().coerceAtLeast(0)
            val lastRow = ((scroll.scrollY - board.top + scroll.height) / ch).toInt() + 1
            for (y in firstRow..lastRow) for (x in 0..COLS) {
                val px = (x*cw).coerceIn(half, width-half)
                val py = (y*ch).coerceIn(half, height-half)
                canvas.drawRect(px-half, py-half, px+half, py+half, paint)
            }
            postInvalidateOnAnimation()
            preview?.let {
                val r = rect(it)
                paint.style = android.graphics.Paint.Style.FILL; paint.color = (editAccent and 0x00ffffff) or 0x33000000
                canvas.drawRect(r, paint); stroke(canvas, r, editAccent, 2)
            }
            val frame = rect(if (dragging && edges == 0) origin ?: selected.tile else selected.tile)
            if (dragging && edges == 0) {
                frame.offset(fingerX - startX, fingerY - startY + scroll.scrollY - scrollStart)
                val layer = canvas.saveLayerAlpha(frame, 217)
                canvas.translate(frame.left, frame.top)
                canvas.scale(0.96f, 0.96f, frame.width()/2, frame.height()/2)
                selected.view.draw(canvas)
                canvas.restoreToCount(layer)
            }
            stroke(canvas, frame, editAccent, 3)
            excludeBackGesture(if (selected.edges and 3 != 0) frame else null)
            if (selected.resizable && (!dragging || edges != 0)) {
                val sides = selected.edges
                for ((x,y) in listOfNotNull((frame.centerX() to frame.top).takeIf { sides and 4 != 0 }, (frame.centerX() to frame.bottom).takeIf { sides and 8 != 0 },
                    (frame.left to frame.centerY()).takeIf { sides and 1 != 0 }, (frame.right to frame.centerY()).takeIf { sides and 2 != 0 })) {
                    paint.style = android.graphics.Paint.Style.FILL; paint.color = bg
                    canvas.drawCircle(x,y,dp(9).toFloat(),paint)
                    paint.color = editAccent; canvas.drawCircle(x,y,dp(7).toFloat(),paint)
                }
            }
        }
        private var excluded: android.graphics.RectF? = null
        /**
         * Tiles in the outer columns have their side handles a few dp from the screen edge, where the system back gesture
         * would take the swipe; while a tile can be resized, Android leaves the band around those handles to us.
         */
        private fun excludeBackGesture(frame: android.graphics.RectF?) {
            if (android.os.Build.VERSION.SDK_INT < 29 || frame == excluded) return
            excluded = frame?.let { android.graphics.RectF(it) }
            val band = dp(48); val half = dp(80)
            systemGestureExclusionRects = frame?.let { f ->
                val cy = f.centerY().roundToInt()
                listOf(android.graphics.Rect(f.left.roundToInt() - band, cy - half, f.left.roundToInt() + band, cy + half),
                    android.graphics.Rect(f.right.roundToInt() - band, cy - half, f.right.roundToInt() + band, cy + half))
            }.orEmpty()
        }
        fun touch(event: MotionEvent): Boolean {
            val r = item(editing) ?: return false
            val location = IntArray(2); scroll.getLocationOnScreen(location)
            fingerX = event.rawX - location[0]
            fingerY = event.rawY - location[1]
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val frame = rect(r.tile)
                    // The fetch sits above the grid in the scroll.
                    val y = fingerY + scroll.scrollY - board.top
                    val gx = minOf(dp(48).toFloat(), frame.width()/3)
                    val gy = minOf(dp(32).toFloat(), frame.height()/3)
                    val grab = dp(20)
                    if (fingerX < frame.left-grab || fingerX > frame.right+grab || y < frame.top-grab || y > frame.bottom+grab) {
                        releaseInput(); return true
                    }
                    edges = 0
                    if (fingerX < frame.left+gx) edges = edges or 1
                    if (fingerX > frame.right-gx) edges = edges or 2
                    if (y < frame.top+gy) edges = edges or 4
                    if (y > frame.bottom-gy) edges = edges or 8
                    edges = edges and r.edges
                    startX = fingerX; startY = fingerY; scrollStart = scroll.scrollY
                    origin = r.tile.copy(); original = layout.tiles.map { it.copy() }; held = true; dragging = false
                    scroll.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> if (held) {
                    updateGesture()
                    val step = if (fingerY < dp(48)) -dp(12) else if (fingerY > scroll.height-dp(48)) dp(12) else 0
                    if (step != edgeStep) { removeCallbacks(edgeScroll); edgeStep = step; if (step != 0) post(edgeScroll) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (event.actionMasked == MotionEvent.ACTION_UP && flow.isNotEmpty()) layout.applyPlacement(layout.compact(flow))
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL && original.isNotEmpty()) layout.applyPlacement(original)
                    finishGesture(); placeTiles(); save()
                    item(editing)?.let { editName.text = "${it.title} · ${it.tile.width}×${it.tile.height}" }
                }
            }
            invalidate(); return true
        }
        private fun updateGesture() {
            val r = item(editing) ?: return
            val from = origin ?: return
            val dx = fingerX-startX
            val dy = fingerY-startY+scroll.scrollY-scrollStart
            if (!dragging && kotlin.math.hypot(dx,dy) < ViewConfiguration.get(context).scaledTouchSlop) return
            dragging = true
            r.view.alpha = if (edges == 0) 0f else 1f
            val cx = (dx/cellWidth()).roundToInt(); val cy = (dy/cellHeight()).roundToInt()
            if (edges != 0) {
                // Where the finger would put the moving sides, then the kind's own size nearest to that; the far sides stay.
                val wantW = from.width + (if (edges and 1 != 0) -cx else 0) + (if (edges and 2 != 0) cx else 0)
                val wantH = from.height + (if (edges and 4 != 0) -cy else 0) + (if (edges and 8 != 0) cy else 0)
                // Halfway to the next size is enough: a tie goes to the new size, not the one it started at.
                val (w, h) = r.sizes.minByOrNull { (w, h) -> 2 * (kotlin.math.abs(w - wantW) + kotlin.math.abs(h - wantH)) + if (w == from.width && h == from.height) 1 else 0 } ?: return
                val x = (if (edges and 1 != 0) from.x + from.width - w else from.x).coerceIn(0, COLS - w)
                val y = (if (edges and 4 != 0) from.y + from.height - h else from.y).coerceAtLeast(0)
                flow = layout.reflow(from.copy(x=x,y=y,width=w,height=h), original).orEmpty()
                if (flow.isNotEmpty()) { layout.applyPlacement(flow); placeTiles() }
            } else {
                val proposed = from.copy(x=(from.x+cx).coerceIn(0,COLS-from.width),y=(from.y+cy).coerceAtLeast(0))
                flow = (layout.swap(proposed, original) ?: layout.reflow(proposed, original)).orEmpty()
                preview = flow.firstOrNull { it.id == r.tile.id }
                placeTiles()
            }
            invalidate()
        }
        fun finishGesture() {
            layout.tiles.mapNotNull { item(it.id)?.view }.forEach {
                it.animate().cancel(); it.alpha = 1f
                it.translationX = 0f; it.translationY = 0f
            }
            held = false; dragging = false; preview = null; flow = emptyList(); original = emptyList(); origin = null
            edgeStep = 0; removeCallbacks(edgeScroll)
            scroll.requestDisallowInterceptTouchEvent(false)
        }
        override fun onTouchEvent(event: MotionEvent) = touch(event)
        override fun onDetachedFromWindow() { finishGesture(); super.onDetachedFromWindow() }
    }
    private fun cellWidth() = (board.width.coerceAtLeast(dp(300)) / COLS.toFloat())
    /** Square cells, as on Mono's grid, so its panels keep their shapes. */
    private fun cellHeight() = cellWidth()
    /** Every tile at its place on the grid; the pane scrolls through them. */
    private fun placeTiles() {
        val cw = cellWidth(); val ch = cellHeight(); val gap = dp(8)
        var bottom = 0
        layout.tiles.forEach { tile ->
            bottom = maxOf(bottom, tile.y + tile.height)
            val it = item(tile.id) ?: return@forEach
            if (runtimes[tile.id]?.let { r -> r === lifted } == true) return@forEach
            it.view.translationX = 0f; it.view.translationY = 0f
            it.view.layoutParams = FrameLayout.LayoutParams((tile.width * cw).roundToInt() - gap, (tile.height * ch).roundToInt() - gap).apply {
                leftMargin = (tile.x * cw).roundToInt() + gap / 2; topMargin = (tile.y * ch).roundToInt() + gap / 2
            }
        }
        val boardHeight = (bottom * ch).roundToInt()
        if (board.minimumHeight != boardHeight) board.minimumHeight = boardHeight
        if (board.layoutParams?.height != boardHeight) {
            board.layoutParams = (board.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-1, boardHeight)).apply { height = boardHeight }
        }
        editor.visibility = if (editing != null) VISIBLE else GONE
    }

    private fun showWindow(r: TileRuntime) {
        r.window.text = r.target.orEmpty()
        r.window.visibility = if (r.target.isNullOrEmpty()) GONE else VISIBLE
    }

    /** The launcher's own header (its fetch) at the top of the pane, above the sessions. */
    fun setHeader(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        column.addView(view, 0, LayoutParams(-1, -2))
    }
    private fun save() {
        val array = JSONArray()
        layout.tiles.forEach { tile ->
            val o = JSONObject().put("id", tile.id).put("x", tile.x).put("y", tile.y).put("w", tile.width).put("h", tile.height).put("g", COLS)
            runtimes[tile.id]?.let { r -> o.put("title", r.title).put("command", r.command).put("target", r.target).put("ended", r.ended) }
            widgets[tile.id]?.let { w -> o.put("widget", w.kind.key) }
            owls[tile.id]?.let { w -> o.put("owl", w.file) }
            array.put(o)
        }
        prefs.edit().putString("tiles", array.toString()).apply()
    }
    private fun restore() {
        val array = runCatching { JSONArray(prefs.getString("tiles", "[]")) }.getOrDefault(JSONArray())
        val saved = (0 until array.length()).mapNotNull { runCatching { array.getJSONObject(it) }.getOrNull() }
        // Sessions saved before the grid were stacked full width in order; they keep that order and about their height.
        val cellDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density / COLS
        var stackY = 0
        for (o in saved.sortedWith(compareBy({ it.optInt("y") }, { it.optInt("x") }))) runCatching {
            val id = o.getString("id")
            val tile = if (o.optInt("g") == COLS) TerminalHomeLayout.Tile(id, o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"))
            else TerminalHomeLayout.Tile(id, 0, stackY, COLS, (o.getInt("h") * OLD_ROW_DP / cellDp).roundToInt().coerceIn(SESSION_ROWS))
                .also { stackY += it.height }
            val kind = o.optString("widget").takeIf { it.isNotEmpty() }?.let { key -> MonoLayout.Kind.values().firstOrNull { it.key == key } }
            if (kind != null) kinds[id] = kind
            val owlFile = o.optString("owl").takeIf { it.isNotEmpty() }
            val owl = owlFile?.let { ohi.andre.consolelauncher.owl.OwlLibrary.program(context, it) }
            if (owlFile != null && owl == null) return@runCatching
            if (owl != null) owlSizes[id] = ohi.andre.consolelauncher.owl.OwlLibrary.sizes(owl, COLS)
            if (id in runtimes || id in widgets || id in owls || !layout.fits(tile)) { kinds.remove(id); owlSizes.remove(id); return@runCatching }
            layout.tiles += tile
            if (owl != null) renderOwl(tile, owlFile!!, owl)
            else if (kind != null) renderWidget(WidgetRuntime(tile, kind))
            else render(TileRuntime(tile, o.getString("title"), o.getString("command"), o.optString("target").takeIf { it.matches(Regex("@[0-9]+")) }).apply {
                ended = o.optBoolean("ended", false)
            })
        }
        // Tiles settle upward after every drop and removal; a layout saved with gaps settles the same way.
        layout.applyPlacement(layout.compact())
        board.post { placeTiles() }
    }
}
