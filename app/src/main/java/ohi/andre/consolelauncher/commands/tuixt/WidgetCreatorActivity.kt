package ohi.andre.consolelauncher.commands.tuixt

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.TuixtLayout.addFoldAwareHost
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.dp
import ohi.andre.consolelauncher.managers.lua.LuaCanvasView
import ohi.andre.consolelauncher.managers.lua.LuaImages
import ohi.andre.consolelauncher.managers.lua.LuaWidgetManager
import ohi.andre.consolelauncher.managers.lua.WidgetCreator
import ohi.andre.consolelauncher.managers.music.ExternalMusicControl
import ohi.andre.consolelauncher.managers.notifications.NotificationService
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.termux.TerminalLuaTile
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.applyFullscreen
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.requestNoTitleIfFullscreen
import ohi.andre.consolelauncher.tuils.Tuils
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The widget creator: a live preview over a list of layers, and the chosen layer's settings below. It saves an
 * ordinary Lua widget (WidgetCreator writes it), so Terminal, Mono and the widget pane show it as any other.
 */
class WidgetCreatorActivity : ohi.andre.consolelauncher.localization.LocalizedActivity() {
    /** Set once the widget is saved; until then the design has no id of its own. */
    private var widgetId: String? = null
    private var design = WidgetCreator.newDesign("")
    private var savedDesign = ""
    /** The design that shows the widget as it is kept: as saved, or as it opened. Leaving on any other loses changes. */
    private var kept = ""
    private var older: String? = null
    private val undo = ArrayList<String>()
    private var selected = -1
    private var mono = false
    /** What the preview's values read: made-up samples, the phone's own readings now, or nothing to show. */
    private var reading = SAMPLE
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var screen: FrameLayout
    private lateinit var nameView: TextView
    private lateinit var previewLegend: TextView
    private lateinit var previewHost: FrameLayout
    private lateinit var chips: LinearLayout
    private lateinit var layerTitle: TextView
    private lateinit var layerList: LinearLayout
    private lateinit var propsLegend: TextView
    private lateinit var propsFrame: View
    private lateinit var props: LinearLayout
    private lateinit var undoButton: TextView
    private lateinit var saveButton: TextView
    /** A sheet or the value picker, over the screen; back closes it first. */
    private var overlay: View? = null
    /** Rows whose right column reads a value now; the ticker keeps them current. */
    private val liveRows = ArrayList<Pair<TextView, JSONObject>>()
    private var tile: TerminalLuaTile? = null
    private val rebuild = Runnable { showPreview() }
    private val ticker = object : Runnable {
        // Text is only set when it reads differently: a screen reader is not told of a change every second.
        override fun run() {
            val box = layer?.let(::bounds)
            if (readings() != shown) showPreview() else tile?.tick()
            if (layer?.let(::bounds) != box) { liveProps(); drag.invalidate() }
            liveRows.forEach { (view, l) -> layerValue(l).let { if (view.text.toString() != it) view.text = it } }
            handler.postDelayed(this, 1000L)
        }
    }
    /** What the preview was made with, of the readings it cannot take itself. */
    private var shown = ""
    private val drag by lazy { dragLayer() }

    private val layers: JSONArray get() = design.optJSONArray("layers") ?: JSONArray().also { design.put("layers", it) }
    private val layer: JSONObject? get() = layers.optJSONObject(selected)

