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
import android.widget.Toast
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
    private val undo = ArrayList<String>()
    private var selected = -1
    private var mono = false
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
    /** A sheet or the value picker, over the screen; back closes it first. */
    private var overlay: View? = null
    /** Rows whose right column reads a value now; the ticker keeps them current. */
    private val liveRows = ArrayList<Pair<TextView, JSONObject>>()
    private var tile: TerminalLuaTile? = null
    private val rebuild = Runnable { showPreview() }
    private val ticker = object : Runnable {
        override fun run() { tile?.tick(); liveRows.forEach { (view, l) -> view.text = layerValue(l) }; handler.postDelayed(this, 1000L) }
    }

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

        val content = column()
        previewLegend = legend("")
        previewHost = FrameLayout(this).apply { background = PreviewGround() }
        chips = LinearLayout(this)
        content.addView(frame(previewLegend, column().apply {
            addView(previewHost, LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 150f)))
            addView(chips, LinearLayout.LayoutParams(-1, dp(this@WidgetCreatorActivity, 32f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        }))
        layerTitle = legend("")
        layerList = column()
        content.addView(frame(layerTitle, layerList))
        propsLegend = legend("")
        props = column()
        propsFrame = frame(propsLegend, props)
        content.addView(propsFrame)
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this)
        undoButton = box(getString(R.string.widget_creator_undo)) { undoLast() }
        listOf(box(getString(R.string.widget_creator_add)) { addLayer() }, box(getString(R.string.widget_creator_delete)) { deleteLayer() },
            box(getString(R.string.widget_creator_code)) { openCode() }, undoButton, box(getString(R.string.widget_creator_save), true) { save() })
            .forEachIndexed { i, b -> bar.addView(b, cell(i)) }
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(this, 44f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        setContentView(screen)

        open()
    }

    /** Opens the widget the intent names: its design, a copy of a design changed as code, or a new one. */
    private fun open() {
        val name = intent.getStringExtra(EXTRA_NAME)?.trim().orEmpty()
        val id = LuaWidgetManager.idFromName(name).takeIf { name.isNotEmpty() && LuaWidgetManager.exists(it) }
        if (id == null) {
            design = WidgetCreator.newDesign(name.ifEmpty { getString(R.string.widget_creator_new_name) })
        } else {
            val script = LuaWidgetManager.readScript(id)
            val found = WidgetCreator.designOf(script)
            when {
                found != null && WidgetCreator.isCreatorScript(script, id) -> { widgetId = id; design = found }
                found != null -> {
                    design = found.put("name", found.optString("name") + " 2")
                    TuixtDialog.showConfirm(this, getString(R.string.widget_creator_code_widget_title),
                        getString(R.string.widget_creator_code_widget, LuaWidgetManager.getName(id) ?: id),
                        getString(R.string.widget_creator_copy), getString(R.string.widget_creator_leave), { }, { finish() })
                }
                else -> TuixtDialog.showConfirm(this, getString(R.string.widget_creator_code_widget_title),
                    getString(R.string.widget_creator_not_creator, LuaWidgetManager.getName(id) ?: id),
                    getString(R.string.widget_creator_code_editor), getString(R.string.widget_creator_leave),
                    { WidgetEditorActivity.openWidget(this, id); finish() }, { finish() })
            }
        }
        savedDesign = if (widgetId != null) design.toString() else ""
        selected = if (layers.length() > 0) layers.length() - 1 else -1
        refresh()
    }

    override fun onResume() { super.onResume(); handler.post(ticker) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(ticker) }
    override fun onDestroy() { tile?.release(); handler.removeCallbacksAndMessages(null); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        overlay?.let { closeOverlay(); return }
        if (design.toString() == savedDesign) { finish(); return }
        TuixtDialog.showConfirm(this, getString(R.string.widget_creator_discard_title), getString(R.string.widget_creator_discard),
            getString(R.string.widget_creator_leave), getString(R.string.widget_creator_stay)) { finish() }
    }

    // ---- everything shown ----

    private fun refresh() {
        nameView.text = "${widgetId ?: LuaWidgetManager.idFromName(design.optString("name"))} · ${design.optInt("cols")}×${design.optInt("rows")}"
        previewLegend.text = getString(R.string.widget_creator_preview_legend, getString(if (mono) R.string.widget_creator_mono else R.string.widget_creator_terminal))
        paintUndo()
        drawChips()
        drawLayers()
        drawProps()
        handler.removeCallbacks(rebuild); showPreview()
    }

    private fun changed() {
        handler.removeCallbacks(rebuild); handler.postDelayed(rebuild, 120L)
    }

    /** Remembers the design before a change, for undo. */
    private fun remember() {
        val now = design.toString()
        if (undo.lastOrNull() != now) undo.add(now)
        if (undo.size > 50) undo.removeAt(0)
        paintUndo()
    }

    private fun paintUndo() = undoButton.setTextColor(if (undo.isEmpty()) dim else ink)

    private fun rename() {
        TuixtDialog.showInput(this, getString(R.string.widget_creator_name_hint), design.optString("name"),
            getString(R.string.widget_creator_save), getString(R.string.widget_creator_stay)) { words ->
            if (!words.isNullOrBlank()) { remember(); design.put("name", words.trim()); refresh() }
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
        } + box(getString(R.string.widget_creator_term), !mono) { mono = false; refresh() } +
            box(getString(R.string.widget_creator_mono), mono) { mono = true; refresh() }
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
                setOnClickListener { selected = i; refresh() }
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
        propsLegend.text = "${typeLabel(type)} · ${l.optString("name")}"
        val keys = when (type) {
            "text" -> listOf("size")
            "rect" -> listOf("w", "h", "r")
            "circle" -> listOf("w")
            "ring" -> listOf("w", "thick")
            else -> listOf("w", "h")
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val at = text("", dim, 12f).apply { gravity = Gravity.CENTER }
        top.addView(crossPad(l, at))
        top.addView(at, LinearLayout.LayoutParams(dp(this, 56f), -2))
        keys.forEach { key -> top.addView(stepper(l, key), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) }) }
        (keys.size until 3).forEach { _ -> top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) }) }
        props.addView(top)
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
        if (type == "picture") drops += drop(getString(R.string.widget_creator_type_picture), "${getString(R.string.widget_creator_choose)} ▾", accent) { pickPicture() }
        drops.chunked(2).forEach { pair ->
            val row = LinearLayout(this)
            pair.forEachIndexed { i, v -> row.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = dp(this@WidgetCreatorActivity, 6f) }) }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(this@WidgetCreatorActivity, 6f) })
            props.addView(row, LinearLayout.LayoutParams(-1, dp(this, 36f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        }
    }

    /** "■ text ▾", the square in the ink itself. */
    private fun inkLine(ink: String): CharSequence {
        val colour = when (ink) { "fg" -> this.ink; "dim" -> dim; "accent" -> accent; "bg" -> page
            else -> runCatching { android.graphics.Color.parseColor(ink) }.getOrDefault(this.ink) }
        return android.text.SpannableString("■ ${inkName(ink)} ▾").apply { setSpan(android.text.style.ForegroundColorSpan(colour), 0, 1, 0) }
    }

    // ---- the preview ----

    private fun theme(): LuaCanvasView.Theme =
        if (mono) LuaCanvasView.Theme(ink, panel, ink, mono = true) else LuaCanvasView.Theme(ink, panel, accent)

    private fun showPreview() {
        tile?.release()
        previewHost.removeAllViews()
        val id = widgetId ?: "creator_draft"
        val made = TerminalLuaTile(this, id, WidgetCreator.generate(design, id)) { theme() }
        tile = made
        previewHost.addView(made, FrameLayout.LayoutParams(-1, -1).apply { val m = dp(this@WidgetCreatorActivity, 6f); setMargins(m, m, m, m) })
        previewHost.addView(dragLayer(), FrameLayout.LayoutParams(-1, -1))
        made.start(design.optInt("cols", 4), design.optInt("rows", 2))
    }

    /** Over the preview: a tap picks the layer under the finger, a drag moves the chosen one cell by cell. */
    private fun dragLayer() = object : View(this) {
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moving = false
        val one = dp(this@WidgetCreatorActivity, 1f).toFloat()
        val edge = Paint().apply { style = Paint.Style.STROKE; strokeWidth = one; color = line; pathEffect = DashPathEffect(floatArrayOf(4 * one, 3 * one), 0f) }
        val chosen = Paint(edge).apply { color = accent }
        /** Editor only: dashes where the widget ends, and around the chosen layer. */
        override fun onDraw(canvas: Canvas) {
            val w = WidgetCreator.width(design); val h = WidgetCreator.height(design)
            val m = dp(this@WidgetCreatorActivity, 6f)
            val cell = max(1, min((width - 2 * m) / w, (height - 2 * m) / h)).toFloat()
            val left = m + ((width - 2 * m) / cell.toInt() - w) / 2 * cell; val top = m + ((height - 2 * m) / cell.toInt() - h) / 2 * cell
            val half = one / 2
            canvas.drawRect(left - half, top - half, left + w * cell + half, top + h * cell + half, edge)
            val l = layer ?: return
            val (x0, y0, lw, lh) = bounds(l)
            val gap = 3 * one
            canvas.drawRect(left + x0 * cell - gap, top + y0 * cell - gap, left + (x0 + lw) * cell + gap, top + (y0 + lh) * cell + gap, chosen)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val w = WidgetCreator.width(design); val h = WidgetCreator.height(design)
            val m = dp(this@WidgetCreatorActivity, 6f)
            val cell = max(1, min((width - 2 * m) / w, (height - 2 * m) / h)).toFloat()
            val left = m + ((width - 2 * m) / cell.toInt() - w) / 2 * cell; val top = m + ((height - 2 * m) / cell.toInt() - h) / 2 * cell
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val cx = ((e.x - left) / cell).toInt(); val cy = ((e.y - top) / cell).toInt()
                    hit(cx, cy).takeIf { it >= 0 }?.let { if (it != selected) { selected = it; drawLayers(); drawProps(); invalidate() } }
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
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (moving) drawProps(); return true }
            }
            return true
        }
    }

    /** The top layer at canvas cell (x, y), or -1. Text is measured roughly, as the dot font draws it. */
    private fun hit(x: Int, y: Int): Int {
        for (i in layers.length() - 1 downTo 0) {
            val (x0, y0, w, h) = bounds(layers.getJSONObject(i))
            if (x in x0 until x0 + max(w, 3) && y in y0 - 1 until y0 + h + 1) return i
        }
        return -1
    }

    /** A layer's box in canvas cells: x, y, width, height. Text is measured roughly, as the dot font draws it. */
    private fun bounds(l: JSONObject): List<Int> {
        val lx = l.optInt("x"); val ly = l.optInt("y")
        val (w, h) = when (l.optString("type")) {
            "text" -> l.optInt("size", 1).let { s -> 4 * s * max(1, (if (l.optString("value") == "text") l.optString("text") else layerValue(l)).length) - s to 5 * s }
            "circle", "ring" -> l.optInt("w") to l.optInt("w")
            else -> l.optInt("w") to max(2, l.optInt("h"))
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
                    layers.put(WidgetCreator.newLayer(design, type, count))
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

    private fun pickInk(key: String) {
        val l = layer ?: return
        val inks = WidgetCreator.INKS
        TuixtDialog.showOptions(this, getString(R.string.widget_creator_ink_title), inks.map { inkName(it) } + getString(R.string.widget_creator_ink_custom),
            inks.indexOf(l.optString(key))) { index ->
            if (index < inks.size) { remember(); l.put(key, inks[index]); refresh(); return@showOptions }
            val start = runCatching { android.graphics.Color.parseColor(l.optString(key)) }.getOrDefault(TuixtTheme.accentColor())
            TuixtDialog.showColorPicker(this, start, getString(R.string.widget_creator_ink_title)) { c ->
                remember(); l.put(key, String.format("#%08X", c)); refresh()
            }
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
        if (text) body.addView(frame(legend(getString(R.string.widget_creator_value_text)), valueRow(getString(R.string.widget_creator_own_words), "abc", false) {
            TuixtDialog.showInput(this, getString(R.string.widget_creator_text_title), l.optString("text"),
                getString(R.string.widget_creator_use), getString(R.string.widget_creator_cancel)) { words ->
                remember(); l.put("value", "text"); if (!words.isNullOrBlank()) l.put("text", words.trim()); closeOverlay(); refresh()
            }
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
            LuaImages.saveLocal(checkNotNull(bitmap))
        }.getOrNull()
        if (url == null) { Toast.makeText(this, R.string.widget_creator_picture_failed, Toast.LENGTH_SHORT).show(); return }
        remember(); l.put("picture", url); refresh()
    }

    /** Writes the widget; true when it was saved. A new widget takes an id from its name that no other widget has. */
    private fun save(): Boolean {
        val name = design.optString("name").trim()
        val base = LuaWidgetManager.idFromName(name)
        if (base.isEmpty()) { Toast.makeText(this, R.string.widget_creator_name_needed, Toast.LENGTH_LONG).show(); return false }
        design.put("name", name)
        return try {
            val id = widgetId ?: generateSequence(1) { it + 1 }.map { if (it == 1) base else "${base}_$it" }.first { !LuaWidgetManager.exists(it) }
            LuaWidgetManager.save(id, name, WidgetCreator.generate(design, id))
            LuaWidgetManager.approve(id)
            LuaWidgetManager.setEnabled(id, true)
            widgetId = id
            savedDesign = design.toString()
            Toast.makeText(this, getString(R.string.widget_creator_saved, name), Toast.LENGTH_LONG).show()
            true
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.widget_creator_save_failed, e.message), Toast.LENGTH_LONG).show()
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

    private var battery: Intent? = null
    private var batteryAt = 0L

    /** [key] as the widget would show it now ([share]: as a share, in %). Weather is the widget's own fetch, so it reads "--" here. */
    private fun live(key: String, share: Boolean): String {
        val now = java.util.Calendar.getInstance()
        val en = java.util.Locale.ENGLISH
        fun two(n: Int) = String.format(en, "%02d", n)
        val hour = now.get(java.util.Calendar.HOUR_OF_DAY); val min = now.get(java.util.Calendar.MINUTE); val sec = now.get(java.util.Calendar.SECOND)
        if (System.currentTimeMillis() - batteryAt > 10_000L) { battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); batteryAt = System.currentTimeMillis() }
        val pct = battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / max(1, it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)) } ?: 0
        val song = if (key.startsWith("music.")) runCatching { ExternalMusicControl.nowPlaying(this) }.getOrNull() else null
        if (share) {
            val f = when (key) {
                "time.hm" -> (hour * 3600 + min * 60 + sec) / 86400.0
                "time.hms" -> sec / 60.0
                "date.year" -> (now.get(java.util.Calendar.DAY_OF_YEAR) - 1) / 365.0
                "battery.pct" -> pct / 100.0
                else -> song?.takeIf { it.duration > 0 }?.let { it.position.toDouble() / it.duration } ?: 0.0
            }
            return "${(f * 100).roundToInt()}%"
        }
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
    private fun frame(legend: TextView, body: View, color: Int = line, rows: Boolean = false, fill: Int = Color.TRANSPARENT) = FrameLayout(this).apply {
        val side = if (rows) 0 else dp(this@WidgetCreatorActivity, 10f)
        val inner = FrameLayout(context).apply {
            background = outline(color, fill = fill)
            setPadding(side, dp(this@WidgetCreatorActivity, if (rows) 12f else 16f), side, dp(this@WidgetCreatorActivity, if (rows) 4f else 10f))
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        addView(inner, FrameLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 7f) })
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

    /** Arrows in a cross that move the layer a cell per tap, and keep moving while held; [at] shows where it is. */
    private fun crossPad(l: JSONObject, at: TextView): View {
        fun show() { at.text = "${l.optInt("x")},${l.optInt("y")}" }
        show()
        val size = dp(this, 30f)
        val pad = column()
        listOf(listOf(null, "↑" to (0 to -1), null), listOf("←" to (-1 to 0), null, "→" to (1 to 0)), listOf(null, "↓" to (0 to 1), null)).forEach { arrows ->
            val row = LinearLayout(this)
            arrows.forEach { arrow ->
                row.addView(if (arrow == null) View(this) else box(arrow.first) {}.also { view ->
                    view.textSize = 14f
                    held(view) {
                        l.put("x", (l.optInt("x") + arrow.second.first).coerceIn(0, WidgetCreator.width(design) - 1))
                        l.put("y", (l.optInt("y") + arrow.second.second).coerceIn(0, WidgetCreator.height(design) - 1))
                        show()
                    }
                }, LinearLayout.LayoutParams(size, size))
            }
            pad.addView(row)
        }
        return pad
    }

    /** One of the layer's sizes: its name, + above the number, − below it. */
    private fun stepper(l: JSONObject, key: String): View {
        val box = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        box.addView(text(getString(when (key) {
            "w" -> R.string.widget_creator_w; "h" -> R.string.widget_creator_h
            "size" -> R.string.widget_creator_size; "r" -> R.string.widget_creator_radius; else -> R.string.widget_creator_thick
        }), dim, 11f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, dp(this, 16f)))
        val value = text(l.optInt(key).toString(), ink).apply { gravity = Gravity.CENTER }
        val range = when (key) {
            "size" -> 1..8; "w" -> 1..WidgetCreator.width(design); "h" -> 1..WidgetCreator.height(design); "r" -> 0..16; else -> 1..16
        }
        fun step(by: Int) = { l.put(key, (l.optInt(key) + by).coerceIn(range)); value.text = l.optInt(key).toString() }
        box.addView(box("+") {}.also { it.textSize = 14f; held(it, step(1)) }, LinearLayout.LayoutParams(-1, dp(this, 26f)))
        box.addView(value, LinearLayout.LayoutParams(-1, dp(this, 22f)))
        box.addView(box("−") {}.also { it.textSize = 14f; held(it, step(-1)) }, LinearLayout.LayoutParams(-1, dp(this, 26f)))
        return box
    }

    /** Runs [step] on touch and again while held; the whole hold is one undo step. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun held(view: View, step: () -> Unit) {
        var added = false
        val again = object : Runnable {
            override fun run() { step(); changed(); handler.postDelayed(this, 150L) }
        }
        view.setOnClickListener(null)
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    val before = undo.size; remember(); added = undo.size > before
                    step(); changed(); handler.postDelayed(again, 400L)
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
        private val fill = Paint().apply { color = panel }
        private val dot = Paint().apply { color = SettingsColorSafety.composite((ink and 0x00FFFFFF) or (0x1F shl 24), panel) }
        override fun draw(canvas: Canvas) {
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
        private const val EXTRA_NAME = "name"

        /** Edits your widget [id]: in the creator when it made it and it is unchanged, else in the code editor. */
        @JvmStatic
        fun edit(context: Context, id: String) {
            if (WidgetCreator.isCreatorScript(LuaWidgetManager.readScript(id).orEmpty(), id)) open(context, id)
            else WidgetEditorActivity.openWidget(context, id)
        }

        /** Opens the creator: on the widget called [name] when there is one, else on a new widget (named [name]). */
        @JvmStatic
        fun open(context: Context, name: String?) {
            context.startActivity(Intent(context, WidgetCreatorActivity::class.java).apply {
                if (!name.isNullOrBlank()) putExtra(EXTRA_NAME, name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}
