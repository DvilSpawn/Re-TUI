package ohi.andre.consolelauncher.commands.tuixt

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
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
    private lateinit var nameField: EditText
    private lateinit var previewHost: FrameLayout
    private lateinit var chips: LinearLayout
    private lateinit var layerTitle: TextView
    private lateinit var layerList: LinearLayout
    private lateinit var props: LinearLayout
    private var tile: TerminalLuaTile? = null
    private val rebuild = Runnable { showPreview() }
    private val ticker = object : Runnable {
        override fun run() { tile?.tick(); handler.postDelayed(this, 1000L) }
    }

    private val layers: JSONArray get() = design.optJSONArray("layers") ?: JSONArray().also { design.put("layers", it) }
    private val layer: JSONObject? get() = layers.optJSONObject(selected)

    override fun onCreate(savedInstanceState: Bundle?) {
        requestNoTitleIfFullscreen(this)
        super.onCreate(savedInstanceState)
        applyFullscreen(this)

        val screen = FrameLayout(this)
        screen.setBackgroundColor(TuixtTheme.overlayColor())
        screen.fitsSystemWindows = true
        val host = addFoldAwareHost(this, screen, ViewGroup.LayoutParams.MATCH_PARENT)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.setPadding(dp(this, 12f), dp(this, 26f), dp(this, 12f), dp(this, 12f))
        TuixtTheme.stylePanel(this, root)
        val left = dp(this, 8f); val top = dp(this, 18f)
        host.addView(root, FrameLayout.LayoutParams(-1, -1).apply { setMargins(left, top, left, dp(this@WidgetCreatorActivity, 6f)) })
        host.addView(TextView(this).apply { text = getString(R.string.widget_creator_title); TuixtTheme.styleHeader(this@WidgetCreatorActivity, this) },
            FrameLayout.LayoutParams(-2, -2).apply { gravity = Gravity.TOP or Gravity.START; leftMargin = left + dp(this@WidgetCreatorActivity, 38f); topMargin = top - dp(this@WidgetCreatorActivity, 11f) })

        nameField = EditText(this).apply {
            hint = getString(R.string.widget_creator_name_hint); TuixtTheme.styleInput(this@WidgetCreatorActivity, this); setSingleLine(true)
        }
        root.addView(nameField, LinearLayout.LayoutParams(-1, -2))

        previewHost = FrameLayout(this).apply { background = TuixtTheme.rect(this@WidgetCreatorActivity, TuixtTheme.surfaceColor(), TuixtTheme.borderColor(), 1f) }
        root.addView(previewHost, LinearLayout.LayoutParams(-1, dp(this, 170f)).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        chips = slots()
        root.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 6f) })

        val scroll = ScrollView(this)
        val below = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layerTitle = label("")
        below.addView(layerTitle)
        layerList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        below.addView(layerList)
        props = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        below.addView(props, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        scroll.addView(below)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(this@WidgetCreatorActivity, 4f) })

        val bar = slots()
        bar.addView(slot(getString(R.string.widget_creator_add), false) { addLayer() })
        bar.addView(slot(getString(R.string.widget_creator_delete), false) { deleteLayer() })
        bar.addView(slot(getString(R.string.widget_creator_code), false) { openCode() })
        bar.addView(slot(getString(R.string.widget_creator_undo), false) { undoLast() })
        bar.addView(slot(getString(R.string.widget_creator_save), true) { save() })
        root.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@WidgetCreatorActivity, 8f) })
        setContentView(screen)

        open()
        nameField.addTextChangedListener(watcher { design.put("name", it.trim()) })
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
        nameField.setText(design.optString("name"))
        savedDesign = if (widgetId != null) design.toString() else ""
        selected = if (layers.length() > 0) layers.length() - 1 else -1
        refresh()
    }

    override fun onResume() { super.onResume(); handler.post(ticker) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(ticker) }
    override fun onDestroy() { tile?.release(); handler.removeCallbacksAndMessages(null); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (design.toString() == savedDesign) { finish(); return }
        TuixtDialog.showConfirm(this, getString(R.string.widget_creator_discard_title), getString(R.string.widget_creator_discard),
            getString(R.string.widget_creator_leave), getString(R.string.widget_creator_stay)) { finish() }
    }

    // ---- everything shown ----

    private fun refresh() {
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
    }

    private fun undoLast() {
        val last = undo.removeLastOrNull() ?: return
        design = JSONObject(last)
        selected = selected.coerceAtMost(layers.length() - 1)
        nameField.setText(design.optString("name"))
        refresh()
    }

    private fun drawChips() {
        chips.removeAllViews()
        WidgetCreator.SIZES.forEach { (c, r) ->
            val on = design.optInt("cols") == c && design.optInt("rows") == r
            chips.addView(slot("$c×$r", on) { remember(); design.put("cols", c).put("rows", r); refresh() }.also { TuixtTheme.styleChoice(this, it, on); tighten(it) })
        }
        chips.addView(slot(getString(R.string.widget_creator_term), !mono) { mono = false; refresh() }.also { TuixtTheme.styleChoice(this, it, !mono); tighten(it) })
        chips.addView(slot(getString(R.string.widget_creator_mono), mono) { mono = true; refresh() }.also { TuixtTheme.styleChoice(this, it, mono); tighten(it) })
    }

    private fun drawLayers() {
        layerList.removeAllViews()
        layerTitle.text = getString(R.string.widget_creator_layers, layers.length())
        if (layers.length() == 0) { layerList.addView(label(getString(R.string.widget_creator_no_layers))); return }
        for (i in 0 until layers.length()) {
            val l = layers.getJSONObject(i)
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val what = when (l.optString("type")) { "text" -> if (l.optString("value") == "text") "\"${l.optString("text")}\"" else "· ${valueName(l)}"
                "bar", "ring" -> "· ${valueName(l)}"; else -> "" }
            row.addView(TextView(this).apply {
                text = "${glyph(l.optString("type"))}  ${l.optString("name")}  $what"
                TuixtTheme.styleListItem(this@WidgetCreatorActivity, this, i == selected)
                minHeight = dp(this@WidgetCreatorActivity, 40f)
                setPadding(dp(this@WidgetCreatorActivity, 10f), dp(this@WidgetCreatorActivity, 6f), dp(this@WidgetCreatorActivity, 10f), dp(this@WidgetCreatorActivity, 6f))
                setSingleLine(true)
                setOnClickListener { selected = i; refresh() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(small("▲") { move(i, -1) })
            row.addView(small("▼") { move(i, 1) })
            layerList.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(this@WidgetCreatorActivity, 4f) })
        }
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
        val l = layer ?: return
        val type = l.optString("type")
        props.addView(label(typeLabel(type)))
        val keys = when (type) {
            "text" -> listOf("size")
            "rect" -> listOf("w", "h", "r")
            "circle" -> listOf("w")
            "ring" -> listOf("w", "thick")
            else -> listOf("w", "h")
        }
        props.addView(positionPad(l))
        val fields = LinearLayout(this)
        keys.forEach { key -> fields.addView(stepper(l, key), LinearLayout.LayoutParams(0, -2, 1f).apply { val g = dp(this@WidgetCreatorActivity, 2f); setMargins(g, 0, g, 0) }) }
        (keys.size until 4).forEach { _ -> fields.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
        props.addView(fields)
        val buttons = ArrayList<TextView>()
        if (type != "picture") buttons += button(getString(R.string.widget_creator_ink, inkName(l.optString("ink", "fg")))) { pickInk("ink") }
        if (type == "text" || type == "bar" || type == "ring") buttons += button(getString(R.string.widget_creator_value, valueName(l))) { pickValue() }
        if (type == "bar" || type == "ring") buttons += button(getString(R.string.widget_creator_back, inkName(l.optString("back", "dim")))) { pickInk("back") }
        if (type == "rect" || type == "circle") buttons += button(getString(if (l.optBoolean("fill")) R.string.widget_creator_fill_on else R.string.widget_creator_fill_off)) {
            remember(); l.put("fill", !l.optBoolean("fill")); refresh()
        }
        if (type == "text") buttons += button(getString(R.string.widget_creator_align, alignName(l.optString("align", "left")))) {
            remember(); l.put("align", when (l.optString("align")) { "left" -> "center"; "center" -> "right"; else -> "left" }); refresh()
        }
        if (type == "picture") buttons += button(getString(R.string.widget_creator_picture)) { pickPicture() }
        buttons.chunked(2).forEach { pair ->
            val row = LinearLayout(this)
            pair.forEach { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(this@WidgetCreatorActivity, 4f); topMargin = dp(this@WidgetCreatorActivity, 6f) }) }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            props.addView(row)
        }
    }

    // ---- the preview ----

    private fun theme(): LuaCanvasView.Theme =
        if (mono) LuaCanvasView.Theme(TuixtTheme.textColor(), TuixtTheme.surfaceColor(), TuixtTheme.textColor(), mono = true)
        else LuaCanvasView.Theme(TuixtTheme.textColor(), TuixtTheme.surfaceColor(), TuixtTheme.accentColor())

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
        val edge = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = dp(this@WidgetCreatorActivity, 1f).toFloat()
            color = TuixtTheme.color(ohi.andre.consolelauncher.managers.xml.options.Theme.muted_text_color)
        }
        /** Editor only: a thin line where the widget ends. */
        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = WidgetCreator.width(design); val h = WidgetCreator.height(design)
            val m = dp(this@WidgetCreatorActivity, 6f)
            val cell = max(1, min((width - 2 * m) / w, (height - 2 * m) / h)).toFloat()
            val left = m + ((width - 2 * m) / cell.toInt() - w) / 2 * cell; val top = m + ((height - 2 * m) / cell.toInt() - h) / 2 * cell
            val half = edge.strokeWidth / 2
            canvas.drawRect(left - half, top - half, left + w * cell + half, top + h * cell + half, edge)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val w = WidgetCreator.width(design); val h = WidgetCreator.height(design)
            val m = dp(this@WidgetCreatorActivity, 6f)
            val cell = max(1, min((width - 2 * m) / w, (height - 2 * m) / h)).toFloat()
            val left = m + ((width - 2 * m) / cell.toInt() - w) / 2 * cell; val top = m + ((height - 2 * m) / cell.toInt() - h) / 2 * cell
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val cx = ((e.x - left) / cell).toInt(); val cy = ((e.y - top) / cell).toInt()
                    hit(cx, cy).takeIf { it >= 0 }?.let { if (it != selected) { selected = it; drawLayers(); drawProps() } }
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
            val l = layers.getJSONObject(i)
            val lx = l.optInt("x"); val ly = l.optInt("y")
            val (w, h) = when (l.optString("type")) {
                "text" -> l.optInt("size", 1).let { s -> 4 * s * 6 to 5 * s }
                "circle", "ring" -> l.optInt("w") to l.optInt("w")
                else -> l.optInt("w") to max(2, l.optInt("h"))
            }
            val x0 = when (l.optString("align")) { "center" -> lx - w / 2; "right" -> lx - w; else -> lx }
            if (x in x0 until x0 + max(w, 3) && y in ly - 1 until ly + h + 1) return i
        }
        return -1
    }

    // ---- actions ----

    private fun addLayer() {
        val types = WidgetCreator.TYPES
        TuixtDialog.showOptions(this, getString(R.string.widget_creator_add_title), types.map { typeLabel(it) }) { index ->
            remember()
            val count = (0 until layers.length()).count { layers.getJSONObject(it).optString("type") == types[index] } + 1
            layers.put(WidgetCreator.newLayer(design, types[index], count))
            selected = layers.length() - 1
            refresh()
            if (types[index] == "picture") pickPicture()
        }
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

    private fun pickValue() {
        val l = layer ?: return
        val text = l.optString("type") == "text"
        val values = WidgetCreator.VALUES.filter { if (text) it.text != null else it.share != null }
        val names = (if (text) listOf(getString(R.string.widget_creator_value_text)) else emptyList()) + values.map { valueLabel(it.key, !text) }
        TuixtDialog.showSearchableOptions(this, getString(R.string.widget_creator_value_title), names, getString(R.string.widget_creator_value_search)) { index ->
            if (text && index == 0) {
                TuixtDialog.showInput(this, getString(R.string.widget_creator_text_title), l.optString("text"),
                    getString(R.string.widget_creator_save), getString(R.string.widget_creator_stay)) { words ->
                    remember(); l.put("value", "text"); if (!words.isNullOrBlank()) l.put("text", words.trim()); refresh()
                }
                return@showSearchableOptions
            }
            remember(); l.put("value", values[index - if (text) 1 else 0].key); refresh()
        }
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
        val name = nameField.text.toString().trim()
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

    // ---- small views ----

    /** A row of equal slots that never move. */
    private fun slots() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun slot(text: String, primary: Boolean, action: () -> Unit) = button(text, primary, action).apply {
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { val g = dp(this@WidgetCreatorActivity, 2f); setMargins(g, 0, g, 0) }
        gravity = Gravity.CENTER
        setSingleLine(true)
        tighten(this)
    }

    /** Five to a row: tight, as the media player's buttons are. */
    private fun tighten(view: TextView) {
        view.textSize = 12f
        val pad = dp(this, 3f)
        view.setPadding(pad, view.paddingTop, pad, view.paddingBottom)
    }

    private fun button(text: String, primary: Boolean = false, action: () -> Unit) = TextView(this).apply {
        this.text = text
        TuixtTheme.styleButton(this@WidgetCreatorActivity, this, primary)
        gravity = Gravity.CENTER
        setSingleLine(true)
        setOnClickListener { action() }
    }

    private fun small(text: String, action: () -> Unit) = button(text) { action() }.apply {
        layoutParams = LinearLayout.LayoutParams(dp(this@WidgetCreatorActivity, 40f), -2).apply { marginStart = dp(this@WidgetCreatorActivity, 4f) }
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(TuixtTheme.color(ohi.andre.consolelauncher.managers.xml.options.Theme.muted_text_color))
        typeface = Tuils.getTypeface(this@WidgetCreatorActivity)
        textSize = 12f
        setPadding(0, dp(this@WidgetCreatorActivity, 6f), 0, dp(this@WidgetCreatorActivity, 4f))
    }

    /** Four arrows that move the layer a cell per tap, and keep moving while held; where it is, small, after them. */
    private fun positionPad(l: JSONObject): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val at = label("").apply { gravity = Gravity.CENTER; setSingleLine(true) }
        fun show() { at.text = "${l.optInt("x")},${l.optInt("y")}" }
        show()
        listOf("←" to (-1 to 0), "↑" to (0 to -1), "↓" to (0 to 1), "→" to (1 to 0)).forEach { (arrow, d) ->
            row.addView(slot(arrow, false) {}.also { view ->
                view.textSize = 16f
                held(view) {
                    l.put("x", (l.optInt("x") + d.first).coerceIn(0, WidgetCreator.width(design) - 1))
                    l.put("y", (l.optInt("y") + d.second).coerceIn(0, WidgetCreator.height(design) - 1))
                    show()
                }
            })
        }
        row.addView(at, LinearLayout.LayoutParams(dp(this, 64f), -2))
        return row
    }

    /** One of the layer's sizes: its name, + above the number, − below it. */
    private fun stepper(l: JSONObject, key: String): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        box.addView(label(getString(when (key) {
            "w" -> R.string.widget_creator_w; "h" -> R.string.widget_creator_h
            "size" -> R.string.widget_creator_size; "r" -> R.string.widget_creator_radius; else -> R.string.widget_creator_thick
        })).apply { gravity = Gravity.CENTER })
        val value = label(l.optInt(key).toString()).apply {
            gravity = Gravity.CENTER; textSize = 14f; setTextColor(TuixtTheme.textColor())
            setPadding(0, dp(this@WidgetCreatorActivity, 2f), 0, dp(this@WidgetCreatorActivity, 2f))
        }
        val range = when (key) {
            "size" -> 1..8; "w" -> 1..WidgetCreator.width(design); "h" -> 1..WidgetCreator.height(design); "r" -> 0..16; else -> 1..16
        }
        fun step(by: Int) = { l.put(key, (l.optInt(key) + by).coerceIn(range)); value.text = l.optInt(key).toString() }
        box.addView(button("+") {}.also { tighten(it); it.textSize = 16f; held(it, step(1)) }, LinearLayout.LayoutParams(-1, -2))
        box.addView(value, LinearLayout.LayoutParams(-1, -2))
        box.addView(button("−") {}.also { tighten(it); it.textSize = 16f; held(it, step(-1)) }, LinearLayout.LayoutParams(-1, -2))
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

    companion object {
        private const val REQUEST_PICTURE = 7301
        private const val EXTRA_NAME = "name"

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