    override fun onCreate(savedInstanceState: Bundle?) {
        requestNoTitleIfFullscreen(this)
        super.onCreate(savedInstanceState)
        applyFullscreen(this)

        screen = FrameLayout(this)
        screen.setBackgroundColor(page)
        screen.fitsSystemWindows = true
        val host = addFoldAwareHost(this, screen, ViewGroup.LayoutParams.MATCH_PARENT)
        val root = column()
        root.setPadding(dp(this, 12f), dp(this, 8f), dp(this, 12f), dp(this, 12f))
        host.addView(root, FrameLayout.LayoutParams(-1, -1))

        nameView = text("", dim, 12f).apply { setOnClickListener { rename() } }
        root.addView(header(getString(R.string.widget_creator_title), nameView) { onBackPressed() })

        // The preview stays put, the layer list scrolls in what is left, and the chosen layer's settings sit just above
        // the bottom bar: however many layers there are, nothing has to be scrolled to reach them.
        previewLegend = legend("")
        previewHost = FrameLayout(this).apply { background = PreviewGround() }
        chips = LinearLayout(this)
        root.addView(frame(previewLegend, column().apply {
            addView(previewHost, LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 150f)))
            addView(chips, LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 32f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
            // What the last three chips do, said once: their words alone read like sizes.
            addView(text(getString(R.string.widget_creator_chips_caption), dim, 10f).apply { isSingleLine = false; maxLines = 2 },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 4f) })
        }))
        layerTitle = legend("")
        layerList = column()
        root.addView(frame(layerTitle, ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(layerList) }, stretch = true),
            LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(this@WidgetCreatorActivity, 6f) })
        propsLegend = legend("").apply { setOnClickListener { renameLayer() } }
        props = column()
        propsFrame = frame(propsLegend, props)
        root.addView(propsFrame)

        val bar = LinearLayout(this)
        undoButton = box(getString(R.string.widget_creator_undo)) { undoLast() }
        saveButton = box(getString(R.string.widget_creator_save), true) {
            if (saved()) finish() else { val fresh = widgetId == null; if (save() && fresh) offerPlace() }
        }
        listOf(box(getString(R.string.widget_creator_add)) { addLayer() }, box(getString(R.string.widget_creator_delete)) { deleteLayer() },
            undoButton, box(getString(R.string.widget_creator_more)) { more() }, saveButton)
            .forEachIndexed { i, b -> bar.addView(b, cell(i)) }
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        setContentView(screen)

        if (!restore(savedInstanceState)) open()
    }

    /** Turned, folded or closed by Android meanwhile, as while a picture is picked: what was being made stays. */
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        // Untouched, with no widget of its own yet: the intent opens the same again, and asks again what it asked.
        if (widgetId == null && design.toString() == kept) return
        out.putString("design", design.toString())
        out.putString("widget", widgetId)
        out.putString("saved", savedDesign)
        out.putString("kept", kept)
        out.putInt("selected", selected)
        out.putBoolean("mono", mono)
        out.putInt("reading", reading)
        // Saved state is small: the latest undo steps, as many as take little of it.
        var room = 50_000
        out.putStringArrayList("undo", ArrayList(undo.takeLastWhile { room -= it.length; room >= 0 }))
    }

    private fun restore(state: Bundle?): Boolean {
        design = JSONObject(state?.getString("design") ?: return false)
        widgetId = state.getString("widget")
        savedDesign = state.getString("saved").orEmpty()
        kept = state.getString("kept").orEmpty()
        selected = state.getInt("selected")
        mono = state.getBoolean("mono")
        reading = state.getInt("reading")
        undo += state.getStringArrayList("undo").orEmpty()
        refresh()
        return true
    }

    /**
     * `widget creator <name>` while the creator is open: this activity is single-task, so the new name arrives here.
     * It opens that widget, after asking when the one open has changes.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val id = intent.getStringExtra(EXTRA_ID)
        val same = if (id != null) id == widgetId else intent.getStringExtra(EXTRA_NAME)?.trim().equals(design.optString("name"), true)
        if (same) return
        val reopen = { setIntent(intent); closeOverlay(); widgetId = null; undo.clear(); open() }
        if (design.toString() == kept) reopen()
        else confirm(getString(R.string.widget_creator_discard_title), getString(R.string.widget_creator_discard),
            getString(R.string.widget_creator_leave), getString(R.string.widget_creator_stay)) { reopen() }
    }

    /** Opens the widget the intent names: its design, a copy of a design changed as code, or a new one. */
    private fun open() {
        val name = intent.getStringExtra(EXTRA_NAME)?.trim().orEmpty()
        val id = (intent.getStringExtra(EXTRA_ID) ?: WidgetCreator.find(name, own()) ?: LuaWidgetManager.idFromName(name))
            .takeIf { it.isNotEmpty() && LuaWidgetManager.exists(it) }
        if (id == null) {
            design = WidgetCreator.newDesign(name.ifEmpty { getString(R.string.widget_creator_new_name) })
        } else {
            val script = LuaWidgetManager.readScript(id)
            val found = WidgetCreator.designOf(script)
            when {
                found != null && WidgetCreator.isCreatorScript(script) -> {
                    widgetId = id; older = found.toString()
                    // Renamed in the code editor, its script still has the old name.
                    design = WidgetCreator.upgrade(found).put("name", LuaWidgetManager.getName(id) ?: id)
                }
                found != null -> {
                    design = WidgetCreator.upgrade(found).put("name", WidgetCreator.nameFor(LuaWidgetManager.getName(id) ?: id, own().values))
                    confirm(getString(R.string.widget_creator_code_widget_title),
                        getString(R.string.widget_creator_code_widget, LuaWidgetManager.getName(id) ?: id),
                        getString(R.string.widget_creator_copy), getString(R.string.widget_creator_leave), { finish() }) { }
                }
                else -> confirm(getString(R.string.widget_creator_code_widget_title),
                    getString(R.string.widget_creator_not_creator, LuaWidgetManager.getName(id) ?: id),
                    getString(R.string.widget_creator_code_editor), getString(R.string.widget_creator_leave), { finish() }) {
                    WidgetEditorActivity.openWidget(this, id); finish()
                }
            }
        }
        // Nothing to lose until something changes: leaving an untouched new widget asks nothing.
        // A design doubled to the finer grid offers save (the widget looks the same), but leaving it asks nothing.
        kept = design.toString(); savedDesign = older ?: kept; older = null
        selected = if (layers.length() > 0) layers.length() - 1 else -1
        refresh()
    }

    /** Its task is its own: closing it leaves no empty one in recents that would open a widget again. */
    override fun finish() = finishAndRemoveTask()

    /** Back from settings, what was wrong with the layer may be put right. */
    override fun onResume() { super.onResume(); handler.post(ticker); layer?.let { paintNote(it) } }
    override fun onPause() { super.onPause(); handler.removeCallbacks(ticker) }
    override fun onDestroy() { tile?.release(); handler.removeCallbacksAndMessages(null); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        overlay?.let { closeOverlay(); return }
        if (design.toString() == kept) { finish(); return }
        confirm(getString(R.string.widget_creator_discard_title), getString(R.string.widget_creator_discard),
            getString(R.string.widget_creator_leave), getString(R.string.widget_creator_stay)) { finish() }
    }

    // ---- everything shown ----

    private fun refresh() {
        showName()
        previewLegend.text = getString(R.string.widget_creator_preview_legend, getString(if (mono) R.string.widget_creator_mono else R.string.widget_creator_terminal),
            getString(readingName(reading)))
        previewHost.background?.invalidateSelf()
        // First: a layer's size, in its settings, is that of what the preview draws.
        handler.removeCallbacks(rebuild); showPreview()
        paintUndo()
        drawChips()
        drawLayers()
        drawProps()
    }

    private fun changed() {
        handler.removeCallbacks(rebuild); handler.postDelayed(rebuild, 120L)
        liveProps()
    }

    /** Where the chosen layer is and how big, and what will go wrong with it: kept current while it is nudged or resized. */
    private var placeView: TextView? = null
    private var warnView: TextView? = null
    private fun placeText(l: JSONObject) = bounds(l).let { b -> "${l.optInt("x")},${l.optInt("y")}\n${b[2]}×${b[3]}" }
    private fun liveProps() {
        val l = layer ?: return
        placeView?.text = placeText(l)
        paintNote(l)
    }

    /** The props' last lines: what will go wrong in the accent, else quiet hints (holding speeds up; capitals only). */
    private fun paintNote(l: JSONObject) {
        val warn = warnings(l)
        warnView?.setTextColor(if (warn != null) accent else dim)
        warnView?.text = warn ?: listOfNotNull(getString(R.string.widget_creator_hint_hold),
            getString(R.string.widget_creator_hint_caps).takeIf { l.optString("type") == "text" }).joinToString("\n")
    }

    /** Remembers the design before a change, for undo. A change is coming, so save is on offer again. */
    private fun remember() {
        val now = design.toString()
        if (undo.lastOrNull() != now) undo.add(now)
        if (undo.size > 50) undo.removeAt(0)
        paintUndo()
        saveButton.text = getString(R.string.widget_creator_save)
    }

    /** Undo greys out with nothing to undo; save turns to done once what is shown is what was saved. */
    private fun paintUndo() {
        undoButton.setTextColor(if (undo.isEmpty()) dim else ink)
        saveButton.text = getString(if (saved()) R.string.widget_creator_done else R.string.widget_creator_save)
    }

    private fun saved() = widgetId != null && design.toString() == savedDesign

    private fun showName() {
        nameView.setTextColor(dim)
        nameView.text = "${widgetId ?: WidgetCreator.idFor(design.optString("name"), LuaWidgetManager::exists)} · ${design.optInt("cols")}×${design.optInt("rows")}"
    }

    private val unsay = Runnable { showName() }

    /** A short line in the header, in the accent, in place of the name for a few seconds: saved, or what went wrong. */
    private fun say(words: String) {
        nameView.setTextColor(accent)
        nameView.text = words
        handler.removeCallbacks(unsay); handler.postDelayed(unsay, 3500L)
    }

    private fun rename() {
        ask(getString(R.string.widget_creator_name_hint), design.optString("name")) { words ->
            if (words.isNotBlank()) { remember(); design.put("name", words.trim()); refresh() }
        }
    }

    /** A layer's name is the one in the list; tapping the settings' title renames it. */
    private fun renameLayer() {
        val l = layer ?: return
        ask(getString(R.string.widget_creator_layer_name), l.optString("name")) { words ->
            if (words.isNotBlank()) { remember(); l.put("name", words.trim()); refresh() }
        }
    }

    private fun undoLast() {
        val last = undo.removeLastOrNull() ?: return
        design = JSONObject(last)
        selected = selected.coerceAtMost(layers.length() - 1)
        refresh()
    }

    private fun drawChips() {
        chips.removeAllViews()
        val all = WidgetCreator.SIZES.map { (c, r) ->
            val on = design.optInt("cols") == c && design.optInt("rows") == r
            box("$c×$r", on) { remember(); design.put("cols", c).put("rows", r); refresh() }
        } + box(getString(if (mono) R.string.widget_creator_mono else R.string.widget_creator_term)) { mono = !mono; refresh() } +
            box(getString(readingName(reading))) { reading = (reading + 1) % 3; refresh() } +
            box(getString(R.string.widget_creator_pill), WidgetCreator.pill(design)) { remember(); design.put("pill", !WidgetCreator.pill(design)); refresh() }
        all.forEachIndexed { i, b -> chips.addView(b, cell(i)) }
    }

    private fun drawLayers() {
        layerList.removeAllViews()
        liveRows.clear()
        layerTitle.text = getString(R.string.widget_creator_layers, layers.length())
        if (layers.length() == 0) { layerList.addView(text(getString(R.string.widget_creator_no_layers), dim, 12f)); return }
        for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
            val on = i == selected
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@WidgetCreatorActivity, 6f), 0, 0, 0)
                if (on) setBackgroundColor(tint)
                setOnClickListener { if (on) editWords(l) else { selected = i; refresh() } }
            }
            row.addView(text(if (on) ">" else "", accent), LinearLayout.LayoutParams(dp(this, 14f), -2))
            row.addView(text(glyph(l.optString("type")), if (on) accent else dim), LinearLayout.LayoutParams(dp(this, 20f), -2))
            row.addView(text(l.optString("name"), ink), LinearLayout.LayoutParams(0, -2, 1f))
            val value = text(layerValue(l), if (on) accent else dim).apply { maxWidth = dp(this@WidgetCreatorActivity, 150f) }
            if (l.optString("value").let { it.isNotEmpty() && it != "text" }) liveRows += value to l
            row.addView(value)
            row.addView(text("▲", dim, 11f).apply { gravity = Gravity.CENTER; setOnClickListener { move(i, -1) } }, LinearLayout.LayoutParams(dp(this, 30f), -1))
            row.addView(text("▼", dim, 11f).apply { gravity = Gravity.CENTER; setOnClickListener { move(i, 1) } }, LinearLayout.LayoutParams(dp(this, 30f), -1))
            layerList.addView(row, LinearLayout.LayoutParams(-1, dp(this, 34f)).apply { if (i > 0) topMargin = dp(this@WidgetCreatorActivity, 2f) })
        }
    }

    /** What a layer's row shows on the right: its words, the value it reads now, or where its picture comes from. */
    private fun layerValue(l: JSONObject): String = when {
        l.optString("type") == "picture" -> getString(R.string.widget_creator_gallery)
        l.optString("value") == "text" -> "\"${l.optString("text")}\""
        l.optString("value").isNotEmpty() -> live(l.optString("value"), l.optString("type") != "text")
        else -> ""
    }

    private fun move(i: Int, by: Int) {
        val j = i + by
        if (j < 0 || j >= layers.length()) return
        remember()
        val a = layers.getJSONObject(i); val b = layers.getJSONObject(j)
        layers.put(i, b); layers.put(j, a)
        selected = j
        refresh()
    }

    private fun drawProps() {
        props.removeAllViews()
        val l = layer
        propsFrame.visibility = if (l == null) View.GONE else View.VISIBLE
        l ?: return
        val type = l.optString("type")
        propsLegend.text = "${typeLabel(type)} · ${l.optString("name")} ✎"
        val keys = when (type) {
            "text" -> listOf("size")
            "rect" -> listOf("w", "h", "r")
            "circle" -> listOf("w")
            "ring" -> listOf("w", "thick")
            else -> listOf("w", "h")
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val at = text("", dim, 12f).apply {
            gravity = Gravity.CENTER; isSingleLine = false; maxLines = 2; background = outline(line, dashed = true)
            setPadding(0, dp(this@WidgetCreatorActivity, 4f), 0, dp(this@WidgetCreatorActivity, 4f))
            setOnClickListener { typePlace(l) }
        }
        placeView = at
        top.addView(crossPad(l, at))
        top.addView(at, LinearLayout.LayoutParams(dp(this, 56f), -2).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) })
        keys.forEach { key -> top.addView(stepper(l, key), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) }) }
        (keys.size until 3).forEach { _ -> top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) }) }
        props.addView(top)
        props.addView(snapRow(l), LinearLayout.LayoutParams(-1, dp(this, 30f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        val drops = ArrayList<View>()
        if (type != "picture") drops += drop(getString(R.string.widget_creator_ink), inkLine(l.optString("ink", "fg")), ink) { pickInk("ink") }
        if (type == "text" || type == "bar" || type == "ring") drops += drop(getString(R.string.widget_creator_value), "${valueName(l)} ▾", accent) { pickValue() }
        if (type == "bar" || type == "ring") drops += drop(getString(R.string.widget_creator_back), inkLine(l.optString("back", "dim")), ink) { pickInk("back") }
        if (type == "rect" || type == "circle") drops += drop(getString(R.string.widget_creator_fill), getString(if (l.optBoolean("fill")) R.string.widget_creator_on else R.string.widget_creator_off), ink) {
            remember(); l.put("fill", !l.optBoolean("fill")); refresh()
        }
        if (type == "text") drops += drop(getString(R.string.widget_creator_align), alignName(l.optString("align", "left")), ink) {
            remember(); l.put("align", when (l.optString("align")) { "left" -> "center"; "center" -> "right"; else -> "left" }); refresh()
        }
        if (type == "rect") drops += drop(getString(R.string.widget_creator_corners), "${cornersName(l.optString("corners", "all"))} ▾", ink) {
            remember(); l.put("corners", when (l.optString("corners", "all")) { "all" -> "top"; "top" -> "bottom"; else -> "all" }); refresh()
        }
        if (type == "picture") drops += drop(getString(R.string.widget_creator_type_picture), "${getString(R.string.widget_creator_gallery_open)} ▾", accent) { pickPicture() }
        drops += snapDrop()
        drops.chunked(2).forEach { pair ->
            val row = LinearLayout(this)
            pair.forEachIndexed { i, v -> row.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = dp(this@WidgetCreatorActivity, 6f) }) }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) })
            props.addView(row, LinearLayout.LayoutParams(-1, dp(this, 36f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        }
        // The warning's lines are always there, so one coming or going never moves the controls under a finger.
        warnView = text("", accent, 11f).apply { isSingleLine = false; minLines = 2 }
        paintNote(l)
        props.addView(warnView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 6f) })
    }

    /** What will go wrong with [l] as it stands: letters the dot font lacks, edges it runs past, inks Mono flattens. */
    private fun warnings(l: JSONObject): String? {
        val out = ArrayList<String>()
        if (l.optString("type") == "text") missing(shownText(l)).takeIf { it.isNotEmpty() }?.let { out += getString(R.string.widget_creator_warn_glyphs, it) }
        if (clips(l)) out += getString(R.string.widget_creator_warn_edge)
        if (listOf("ink", "back").any { l.optString(it).startsWith("#") }) out += getString(R.string.widget_creator_warn_mono)
        if (l.optString("value").startsWith("weather.") && ohi.andre.consolelauncher.managers.status.WeatherManager.cachedLocation(this) == null)
            out += getString(R.string.widget_creator_warn_weather)
        if (l.optString("type") == "picture" && LuaImages.localFile(l.optString("picture"))?.isFile != true) out += getString(R.string.widget_creator_warn_picture)
        if (listOf("music.", "notifications.").any { l.optString("value").startsWith(it) } && !ohi.andre.consolelauncher.tuils.Tuils.hasNotificationAccess(this))
            out += getString(R.string.widget_creator_warn_access)
        return out.takeIf { it.isNotEmpty() }?.joinToString("\n") { "! $it" }
    }

    /** The characters of [words] the dot font has no letter for, each once. */
    private fun missing(words: String) = words.filter { !ohi.andre.consolelauncher.wallpaper.pixel.DotDigits.has(it) }.toSet().joinToString(" ")

    /** The words a text layer draws: its own, or what its value reads in the preview, which draws one for each text layer. */
    private fun shownText(l: JSONObject): String {
        if (l.optString("value") == "text") return l.optString("text")
        val before = (0 until layers.length()).map { layers.getJSONObject(it) }.takeWhile { it !== l }.count { it.optString("type") == "text" }
        return tile?.words?.getOrNull(before) ?: layerValue(l)
    }

    /** Whether any of [l] lies past the widget's edge, where it is cut off. */
    private fun clips(l: JSONObject): Boolean {
        val (x0, y0, w, h) = bounds(l)
        return x0 < 0 || y0 < 0 || x0 + w > WidgetCreator.width(design) || y0 + h > WidgetCreator.height(design)
    }

    /**
     * Snap: the first slot says what to line up with (the widget, or the layer under this one in the list), the rest
     * move the layer to its left, centre, right, top, middle or bottom. Against the widget, edges keep an 8-dot margin.
     */
    private fun snapRow(l: JSONObject): View {
        val row = LinearLayout(this)
        val index = selected
        val under = snapTarget()
        listOf(R.string.widget_creator_snap_left to "l", R.string.widget_creator_snap_centre to "c", R.string.widget_creator_snap_right to "r",
            R.string.widget_creator_snap_top to "t", R.string.widget_creator_snap_middle to "m", R.string.widget_creator_snap_bottom to "b").forEach { (label, how) ->
            row.addView(box(getString(label)) { snap(l, under, how, beside = snapTo == 2) }.apply { textSize = 11f; setPadding(0, 0, 0, 0) },
                LinearLayout.LayoutParams(0, -1, 1f).apply { if (row.childCount > 0) marginStart = dp(this@WidgetCreatorActivity, 4f) })
        }
        return row
    }

    /** What the align row lines up with: 0 the widget, 1 inside the layer next in the list, 2 beside that layer. */
    private var snapTo = 0

    /** The layer the align row lines up with, or null for the widget; the first layer has only the widget. */
    private fun snapTarget(): JSONObject? { if (selected <= 0) snapTo = 0; return if (snapTo > 0) layers.optJSONObject(selected - 1) else null }

    /** "line up  widget ▾": says what the align row lines up with, and cycles widget, in the layer, beside it. */
    private fun snapDrop(): View {
        val name = snapTarget()?.optString("name").orEmpty()
        val value = when (snapTo) {
            1 -> getString(R.string.widget_creator_snap_in, name)
            2 -> getString(R.string.widget_creator_snap_beside, name)
            else -> getString(R.string.widget_creator_snap_widget)
        }
        return drop(getString(R.string.widget_creator_snap_with), "$value ▾", if (snapTo > 0) accent else ink) {
            snapTo = if (selected > 0) (snapTo + 1) % 3 else 0; drawProps()
        }.apply { (getChildAt(1) as TextView).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END } }
    }

    private fun snap(l: JSONObject, to: JSONObject?, how: String, beside: Boolean = false) {
        val (x0, y0, w, h) = bounds(l)
        val m = if (to == null) 8 else 0
        val (tx, ty, tw, th) = to?.let { bounds(it) } ?: listOf(0, 0, WidgetCreator.width(design), WidgetCreator.height(design))
        remember()
        // Beside: left, right, top and bottom go just outside the layer, a small gap away; centre and middle stay on it.
        if (beside && to != null && how in listOf("l", "r", "t", "b")) when (how) {
            "l", "r" -> l.put("x", l.optInt("x") + WidgetCreator.beside(tx, tw, w, after = how == "r") - x0)
            else -> l.put("y", l.optInt("y") + WidgetCreator.beside(ty, th, h, after = how == "b") - y0)
        } else when (how) {
            "l" -> l.put("x", l.optInt("x") + tx + m - x0)
            "c" -> l.put("x", l.optInt("x") + tx + (tw - w) / 2 - x0)
            "r" -> l.put("x", l.optInt("x") + tx + tw - m - w - x0)
            "t" -> l.put("y", l.optInt("y") + ty + m - y0)
            "m" -> l.put("y", l.optInt("y") + ty + (th - h) / 2 - y0)
            else -> l.put("y", l.optInt("y") + ty + th - m - h - y0)
        }
        refresh()
    }

    /** Where a layer may be put, typed or by the arrows: partly over the left and top edges too. */
    private val rangeX get() = WidgetCreator.width(design).let { -it..it - 1 }
    private val rangeY get() = WidgetCreator.height(design).let { -it..it - 1 }

    /** Typed places: "x,y" for where the layer is. */
    private fun typePlace(l: JSONObject) {
        ask(getString(R.string.widget_creator_place), "${l.optInt("x")},${l.optInt("y")}", number = true) { words ->
            val parts = words.split(',', ' ').mapNotNull { it.trim().toIntOrNull() }
            if (parts.size != 2) return@ask
            remember()
            l.put("x", parts[0].coerceIn(rangeX))
            l.put("y", parts[1].coerceIn(rangeY))
            refresh()
        }
    }

    /** "■ text ▾", the square in the ink itself. */
    private fun inkLine(ink: String, arrow: Boolean = true): CharSequence {
        // The square shows the colour the widget gets on home, as the preview does; the creator's own grey is not it.
        val t = theme()
        val colour = when (ink) { "fg" -> t.fg; "dim" -> androidx.core.graphics.ColorUtils.blendARGB(t.bg, t.fg, 0.4f); "accent" -> t.accent; "bg" -> t.bg
            else -> runCatching { android.graphics.Color.parseColor(ink) }.getOrDefault(t.fg) }
        return android.text.SpannableString("■ ${inkName(ink)}${if (arrow) " ▾" else ""}").apply { setSpan(android.text.style.ForegroundColorSpan(colour), 0, 1, 0) }
    }

    // ---- the preview ----

    /** The preview is drawn as its home draws it: Terminal home's theme colours, or Mono's own ink on its paper; not in the creator's colours. */
    private fun theme(): LuaCanvasView.Theme =
        if (mono) ohi.andre.consolelauncher.managers.settings.MonoMode.let { LuaCanvasView.Theme(it.ink(), it.paper(), it.ink(), mono = true) }
        else ohi.andre.consolelauncher.managers.termux.TerminalHomeView.homeTheme()

    private fun showPreview() {
        tile?.release()
        shown = readings()
        // The drag layer stays, and with it a drag under way.
        if (drag.parent == null) previewHost.addView(drag, FrameLayout.LayoutParams(-1, -1))
        while (previewHost.getChildAt(0) !== drag) previewHost.removeViewAt(0)
        val id = widgetId ?: "creator_draft"
        val made = TerminalLuaTile(this, id, WidgetCreator.generate(design, id, fixed())) { theme() }
        tile = made
        // Terminal home shows the name above the widget when its pill is on; Mono always shows widgets bare.
        val pill = if (!mono && WidgetCreator.pill(design)) TextView(this).apply {
            text = design.optString("name").ifBlank { id }; typeface = ohi.andre.consolelauncher.tuils.Tuils.getTypeface(context)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
            ohi.andre.consolelauncher.managers.termux.PowerlinePill.terminal(this,
                ohi.andre.consolelauncher.managers.settings.ThemeColorResolver.color(ohi.andre.consolelauncher.managers.xml.options.Theme.terminal_pill_color), notched = false)
        } else null
        val m = dp(this, 6f)
        previewHost.addView(made, 0, FrameLayout.LayoutParams(-1, -1).apply { setMargins(m, m + (if (pill != null) dp(this@WidgetCreatorActivity, 16f) else 0), m, m) })
        pill?.let { previewHost.addView(it, 1, FrameLayout.LayoutParams(-2, -2).apply { setMargins(m, m, 0, 0) }) }
        drag.invalidate()
        made.start(design.optInt("cols", 4), design.optInt("rows", 2))
    }

    /** Over the preview: a tap picks the layer under the finger, a drag moves the chosen one cell by cell. */
    private fun dragLayer() = object : View(this) {
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moving = false; var touched = -1
        val one = dp(this@WidgetCreatorActivity, 1f).toFloat()
        val edge = Paint().apply { style = Paint.Style.STROKE; strokeWidth = one; color = line; pathEffect = DashPathEffect(floatArrayOf(4 * one, 3 * one), 0f) }
        val chosen = Paint(edge).apply { color = accent }
        /** Editor only: dashes where the widget ends, and around the chosen layer. */
        override fun onDraw(canvas: Canvas) {
            val w = WidgetCreator.width(design); val h = WidgetCreator.height(design)
            val (left, top, cell) = grid(this, w, h)
            val half = one / 2
            canvas.drawRect(left - half, top - half, left + w * cell + half, top + h * cell + half, edge)
            val l = layer ?: return
            val (x0, y0, lw, lh) = bounds(l)
            val gap = 3 * one
            canvas.drawRect(left + x0 * cell - gap, top + y0 * cell - gap, left + (x0 + lw) * cell + gap, top + (y0 + lh) * cell + gap, chosen)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val w = WidgetCreator.width(design); val h = WidgetCreator.height(design)
            val (left, top, cell) = grid(this, w, h)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val cx = ((e.x - left) / cell).toInt(); val cy = ((e.y - top) / cell).toInt()
                    touched = hit(cx, cy)
                    touched.takeIf { it >= 0 }?.let { if (it != selected) { selected = it; drawLayers(); drawProps(); invalidate() } }
                    val l = layer ?: return false
                    downX = e.x; downY = e.y; startX = l.optInt("x"); startY = l.optInt("y"); moving = false
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val l = layer ?: return true
                    val dx = ((e.x - downX) / cell).roundToInt(); val dy = ((e.y - downY) / cell).roundToInt()
                    if (!moving && (dx != 0 || dy != 0)) { moving = true; remember() }
                    if (moving) { l.put("x", startX + dx).put("y", startY + dy); changed() }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moving) drawProps()
                    // A tap, not a drag, on a text layer opens its words.
                    else if (e.actionMasked == MotionEvent.ACTION_UP && touched >= 0) layers.optJSONObject(touched)?.let { editWords(it) }
                    return true
                }
            }
            return true
        }
    }

    /** Where the preview's canvas draws, seen from [over]: its left and top, and the size of one dot, as the canvas scales. */
    private fun grid(over: View, w: Int, h: Int): Triple<Float, Float, Float> {
        fun find(v: View?): LuaCanvasView? = v as? LuaCanvasView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        val canvas = find(tile)?.takeIf { it.width > 0 } ?: run { over.postInvalidateDelayed(50L); return Triple(0f, 0f, 1f) }
        val cell = max(1, min(canvas.width / w, canvas.height / h))
        val at = IntArray(2).also { canvas.getLocationInWindow(it) }; val mine = IntArray(2).also { over.getLocationInWindow(it) }
        return Triple(at[0] - mine[0] + (canvas.width - w * cell) / 2f, at[1] - mine[1] + (canvas.height - h * cell) / 2f, cell.toFloat())
    }

    /** The top layer at canvas cell (x, y), or -1. Text is measured roughly, as the dot font draws it. */
    private fun hit(x: Int, y: Int): Int {
        for (i in layers.length() - 1 downTo 0) {
            val (x0, y0, w, h) = bounds(layers.getJSONObject(i))
            if (x in x0 until x0 + max(w, 6) && y in y0 - 2 until y0 + h + 2) return i
        }
        return -1
    }

    /** A layer's box in canvas cells: x, y, width, height. Text is measured roughly, as the dot font draws it. */
    private fun bounds(l: JSONObject): List<Int> {
        val lx = l.optInt("x"); val ly = l.optInt("y")
        val (w, h) = when (l.optString("type")) {
            "text" -> l.optInt("size", 1).let { s -> 4 * s * max(1, shownText(l).length) - s to 5 * s }
            "circle", "ring" -> l.optInt("w") to l.optInt("w")
            else -> l.optInt("w") to max(4, l.optInt("h"))
        }
        val x0 = when (l.optString("align")) { "center" -> lx - w / 2; "right" -> lx - w; else -> lx }
        return listOf(x0, ly, w, h)
    }

    // ---- actions ----

    /** The add-layer sheet: over the screen, from the bottom, framed in the accent. */
    private fun addLayer() {
        val list = column()
        WidgetCreator.TYPES.forEachIndexed { i, type ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(this@WidgetCreatorActivity, 10f), 0, dp(this@WidgetCreatorActivity, 10f), 0)
                background = outline(line)
                setOnClickListener {
                    closeOverlay()
                    remember()
                    val count = (0 until layers.length()).count { layers.getJSONObject(it).optString("type") == type } + 1
                    layers.put(stagger(WidgetCreator.newLayer(design, type, count)))
                    selected = layers.length() - 1
                    refresh()
                    if (type == "picture") pickPicture()
                }
            }
            row.addView(text(glyph(type), accent), LinearLayout.LayoutParams(dp(this, 30f), -2))
            row.addView(text(typeLabel(type), ink), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(text(typeHint(type), dim, 11f))
            list.addView(row, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { if (i > 0) topMargin = dp(this@WidgetCreatorActivity, 6f) })
        }
        list.addView(text(getString(R.string.widget_creator_add_note), dim, 11f).apply {
            isSingleLine = false; setPadding(dp(this@WidgetCreatorActivity, 2f), dp(this@WidgetCreatorActivity, 8f), dp(this@WidgetCreatorActivity, 2f), 0)
        })
        list.addView(LinearLayout(this).apply {
            (0 until 4).forEach { addView(View(context), cell(it)) }
            addView(box(getString(R.string.widget_creator_close)) { closeOverlay() }, cell(4))
        }, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 10f) })
        val sheet = frame(legend(getString(R.string.widget_creator_add_title), accent), list, accent, fill = page)
        val scrim = FrameLayout(this).apply {
            setBackgroundColor((page and 0x00FFFFFF) or (0xA6 shl 24))
            isClickable = true
            setOnClickListener { closeOverlay() }
            val m = dp(this@WidgetCreatorActivity, 12f)
            addView(sheet.apply { isClickable = true }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(m, 0, m, m) })
        }
        showOverlay(scrim)
    }

    /** A new layer goes under the last one, lined up with it, while it fits; else where it would land on its own. */
    private fun stagger(l: JSONObject): JSONObject {
        val last = layers.optJSONObject(layers.length() - 1) ?: return l
        if (l.optString("type") == "picture") return l
        val (lx, ly, _, lh) = bounds(last)
        val (x0, y0, _, h) = bounds(l)
        val y = ly + lh + 8
        if (y + h > WidgetCreator.height(design)) return l
        l.put("x", l.optInt("x") + lx - x0).put("y", l.optInt("y") + y - y0)
        return l
    }

    private fun showOverlay(view: View) {
        closeOverlay()
        overlay = view
        screen.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun closeOverlay() {
        overlay?.let { screen.removeView(it) }
        overlay = null
    }

    private fun deleteLayer() {
        if (layer == null) return
        remember()
        layers.remove(selected)
        selected = min(selected, layers.length() - 1)
        refresh()
    }

    /**
     * The ink sheet, as the add-layer sheet: the four theme inks, then your own colour typed as hex. The swatch and use
     * follow the field only once it reads as a colour, so a half-typed value never paints anything.
     */
    private fun pickInk(key: String) {
        val l = layer ?: return
        val now = l.optString(key, if (key == "back") "dim" else "fg")
        val list = column()
        WidgetCreator.INKS.forEachIndexed { i, name ->
            list.addView(sheetRow(inkLine(name, arrow = false), if (name == now) "✓" else "", name == now) {
                closeOverlay(); remember(); l.put(key, name); refresh()
            }, LinearLayout.LayoutParams(-1, dp(this, 40f)).apply { if (i > 0) topMargin = dp(this@WidgetCreatorActivity, 6f) })
        }
        val own = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val swatch = text("■", runCatching { Color.parseColor(now) }.getOrDefault(dim), 18f).apply { gravity = Gravity.CENTER }
        val field = field(if (now.startsWith("#")) now else "#", "#RRGGBB")
        val use = box(getString(R.string.widget_creator_use), true) {}
        fun parse(): Int? = field.text.toString().trim().let { t -> if (Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})").matches(t)) Color.parseColor(t) else null }
        fun paint() { val c = parse(); if (c != null) swatch.setTextColor(c); use.alpha = if (c != null) 1f else 0.4f }
        field.addTextChangedListener(watcher { paint() })
        field.setOnFocusChangeListener { v, has -> if (has) (v as EditText).post { v.selectAll() } }
        use.setOnClickListener { val c = parse() ?: return@setOnClickListener; closeOverlay(); remember(); l.put(key, String.format("#%08X", c)); refresh() }
        paint()
        own.addView(swatch, LinearLayout.LayoutParams(dp(this, 30f), -1))
        own.addView(field, LinearLayout.LayoutParams(0, -1, 1f))
        own.addView(use, LinearLayout.LayoutParams(dp(this, 64f), -1).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) })
        list.addView(frame(legend(getString(R.string.widget_creator_ink_custom)), own), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 4f) })
        list.addView(closeRow())
        showSheet(getString(R.string.widget_creator_ink_for, if (key == "back") getString(R.string.widget_creator_back) else getString(R.string.widget_creator_ink)), list, top = true)
    }

    /** A sheet's row, outlined as the add-layer rows: [label] on the left, [note] quiet on the right. */
    private fun sheetRow(label: CharSequence, note: String, on: Boolean = false, action: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(this@WidgetCreatorActivity, 10f), 0, dp(this@WidgetCreatorActivity, 10f), 0)
        background = outline(if (on) accent else line)
        setOnClickListener { action() }
        addView(text(label, if (on) accent else ink), LinearLayout.LayoutParams(0, -2, 1f))
        addView(text(note, dim, 11f))
    }

    /** The row of five slots under a sheet, close in the last. */
    private fun closeRow() = LinearLayout(this).apply {
        (0 until 4).forEach { addView(View(context), cell(it)) }
        addView(box(getString(R.string.widget_creator_close)) { closeOverlay() }, cell(4))
        layoutParams = LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 10f) }
    }

    /** An outlined one-line field in the creator's font and colours. */
    private fun field(value: String, hint: String) = EditText(this).apply {
        setText(value)
        this.hint = hint
        setSingleLine(true)
        typeface = Tuils.getTypeface(this@WidgetCreatorActivity)
        textSize = 13f
        setTextColor(ink); setHintTextColor(dim)
        background = outline(line)
        setPadding(dp(this@WidgetCreatorActivity, 10f), 0, dp(this@WidgetCreatorActivity, 10f), 0)
    }

    /**
     * A framed sheet over a dimmed creator, as the add-layer sheet. [top] puts it at the top of the screen, where a
     * keyboard can never cover its buttons.
     */
    private fun showSheet(title: String, body: View, top: Boolean = false) {
        val sheet = frame(legend(title, accent), body, accent, fill = page)
        val scrim = FrameLayout(this).apply {
            setBackgroundColor((page and 0x00FFFFFF) or (0xA6 shl 24))
            isClickable = true
            setOnClickListener { closeOverlay() }
            val m = dp(this@WidgetCreatorActivity, 12f)
            addView(sheet.apply { isClickable = true }, FrameLayout.LayoutParams(-1, -2, if (top) Gravity.TOP else Gravity.BOTTOM).apply { setMargins(m, m, m, m) })
        }
        showOverlay(scrim)
    }

    /**
     * Asks for words in the creator's own style: the field starts on what is there now, all of it selected, with the
     * keyboard up. [number] asks for digits. For text, a line under the field names letters the dot font cannot draw.
     */
    private fun ask(title: String, now: String, number: Boolean = false, glyphs: Boolean = false, use: (String) -> Unit) {
        val body = column()
        val input = field(now, title).apply {
            if (number) inputType = android.text.InputType.TYPE_CLASS_PHONE
            setSelectAllOnFocus(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        body.addView(input, LinearLayout.LayoutParams(-1, dp(this, 40f)))
        val warn = text("", accent, 11f).apply { isSingleLine = false; visibility = View.GONE }
        if (glyphs) {
            // Typed as the dot font will draw it: capitals.
            input.filters = input.filters + android.text.InputFilter.AllCaps()
            input.setText(input.text.toString().uppercase())
            fun check(words: String) { val m = missing(words.uppercase()); warn.visibility = if (m.isEmpty()) View.GONE else View.VISIBLE; warn.text = "! " + getString(R.string.widget_creator_warn_glyphs, m) }
            input.addTextChangedListener(watcher { check(it) }); check(now)
        }
        body.addView(warn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 6f) })
        val ime = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        fun done(take: Boolean) { ime.hideSoftInputFromWindow(input.windowToken, 0); closeOverlay(); if (take) use(input.text.toString()) }
        input.setOnEditorActionListener { _, _, _ -> done(true); true }
        body.addView(LinearLayout(this).apply {
            (0 until 3).forEach { addView(View(context), cell(it)) }
            addView(box(getString(R.string.widget_creator_cancel)) { done(false) }, cell(3))
            addView(box(getString(R.string.widget_creator_use), true) { done(true) }, cell(4))
        }, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 10f) })
        showSheet(title, body, top = true)
        input.requestFocus()
        input.post { ime.showSoftInput(input, 0) }
    }

    /** Asks a yes-or-no in the creator's own style. [yes] is drawn in the accent, on the right. */
    private fun confirm(title: String, message: String, yes: String, no: String, onNo: () -> Unit = {}, onYes: () -> Unit) {
        val body = column()
        body.addView(text(message, ink).apply { isSingleLine = false })
        body.addView(LinearLayout(this).apply {
            (0 until 3).forEach { addView(View(context), cell(it)) }
            val buttons = listOf(box(no) { closeOverlay(); onNo() }, box(yes, true) { closeOverlay(); onYes() })
            buttons.forEachIndexed { i, b -> addView(b, cell(3 + i)) }
            // A label too long for one slot gives both buttons two slots each, still equal; none is cut short.
            post {
                if (buttons.any { (it.layout?.getEllipsisCount(0) ?: 0) > 0 }) {
                    removeViewAt(1); removeViewAt(1)
                    buttons.forEach { (it.layoutParams as LinearLayout.LayoutParams).weight = 2f; it.requestLayout() }
                }
            }
        }, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 12f) })
        showSheet(title, body)
    }

    /** The bar's ⋯: what is not needed while making a widget. */
    private fun more() {
        val list = column()
        listOf(Triple(R.string.widget_creator_rename, R.string.widget_creator_rename_hint) { closeOverlay(); rename() },
            Triple(R.string.widget_creator_code, R.string.widget_creator_code_hint) { closeOverlay(); openCode() },
            Triple(R.string.widget_creator_delete_widget, R.string.widget_creator_delete_widget_hint) { closeOverlay(); deleteWidget() }).forEachIndexed { i, (label, hint, run) ->
            list.addView(sheetRow(getString(label), getString(hint)) { run() }, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { if (i > 0) topMargin = dp(this@WidgetCreatorActivity, 6f) })
        }
        list.addView(closeRow())
        showSheet(getString(R.string.widget_creator_more_title), list)
    }

    /** Deletes the widget for good, after asking; a widget never saved just closes. */
    private fun deleteWidget() {
        val id = widgetId ?: run { finish(); return }
        confirm(getString(R.string.widget_creator_delete_widget), getString(R.string.widget_creator_delete_widget_ask, LuaWidgetManager.getName(id) ?: id),
            getString(R.string.widget_creator_delete), getString(R.string.widget_creator_stay)) {
            LuaWidgetManager.delete(id)
            finish()
        }
    }

    /**
     * A text layer's own words, to type: what a tap on it in the preview, or on its chosen row, opens. A live value
     * stays live unless words were typed, or words are what was [picked] for it.
     */
    private fun editWords(l: JSONObject, picked: Boolean = false) {
        if (l.optString("type") != "text") return
        val now = l.optString("text")
        ask(getString(R.string.widget_creator_text_title), now, glyphs = true) { words ->
            val typed = words.trim().takeIf { it.isNotEmpty() && it != now.uppercase().trim() }
            if (typed == null && (!picked || l.optString("value") == "text")) return@ask
            remember(); l.put("value", "text"); typed?.let { l.put("text", it) }; refresh()
        }
    }

    /** The value picker: a screen of its own over the creator, grouped, each value with what it reads now. */
    private fun pickValue() {
        val l = layer ?: return
        val text = l.optString("type") == "text"
        val values = WidgetCreator.VALUES.filter { if (text) it.text != null else it.share != null }
        var pick: String? = l.optString("value").takeIf { key -> values.any { it.key == key } }
        val groups = column()
        val sheet = column()
        sheet.setPadding(dp(this, 12f), dp(this, 8f), dp(this, 12f), dp(this, 12f))
        sheet.setBackgroundColor(page)
        sheet.isClickable = true
        sheet.addView(header(getString(R.string.widget_creator_value_title), text("${typeLabel(l.optString("type"))} · ${l.optString("name")}", dim, 12f)) { closeOverlay() })
        val search = EditText(this).apply {
            hint = getString(R.string.widget_creator_value_search)
            setSingleLine(true)
            typeface = Tuils.getTypeface(this@WidgetCreatorActivity)
            textSize = 13f
            setTextColor(ink); setHintTextColor(dim)
            background = outline(line)
            setPadding(dp(this@WidgetCreatorActivity, 10f), 0, dp(this@WidgetCreatorActivity, 10f), 0)
        }
        val body = column()
        body.addView(frame(legend(getString(R.string.widget_creator_value_for, l.optString("name"))), search.also {
            it.layoutParams = LinearLayout.LayoutParams(-1, dp(this, 38f))
        }))
        if (text) body.addView(frame(legend(getString(R.string.widget_creator_value_text)), valueRow(getString(R.string.widget_creator_own_words),
            if (l.optString("value") == "text") "\"${l.optString("text")}\"" else "abc", l.optString("value") == "text") {
            closeOverlay(); editWords(l, picked = true)
        }, rows = true))
        body.addView(groups)
        body.addView(text(getString(R.string.widget_creator_value_note), dim, 11f).apply {
            isSingleLine = false; setPadding(dp(this@WidgetCreatorActivity, 2f), dp(this@WidgetCreatorActivity, 8f), dp(this@WidgetCreatorActivity, 2f), 0)
        })
        fun draw() {
            groups.removeAllViews()
            val query = search.text.toString().trim()
            listOf(R.string.widget_creator_group_time to listOf("time.", "date."), R.string.widget_creator_group_phone to listOf("battery.", "notifications."),
                R.string.widget_creator_group_media to listOf("music.", "weather.")).forEach { (title, prefixes) ->
                val shown = values.filter { v -> prefixes.any { v.key.startsWith(it) } && (query.isEmpty() || v.key.contains(query, true) || valueLabel(v.key, !text).contains(query, true)) }
                if (shown.isEmpty()) return@forEach
                val list = column()
                shown.forEach { v -> list.addView(valueRow(valueLabel(v.key, !text), live(v.key, !text), v.key == pick) { pick = v.key; draw() }) }
                groups.addView(frame(legend(getString(title)), list, rows = true))
            }
        }
        search.addTextChangedListener(watcher { draw() })
        draw()
        sheet.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        sheet.addView(LinearLayout(this).apply {
            (0 until 3).forEach { addView(View(context), cell(it)) }
            addView(box(getString(R.string.widget_creator_cancel)) { closeOverlay() }, cell(3))
            addView(box(getString(R.string.widget_creator_use), true) {
                val key = pick ?: return@box
                remember(); l.put("value", key); closeOverlay(); refresh()
            }, cell(4))
        }, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        showOverlay(sheet)
    }

    /** A picker row: the name, and on the right what it reads now; the chosen one tinted, behind a ">". */
    private fun valueRow(name: String, now: String, on: Boolean, action: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(this@WidgetCreatorActivity, 10f), 0, dp(this@WidgetCreatorActivity, 10f), 0)
        if (on) setBackgroundColor(tint)
        setOnClickListener { action() }
        addView(text(if (on) "> $name" else name, if (on) accent else ink), LinearLayout.LayoutParams(0, -2, 1f))
        addView(text(now, dim).apply { maxWidth = dp(this@WidgetCreatorActivity, 170f) })
        layoutParams = LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 34f))
    }

    private fun pickPicture() {
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQUEST_PICTURE)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICTURE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val l = layer?.takeIf { it.optString("type") == "picture" } ?: return
        val url = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
            val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            // A camera keeps a photo as the sensor saw it, with how to turn it beside it.
            val turn = if (android.os.Build.VERSION.SDK_INT < 24) 0f else runCatching {
                contentResolver.openInputStream(uri)?.use { ohi.andre.consolelauncher.notes.JournalImages.turn(android.media.ExifInterface(it)) }
            }.getOrNull() ?: 0f
            LuaImages.saveLocal(checkNotNull(bitmap).let {
                if (turn == 0f) it else android.graphics.Bitmap.createBitmap(it, 0, 0, it.width, it.height, android.graphics.Matrix().apply { postRotate(turn) }, true)
            })
        }.getOrNull()
        if (url == null) { say(getString(R.string.widget_creator_picture_failed)); return }
        remember(); l.put("picture", url); refresh()
    }

    /** Where a widget saved for the first time may go: the home the creator was opened from, or the mode's own. */
    private val place: String?
        get() = intent.getStringExtra(EXTRA_PLACE) ?: ohi.andre.consolelauncher.managers.lua.WidgetPlacement.forMode(
            ohi.andre.consolelauncher.managers.settings.LauncherMode.current())

    /** After a new widget's first save: asks, and only then puts it on that home, as the next thing it shows. */
    private fun offerPlace() {
        val where = place ?: return
        val id = widgetId ?: return
        confirm(getString(R.string.widget_creator_place_title), getString(R.string.widget_creator_place_ask, design.optString("name"),
            getString(when (where) {
                ohi.andre.consolelauncher.managers.lua.WidgetPlacement.TERMINAL -> R.string.widget_creator_place_terminal
                ohi.andre.consolelauncher.managers.lua.WidgetPlacement.MONO -> R.string.widget_creator_place_mono
                else -> R.string.widget_creator_place_pane
            })), getString(R.string.widget_creator_place_yes), getString(R.string.widget_creator_place_no)) {
            ohi.andre.consolelauncher.managers.lua.WidgetPlacement.request(id, where); finish()
        }
    }

    /** Your own widgets' ids, as the homes list them, with the names they show. */
    private fun own(): Map<String, String> {
        val shipped = ohi.andre.consolelauncher.managers.lua.BundledWidgets.entries(this).map { it.id }.toSet()
        return LuaWidgetManager.listIds().filterNotNull().filter { it !in shipped && LuaWidgetManager.getScriptType(it) != "app" }
            .associateWith { LuaWidgetManager.getName(it) ?: it }
    }

    /**
     * Writes the widget; true when it was saved. A new widget takes an id from its name that no other widget has, and a
     * new name that another of your widgets has already gets a number.
     */
    private fun save(): Boolean {
        val typed = design.optString("name").trim().ifEmpty { getString(R.string.widget_creator_new_name) }
        val own = own()
        val name = if (typed == own[widgetId]) typed else WidgetCreator.nameFor(typed, own.filterKeys { it != widgetId }.values)
        design.put("name", name)
        return try {
            val id = widgetId ?: WidgetCreator.idFor(name, LuaWidgetManager::exists)
            LuaWidgetManager.save(id, name, WidgetCreator.generate(design, id))
            LuaWidgetManager.approve(id)
            LuaWidgetManager.setEnabled(id, true)
            widgetId = id
            kept = design.toString(); savedDesign = kept
            if (name != typed) refresh() else paintUndo()
            say(getString(R.string.widget_creator_saved, name))
            true
        } catch (e: Exception) {
            say(getString(R.string.widget_creator_save_failed, e.message))
            false
        }
    }

    private fun openCode() {
        if (!save()) return
        WidgetEditorActivity.openWidget(this, widgetId)
        finish()
    }

    // ---- names ----

    private fun glyph(type: String) = when (type) { "text" -> "T"; "rect" -> "▭"; "circle" -> "○"; "bar" -> "▬"; "ring" -> "◔"; "picture" -> "▣"; else -> "—" }

    private fun typeHint(type: String) = getString(when (type) {
        "text" -> R.string.widget_creator_type_text_hint; "rect" -> R.string.widget_creator_type_rect_hint; "circle" -> R.string.widget_creator_type_circle_hint
        "bar" -> R.string.widget_creator_type_bar_hint; "ring" -> R.string.widget_creator_type_ring_hint; "picture" -> R.string.widget_creator_type_picture_hint
        else -> R.string.widget_creator_type_line_hint
    })

    private fun typeLabel(type: String) = getString(when (type) {
        "text" -> R.string.widget_creator_type_text; "rect" -> R.string.widget_creator_type_rect; "circle" -> R.string.widget_creator_type_circle
        "bar" -> R.string.widget_creator_type_bar; "ring" -> R.string.widget_creator_type_ring; "picture" -> R.string.widget_creator_type_picture
        else -> R.string.widget_creator_type_line
    })

    private fun inkName(ink: String) = when (ink) {
        "fg" -> getString(R.string.widget_creator_ink_fg); "dim" -> getString(R.string.widget_creator_ink_dim)
        "accent" -> getString(R.string.widget_creator_ink_accent); "bg" -> getString(R.string.widget_creator_ink_bg)
        else -> ink
    }

    private fun cornersName(corners: String) = getString(when (corners) {
        "top" -> R.string.widget_creator_corners_top; "bottom" -> R.string.widget_creator_corners_bottom; else -> R.string.widget_creator_corners_all
    })

    private fun readingName(reading: Int) = when (reading) { LIVE -> R.string.widget_creator_reading_live; EMPTY -> R.string.widget_creator_reading_empty; else -> R.string.widget_creator_reading_sample }

    private fun alignName(align: String) = getString(when (align) {
        "center" -> R.string.widget_creator_align_center; "right" -> R.string.widget_creator_align_right; else -> R.string.widget_creator_align_left
    })

    private fun valueName(l: JSONObject): String {
        val key = l.optString("value")
        return if (key == "text" || WidgetCreator.value(key) == null) getString(R.string.widget_creator_value_text) else valueLabel(key, l.optString("type") != "text")
    }

    private fun valueLabel(key: String, share: Boolean): String = getString(if (share) when (key) {
        "time.hm" -> R.string.widget_creator_s_time_hm; "time.hms" -> R.string.widget_creator_s_time_hms
        "date.year" -> R.string.widget_creator_s_date_year; "battery.pct" -> R.string.widget_creator_s_battery_pct
        else -> R.string.widget_creator_s_music_line
    } else when (key) {
        "time.hm" -> R.string.widget_creator_v_time_hm; "time.hm12" -> R.string.widget_creator_v_time_hm12
        "time.hms" -> R.string.widget_creator_v_time_hms; "date.short" -> R.string.widget_creator_v_date_short
        "date.day" -> R.string.widget_creator_v_date_day; "date.dm" -> R.string.widget_creator_v_date_dm
        "date.year" -> R.string.widget_creator_v_date_year; "battery.pct" -> R.string.widget_creator_v_battery_pct
        "battery.state" -> R.string.widget_creator_v_battery_state; "notifications.count" -> R.string.widget_creator_v_notifications_count
        "notifications.last" -> R.string.widget_creator_v_notifications_last; "music.title" -> R.string.widget_creator_v_music_title
        "music.artist" -> R.string.widget_creator_v_music_artist; "music.line" -> R.string.widget_creator_v_music_line
        "weather.temp" -> R.string.widget_creator_v_weather_temp; else -> R.string.widget_creator_v_weather_sky
    })

    // ---- what it reads now ----

    /**
     * The preview's readings: none set for samples (the widget's own preview data), else the phone's now, or empty. Time,
     * date and battery a preview reads itself, as on home, so live they run on; the rest it may not, and is told.
     */
    private fun fixed(): ((WidgetCreator.Value, Boolean) -> String?)? = when (reading) {
        LIVE -> { v, share -> if (!told(v.key)) null else if (share) "%.4f".format(java.util.Locale.ENGLISH, share(v.key)) else live(v.key, false) }
        EMPTY -> { v, share -> if (share) (if (v.key.startsWith("music.")) "0" else null) else empty(v.key) }
        else -> null
    }

    private fun told(key: String) = listOf("music.", "notifications.", "weather.").any(key::startsWith)

    /** What a live preview is told now: once it reads differently, the preview is made again. */
    private fun readings(): String = if (reading != LIVE) "" else
        (0 until layers.length()).map { layers.getJSONObject(it) }.filter { told(it.optString("value")) }.joinToString("\n") { layerValue(it) }

    /** What a value reads with nothing to show: no song, no notifications, no weather yet. Time and battery always read. */
    private fun empty(key: String): String? = when (key) {
        "music.title", "music.line" -> "-"
        "music.artist", "notifications.last", "battery.state" -> ""
        "notifications.count" -> "0"
        "weather.temp", "weather.sky" -> "--"
        else -> null
    }

    private var battery: Intent? = null
    private var batteryAt = 0L

    /** [key] as a share now, 0 to 1. */
    private fun share(key: String): Double {
        val now = java.util.Calendar.getInstance()
        val hour = now.get(java.util.Calendar.HOUR_OF_DAY); val min = now.get(java.util.Calendar.MINUTE); val sec = now.get(java.util.Calendar.SECOND)
        return when (key) {
            "time.hm" -> (hour * 3600 + min * 60 + sec) / 86400.0
            "time.hms" -> sec / 60.0
            "date.year" -> (now.get(java.util.Calendar.DAY_OF_YEAR) - 1) / 365.0
            "battery.pct" -> batteryPct() / 100.0
            else -> runCatching { ExternalMusicControl.nowPlaying(this) }.getOrNull()?.takeIf { it.duration > 0 }?.let { it.position.toDouble() / it.duration } ?: 0.0
        }
    }

    private fun batteryPct(): Int {
        if (System.currentTimeMillis() - batteryAt > 10_000L) { battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); batteryAt = System.currentTimeMillis() }
        return battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / max(1, it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)) } ?: 0
    }

    /** [key] as the widget would show it now ([share]: as a share, in %). Weather is the widget's own fetch, so it reads "--" here. */
    private fun live(key: String, share: Boolean): String {
        val now = java.util.Calendar.getInstance()
        val en = java.util.Locale.ENGLISH
        fun two(n: Int) = String.format(en, "%02d", n)
        val hour = now.get(java.util.Calendar.HOUR_OF_DAY); val min = now.get(java.util.Calendar.MINUTE); val sec = now.get(java.util.Calendar.SECOND)
        val pct = batteryPct()
        val song = if (key.startsWith("music.")) runCatching { ExternalMusicControl.nowPlaying(this) }.getOrNull() else null
        if (share) return "${(share(key) * 100).roundToInt()}%"
        val notes = { NotificationService.feed.filter { !it.groupSummary } }
        fun date(pattern: String) = java.text.SimpleDateFormat(pattern, en).format(now.time).uppercase(en)
        return when (key) {
            "time.hm" -> "${two(hour)}:${two(min)}"
            "time.hm12" -> "${(hour % 12).let { if (it == 0) 12 else it }}:${two(min)} ${if (hour < 12) "AM" else "PM"}"
            "time.hms" -> "${two(hour)}:${two(min)}:${two(sec)}"
            "date.short" -> date("EEE dd MMM")
            "date.day" -> date("EEEE")
            "date.dm" -> date("dd MMM")
            "date.year" -> date("yyyy")
            "battery.pct" -> "$pct%"
            "battery.state" -> if (battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING) "CHARGING" else "-"
            "notifications.count" -> notes().size.toString()
            "notifications.last" -> notes().maxByOrNull { it.time }?.title.orEmpty().ifEmpty { "-" }
            "music.title" -> song?.title ?: "-"
            "music.artist" -> song?.artist ?: "-"
            "music.line" -> song?.title?.let { "$it - ${song.artist.orEmpty()}" } ?: "-"
            "weather.temp" -> "--°"
            else -> "--"
        }
    }

    // ---- small views ----

    private val ink get() = TuixtTheme.textColor()
    private val dim get() = TuixtTheme.color(Theme.muted_text_color)
    private val accent get() = TuixtTheme.accentColor()
    private val page get() = TuixtTheme.surfaceColor()
    /** Frame lines: the soft colour, a little quieter than words. */
    private val line get() = SettingsColorSafety.composite((dim and 0x00FFFFFF) or (0xB3 shl 24), page)
    /** The preview's ground, a touch lighter than the page. */
    private val panel get() = SettingsColorSafety.composite((ink and 0x00FFFFFF) or (0x0D shl 24), page)
    /** Behind the chosen row. */
    private val tint get() = SettingsColorSafety.composite((accent and 0x00FFFFFF) or (0x24 shl 24), page)

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(value: CharSequence, color: Int, size: Float = 13f) = TextView(this).apply {
        text = value
        setTextColor(color)
        textSize = size
        typeface = Tuils.getTypeface(this@WidgetCreatorActivity)
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun outline(color: Int, dashed: Boolean = false, fill: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        val one = dp(this@WidgetCreatorActivity, 1f)
        if (dashed) setStroke(one, color, 4f * one, 3f * one) else setStroke(one, color)
    }

    /** A frame's name, cut into its top line. */
    private fun legend(value: String, color: Int = dim) = text(value, color, 12f).apply {
        setBackgroundColor(page)
        letterSpacing = 0.04f
        setPadding(dp(this@WidgetCreatorActivity, 6f), 0, dp(this@WidgetCreatorActivity, 6f), 0)
    }

    /** A thin frame with [legend] in its top line, as the media player frames its lists. [rows]: rows run to the frame's sides. */
    private fun frame(legend: TextView, body: View, color: Int = line, rows: Boolean = false, fill: Int = Color.TRANSPARENT, stretch: Boolean = false) = FrameLayout(this).apply {
        val side = if (rows) 0 else dp(this@WidgetCreatorActivity, 10f)
        // [stretch]: the frame fills the height it is given, and so does its body.
        val tall = if (stretch) -1 else -2
        val inner = FrameLayout(context).apply {
            background = outline(color, fill = fill)
            setPadding(side, dp(this@WidgetCreatorActivity, if (rows) 12f else 16f), side, dp(this@WidgetCreatorActivity, if (rows) 4f else 10f))
            addView(body, FrameLayout.LayoutParams(-1, tall))
        }
        addView(inner, FrameLayout.LayoutParams(-1, tall).apply { topMargin = dp(this@WidgetCreatorActivity, 7f) })
        addView(legend, FrameLayout.LayoutParams(-2, dp(this@WidgetCreatorActivity, 15f)).apply { leftMargin = dp(this@WidgetCreatorActivity, 8f) })
        legend.gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 6f) }
    }

    /** The screen's top row: a back button, the name in bold, and [right], quiet, at the end. */
    private fun header(title: String, right: TextView, back: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(box("<") { back() }, LinearLayout.LayoutParams(dp(this@WidgetCreatorActivity, 44f), -1))
        addView(text(title, ink, 14f).apply { setTypeface(typeface, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 8f) })
        addView(right, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(this@WidgetCreatorActivity, 8f) })
        layoutParams = LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 44f))
    }

    /** An outlined button; [on] draws it in the accent, never filled. */
    private fun box(label: String, on: Boolean = false, action: () -> Unit) = text(label, if (on) accent else ink, 12f).apply {
        gravity = Gravity.CENTER
        background = outline(if (on) accent else line)
        setPadding(dp(this@WidgetCreatorActivity, 4f), 0, dp(this@WidgetCreatorActivity, 4f), 0)
        isClickable = true
        setOnClickListener { action() }
    }

    /** One of five equal slots in a row, 6dp apart. */
    private fun cell(index: Int) = LinearLayout.LayoutParams(0, -1, 1f).apply { if (index > 0) marginStart = dp(this@WidgetCreatorActivity, 6f) }

    /** A half-width button that opens a choice: its name, quiet, on the left; the choice on the right. */
    private fun drop(name: String, value: CharSequence, color: Int, action: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = outline(line)
        setPadding(dp(this@WidgetCreatorActivity, 8f), 0, dp(this@WidgetCreatorActivity, 8f), 0)
        setOnClickListener { action() }
        addView(text(name, dim, 12f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(text(value, color, 12f))
    }

    /** Arrows in a cross that move the layer a cell per tap, and keep moving while held; [at] shows where it is and its size. */
    private fun crossPad(l: JSONObject, at: TextView): View {
        fun show() { at.text = placeText(l) }
        show()
        val size = dp(this, 30f)
        val pad = column()
        listOf(listOf(null, "↑" to (0 to -1), null), listOf("←" to (-1 to 0), null, "→" to (1 to 0)), listOf(null, "↓" to (0 to 1), null)).forEach { arrows ->
            val row = LinearLayout(this)
            arrows.forEach { arrow ->
                row.addView(if (arrow == null) View(this) else box(arrow.first) {}.also { view ->
                    view.textSize = 14f
                    held(view) { n ->
                        val (dx, dy) = arrow.second
                        if (dx != 0) l.put("x", (l.optInt("x") + n * dx).coerceIn(rangeX)) else l.put("y", (l.optInt("y") + n * dy).coerceIn(rangeY))
                        show()
                    }
                }, LinearLayout.LayoutParams(size, size))
            }
            pad.addView(row)
        }
        return pad
    }

    /**
     * Runs [change] to a size of [l] and moves the layer so its centre stays where it was, kept on the canvas when it
     * fits: growing text no longer runs off to the right. Radius and thickness change no size, so they move nothing.
     */
    private fun keepCentre(l: JSONObject, key: String, change: () -> Unit) {
        if (key !in listOf("size", "w", "h")) { change(); return }
        val (x0, y0, w0, h0) = bounds(l)
        change()
        val (x1, y1, w1, h1) = bounds(l)
        l.put("x", l.optInt("x") + WidgetCreator.recentre(x0, w0, w1, WidgetCreator.width(design)) - x1)
        l.put("y", l.optInt("y") + WidgetCreator.recentre(y0, h0, h1, WidgetCreator.height(design)) - y1)
    }

    /** One of the layer's sizes: its name, + above the number, − below it. */
    private fun stepper(l: JSONObject, key: String): View {
        val box = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        box.addView(text(getString(when (key) {
            "w" -> R.string.widget_creator_w; "h" -> R.string.widget_creator_h
            "size" -> R.string.widget_creator_size; "r" -> R.string.widget_creator_radius; else -> R.string.widget_creator_thick
        }), dim, 11f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, dp(this, 16f)))
        val value = text(l.optInt(key).toString(), ink).apply { gravity = Gravity.CENTER; background = outline(line, dashed = true) }
        val range = when (key) {
            "size" -> 1..16; "w" -> 1..WidgetCreator.width(design); "h" -> 1..WidgetCreator.height(design); "r" -> 0..32; else -> 1..32
        }
        value.setOnClickListener {
            ask("${(box.getChildAt(0) as TextView).text} · ${range.first}–${range.last}", l.optInt(key).toString(), number = true) { words ->
                val n = words.trim().toIntOrNull() ?: return@ask
                remember(); keepCentre(l, key) { l.put(key, n.coerceIn(range)) }; refresh()
            }
        }
        fun step(by: Int) = { n: Int -> keepCentre(l, key) { l.put(key, (l.optInt(key) + by * n).coerceIn(range)) }; value.text = l.optInt(key).toString() }
        box.addView(box("+") {}.also { it.textSize = 14f; held(it, step(1)) }, LinearLayout.LayoutParams(-1, dp(this, 26f)))
        box.addView(value, LinearLayout.LayoutParams(-1, dp(this, 22f)))
        box.addView(box("−") {}.also { it.textSize = 14f; held(it, step(-1)) }, LinearLayout.LayoutParams(-1, dp(this, 26f)))
        return box
    }

    /**
     * Runs [step] by 1 on touch and again while held, speeding up the longer the hold: steps of 1, then 2, 4 and 8
     * half a second apart. The whole hold is one undo step.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun held(view: View, step: (Int) -> Unit) {
        var added = false
        var since = 0L
        val again = object : Runnable {
            override fun run() {
                val repeating = android.os.SystemClock.uptimeMillis() - since - 400L
                step(1 shl (repeating / 500L).toInt().coerceIn(0, 3)); changed(); handler.postDelayed(this, 150L)
            }
        }
        view.setOnClickListener(null)
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    val before = undo.size; remember(); added = undo.size > before
                    since = android.os.SystemClock.uptimeMillis()
                    step(1); changed(); handler.postDelayed(again, 400L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    handler.removeCallbacks(again)
                    if (added && undo.lastOrNull() == design.toString()) undo.removeAt(undo.size - 1)
                }
            }
            true
        }
    }

    private fun watcher(onText: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = onText(s?.toString().orEmpty())
    }

    /** The preview's ground: a touch lighter than the page, with a faint dot grid. */
    private inner class PreviewGround : Drawable() {
        private val fill = Paint()
        private val dot = Paint()
        override fun draw(canvas: Canvas) {
            // Mono's preview stands on Mono's paper, with its dots in Mono's ink.
            val ground = if (mono) ohi.andre.consolelauncher.managers.settings.MonoMode.paper() else panel
            val pen = if (mono) ohi.andre.consolelauncher.managers.settings.MonoMode.ink() else ink
            fill.color = ground
            dot.color = SettingsColorSafety.composite((pen and 0x00FFFFFF) or (0x1F shl 24), ground)
            canvas.drawRect(bounds, fill)
            val step = dp(this@WidgetCreatorActivity, 6f); val one = dp(this@WidgetCreatorActivity, 1f).toFloat()
            var y = bounds.top + step / 2
            while (y < bounds.bottom) {
                var x = bounds.left + step / 2
                while (x < bounds.right) { canvas.drawRect(x.toFloat(), y.toFloat(), x + one, y + one, dot); x += step }
                y += step
            }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    companion object {
        private const val REQUEST_PICTURE = 7301
        private const val SAMPLE = 0
        private const val LIVE = 1
        private const val EMPTY = 2
        private const val EXTRA_NAME = "name"
        private const val EXTRA_ID = "id"
        private const val EXTRA_PLACE = "place"

        /** Whether [id] is your own widget, so it can be edited: not one that ships with Re:TUI, and not an app. */
        @JvmStatic
        fun editable(context: Context, id: String?): Boolean = !id.isNullOrEmpty() && LuaWidgetManager.exists(id) &&
            LuaWidgetManager.getScriptType(id) != "app" && ohi.andre.consolelauncher.managers.lua.BundledWidgets.entries(context).none { it.id == id }

        /** Edits your widget [id]: in the creator when it made it and it is unchanged, else in the code editor. */
        @JvmStatic
        fun edit(context: Context, id: String) {
            if (WidgetCreator.isCreatorScript(LuaWidgetManager.readScript(id))) open(context, null, id = id)
            else WidgetEditorActivity.openWidget(context, id)
        }

        /** Opens the creator: on the widget [id], or the one called [name] when there is one, else on a new widget (named [name]). */
        @JvmStatic
        fun open(context: Context, name: String?, place: String? = null, id: String? = null) {
            context.startActivity(Intent(context, WidgetCreatorActivity::class.java).apply {
                if (!name.isNullOrBlank()) putExtra(EXTRA_NAME, name)
                place?.let { putExtra(EXTRA_PLACE, it) }
                id?.let { putExtra(EXTRA_ID, it) }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}
