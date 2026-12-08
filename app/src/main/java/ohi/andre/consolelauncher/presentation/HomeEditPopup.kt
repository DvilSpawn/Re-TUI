package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.UIManager
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.settings.StatusRowResolver
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.frame.FrameTarget
import ohi.andre.consolelauncher.tuils.frame.TerminalBorderRuntime
import kotlin.math.max
import kotlin.math.min

/**
 * Long-press a status line on the home screen and edit it where it is. Every change is saved through
 * LauncherSettings, so the home screen itself is the preview. The popup lives outside UIManager because
 * some changes (order, alignment, hiding) rebuild the home screen; it finds its line again afterwards.
 */
internal object HomeEditPopup {
    private var window: PopupWindow? = null
    private var label: UIManager.Label? = null
    /** True while the popup edits the status pane as a whole rather than one line. */
    private var pane = false
    /** Any other part of the home screen (output, input, chips…), built from its rows. */
    private var part: HomeEditMode.Part? = null
    private var activity: Activity? = null
    private val undo = ArrayList<Map<XMLPrefsSave, String?>>()
    /** The clock format the user had when the popup opened, kept in the list so cycling never loses it. */
    private var original: String? = null

    private val names = mapOf(
        UIManager.Label.ram to R.string.home_edit_line_ram, UIManager.Label.device to R.string.home_edit_line_device,
        UIManager.Label.time to R.string.home_edit_line_time, UIManager.Label.battery to R.string.home_edit_line_battery,
        UIManager.Label.storage to R.string.home_edit_line_storage, UIManager.Label.network to R.string.home_edit_line_network,
        UIManager.Label.notes to R.string.home_edit_line_notes, UIManager.Label.weather to R.string.home_edit_line_weather,
        UIManager.Label.unlock to R.string.home_edit_line_unlock, UIManager.Label.ascii to R.string.home_edit_line_ascii)

    /** Clock formats to step through (SimpleDateFormat, as status_time_format uses). */
    private val timeFormats = listOf("HH:mm", "h:mm a", "HH:mm:ss", "EEE d MMM  HH:mm", "d MMM yyyy HH:mm:ss")

    fun isShowing() = window?.isShowing == true

    fun show(activity: Activity, anchor: View, label: UIManager.Label) = open(activity, anchor, label, false)

    fun showPane(activity: Activity, anchor: View) = open(activity, anchor, null, true)

    fun showPart(activity: Activity, anchor: View, part: HomeEditMode.Part) = open(activity, anchor, null, false, part)

    private fun open(activity: Activity, anchor: View, label: UIManager.Label?, pane: Boolean, part: HomeEditMode.Part? = null) {
        dismiss()
        this.activity = activity
        this.label = label
        this.pane = pane
        this.part = part
        undo.clear()
        original = null
        val holder = android.widget.FrameLayout(activity).apply { addView(content(activity)) }
        val popup = PopupWindow(holder, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.elevation = Tuils.dpToPx(activity, 12).toFloat()
        popup.setOnDismissListener { if (window === popup) { window = null; this.label = null; this.pane = false; this.part = null } }
        window = popup
        place(anchor, popup, first = true)
    }

    fun dismiss() {
        val popup = window ?: return
        window = null
        popup.dismiss()
    }

    /** After the home screen rebuilt itself: rebuild the popup's content and put it back next to its line. */
    fun reattach() {
        val popup = window ?: return
        val act = activity ?: return
        val ui = LauncherActivity.instance?.uiManager
        val anchor = part?.let { HomeEditMode.view(it) ?: act.findViewById(R.id.input_group) }
            ?: if (pane) ui?.statusPaneView() else label?.let { ui?.statusLineView(it) }
        if (anchor == null || !anchor.isAttachedToWindow) { dismiss(); return }
        (popup.contentView as? ViewGroup)?.let { holder -> holder.removeAllViews(); holder.addView(content(act)) }
        anchor.post { if (window === popup) place(anchor, popup, first = false) }
    }

    private fun place(anchor: View, popup: PopupWindow, first: Boolean) {
        val root = anchor.rootView
        val content = popup.contentView
        val margin = Tuils.dpToPx(anchor.context, 8)
        val width = min(root.width - margin * 2 - Tuils.dpToPx(anchor.context, 28), Tuils.dpToPx(anchor.context, 360))
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val frame = Rect().also { anchor.getGlobalVisibleRect(it) }
        val h = content.measuredHeight
        val below = frame.bottom + margin
        val y = if (below + h < root.height - margin) below else max(margin, frame.top - margin - h)
        // In edit mode the banner runs down the left edge; start the popup just past it.
        val x = margin + if (HomeEditMode.isOn()) Tuils.dpToPx(anchor.context, 28) else 0
        if (first) popup.showAtLocation(root, Gravity.TOP or Gravity.START, x, y)
        else popup.update(x, y, -1, -1)
    }

    // ── content ───────────────────────────────────────────────────────────

    private fun content(context: Context): View = part?.let { buildPart(context, it) } ?: if (pane) buildPane(context) else build(context, label!!)

    /** Output, input, chips, toolbar, dock, wallpaper: one row per control the part lists. */
    private fun buildPart(context: Context, part: HomeEditMode.Part): View {
        val k = Kit(context)
        val panel = k.panel()
        panel.addView(k.title(context.getString(part.nameRes), context.getString(R.string.home_edit_part_subtitle)))
        for (row in part.rows) {
            val name = k.text(context.getString(row.nameRes).padEnd(9, ' ') + " ")
            when (row) {
                is HomeEditMode.Row.Colour -> {
                    val current = LauncherSettings.getColor(row.key) or (0xFF shl 24)
                    val swatches = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    palette(k.appearance).forEach { c ->
                        val size = Tuils.dpToPx(context, 30)
                        swatches.addView(View(context).apply {
                            background = GradientDrawable().apply { setColor(c); setStroke(Tuils.dpToPx(context, if (c == current) 3 else 1), if (c == current) k.ink else k.dim) }
                            contentDescription = String.format("#%06X", c and 0xFFFFFF)
                            setOnClickListener { change(mapOf(row.key to String.format("#%08X", c))) }
                        }, LinearLayout.LayoutParams(size, size).apply { marginEnd = Tuils.dpToPx(context, 6) })
                    }
                    panel.addView(k.line(k.text("■ ", k.accent), name, swatches))
                }
                is HomeEditMode.Row.Number -> {
                    val value = LauncherSettings.getInt(row.key)
                    panel.addView(k.line(k.text("⤢ ", k.accent), name,
                        k.button("−", context.getString(R.string.home_edit_smaller)) { change(mapOf(row.key to max(row.min, value - 1).toString())) },
                        k.text(value.toString()),
                        k.button("+", context.getString(R.string.home_edit_bigger)) { change(mapOf(row.key to min(row.max, value + 1).toString())) }))
                }
                is HomeEditMode.Row.Cycle -> {
                    val value = LauncherSettings.get(row.key).orEmpty()
                    val buttons = row.options.map { (v, label) ->
                        k.button(context.getString(label)) { change(mapOf(row.key to v)) }.apply { if (v.equals(value, true)) setTextColor(k.ink) else setTextColor(k.dim) }
                    }
                    panel.addView(k.line(k.text("≡ ", k.accent), name))
                    panel.addView(k.line(*buttons.toTypedArray()))
                }
                is HomeEditMode.Row.Toggle -> {
                    val on = LauncherSettings.getBoolean(row.key)
                    panel.addView(k.line(k.text("◌ ", k.accent), name,
                        k.button(context.getString(if (on) R.string.home_edit_on else R.string.home_edit_off)) { change(mapOf(row.key to (!on).toString())) }))
                }
                is HomeEditMode.Row.Action -> panel.addView(k.line(k.button(row.glyph + " " + context.getString(row.nameRes)) {
                    activity?.let { act -> dismiss(); row.run(act) }
                }))
            }
        }
        panel.addView(k.line(k.button("✎ " + context.getString(R.string.home_edit_all_settings)) { openSettings(context, part.query) }))
        panel.addView(k.line(
            k.button("↶ " + context.getString(R.string.home_edit_undo) + if (undo.isEmpty()) "" else " (${undo.size})") { undoLast() }.apply { isEnabled = undo.isNotEmpty(); alpha = if (undo.isEmpty()) .5f else 1f },
            k.button(context.getString(R.string.home_edit_close)) { dismiss() }))
        return panel
    }

    /** Shared look: a RETUI panel with a title in the accent colour, rows of glyph + name + controls. */
    internal class Kit(val context: Context) {
        val appearance = HomeAppearance.saved()
        val ink = appearance.color(Theme.output_text_color)
        val dim = (ink and 0x00FFFFFF) or (0x99 shl 24)
        /** The page's own background: the output background, made opaque. */
        val page = appearance.color(Theme.output_background_color) or (0xFF shl 24)
        // The look's accent, unless it would not show on the page (a borderless look makes it clear): then the text
        // colour, then black or white.
        val accent = readable(appearance.color(Theme.accent_color), page) ?: readable(ink, page)
            ?: if (androidx.core.graphics.ColorUtils.calculateContrast(0xFFFFFFFF.toInt(), page) >= 3.0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()

        private fun readable(colour: Int, page: Int): Int? =
            (colour or (0xFF shl 24)).takeIf { colour ushr 24 >= 0x80 && androidx.core.graphics.ColorUtils.calculateContrast(it, page) >= 3.0 }
        val font = appearance.font(context)
        fun panel() = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Tuils.dpToPx(context, 10)
            setPadding(pad, pad / 2, pad, pad / 2)
            background = TerminalBorderRuntime.panelDrawablePx(context, appearance.color(Theme.output_background_color) or (0xFF shl 24), accent, 1.25f,
                Tuils.dpToPx(context, appearance.radius(Ui.module_corner_radius)).toFloat(), appearance.bool(Ui.enable_dashed_border),
                false, true, true, FrameTarget.CONTROLS, appearance.borderStyle())
            minimumWidth = Tuils.dpToPx(context, 260)
        }
        fun text(s: CharSequence, color: Int = ink, bold: Boolean = false) = TextView(context).apply {
            this.text = s; setTextColor(color); typeface = font; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            if (bold) paint.isFakeBoldText = true
        }
        fun button(s: CharSequence, description: CharSequence? = null, onTap: () -> Unit) = text(s, accent).apply {
            val h = Tuils.dpToPx(context, 6)
            setPadding(h * 2, h, h * 2, h)
            minHeight = Tuils.dpToPx(context, 40); minWidth = Tuils.dpToPx(context, 40)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setStroke(Tuils.dpToPx(context, 1), dim); setColor(Color.TRANSPARENT) }
            contentDescription = description ?: s
            setOnClickListener { onTap() }
        }
        /** A section's action: as wide as the page with its label on the left, so a section's actions line up and match. */
        fun action(s: CharSequence, description: CharSequence? = null, onTap: () -> Unit) = button(s, description, onTap).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Tuils.dpToPx(context, 6) }
        }
        fun line(vararg items: View) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Tuils.dpToPx(context, 6), 0, 0)
            items.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Tuils.dpToPx(context, 6) }) }
        }
        fun title(name: String, subtitle: String) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(text("✎ $name", accent, bold = true))
            addView(text("  ─ $subtitle", dim))
            setPadding(0, 0, 0, Tuils.dpToPx(context, 4))
        }
    }

    /** The status pane as a whole: which lines show, and the pane's style. */
    private fun buildPane(context: Context): View {
        val k = Kit(context)
        val panel = k.panel()
        panel.addView(k.title(context.getString(R.string.home_edit_part_status), context.getString(R.string.home_edit_pane_subtitle)))
        panel.addView(k.text(context.getString(R.string.home_edit_lines), k.dim))
        // Every line as a chip: ✓ shows it, · hides it. A wrapping grid of two columns keeps it narrow.
        val grid = android.widget.GridLayout(context).apply { columnCount = 2 }
        HomeEditMode.parts().filter { it.label != null }.forEach { part ->
            val on = HomeEditMode.isVisible(part)
            val d = StatusPresentation.descriptors[part.label!!.ordinal]
            grid.addView(k.button((if (on) "✓ " else "· ") + context.getString(part.nameRes)) {
                change(mapOf(d.visible to (!on).toString()))
            }.apply { setTextColor(if (on) k.accent else k.dim); gravity = Gravity.START or Gravity.CENTER_VERTICAL },
                android.widget.GridLayout.LayoutParams().apply { setMargins(0, Tuils.dpToPx(context, 3), Tuils.dpToPx(context, 6), Tuils.dpToPx(context, 3)) })
        }
        panel.addView(grid)
        val unified = LauncherSettings.getBoolean(ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption.unified_status_border)
        panel.addView(k.line(k.text("▣ " + context.getString(R.string.home_edit_unified) + "  "),
            k.button(context.getString(if (unified) R.string.home_edit_on else R.string.home_edit_off)) {
                change(mapOf(ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption.unified_status_border to (!unified).toString()))
            }))
        panel.addView(k.line(k.button("✎ " + context.getString(R.string.home_edit_all_settings)) { openSettings(context, "status") }))
        panel.addView(k.line(
            k.button("↶ " + context.getString(R.string.home_edit_undo) + if (undo.isEmpty()) "" else " (${undo.size})") { undoLast() }.apply { isEnabled = undo.isNotEmpty(); alpha = if (undo.isEmpty()) .5f else 1f },
            k.button(context.getString(R.string.home_edit_close)) { dismiss() }))
        return panel
    }

    private fun build(context: Context, label: UIManager.Label): View {
        val appearance = HomeAppearance.saved()
        val d = StatusPresentation.descriptors[label.ordinal]
        val ink = appearance.color(Theme.output_text_color)
        val dim = (ink and 0x00FFFFFF) or (0x99 shl 24)
        val accent = appearance.color(Theme.accent_color)
        val font = appearance.font(context)
        val pad = Tuils.dpToPx(context, 10)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
            background = TerminalBorderRuntime.panelDrawablePx(context, appearance.color(Theme.output_background_color) or (0xFF shl 24), accent, 1.25f,
                Tuils.dpToPx(context, appearance.radius(Ui.module_corner_radius)).toFloat(), appearance.bool(Ui.enable_dashed_border),
                false, true, true, FrameTarget.CONTROLS, appearance.borderStyle())
            minimumWidth = Tuils.dpToPx(context, 260)
        }
        fun text(s: CharSequence, color: Int = ink, bold: Boolean = false) = TextView(context).apply {
            this.text = s; setTextColor(color); typeface = font; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            if (bold) paint.isFakeBoldText = true
        }
        fun button(s: CharSequence, description: CharSequence? = null, onTap: () -> Unit) = text(s, accent).apply {
            val h = Tuils.dpToPx(context, 6)
            setPadding(h * 2, h, h * 2, h)
            minHeight = Tuils.dpToPx(context, 40); minWidth = Tuils.dpToPx(context, 40)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setStroke(Tuils.dpToPx(context, 1), dim); setColor(Color.TRANSPARENT) }
            contentDescription = description ?: s
            setOnClickListener { onTap() }
        }
        fun row(glyph: String, name: Int, vararg items: View) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Tuils.dpToPx(context, 3), 0, Tuils.dpToPx(context, 3))
            addView(text("$glyph ", accent))
            addView(text(context.getString(name).padEnd(8, ' '), ink))
            items.forEach { item ->
                addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Tuils.dpToPx(context, 6) })
            }
        }

        val name = context.getString(names.getValue(label))
        panel.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(text("✎ $name", accent, bold = true))
            addView(text("  ─ " + context.getString(R.string.home_edit_subtitle), dim))
            setPadding(0, 0, 0, Tuils.dpToPx(context, 4))
        })

        // Colour: the preset's own colours, so a choice always fits the look.
        val current = appearance.color(d.color)
        val swatches = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        palette(appearance).forEach { c ->
            val size = Tuils.dpToPx(context, 30)
            swatches.addView(View(context).apply {
                background = GradientDrawable().apply {
                    setColor(c); setStroke(Tuils.dpToPx(context, if (c == current) 3 else 1), if (c == current) ink else dim)
                }
                contentDescription = String.format("#%06X", c and 0xFFFFFF)
                setOnClickListener { change(mapOf(d.color to String.format("#%08X", c))) }
            }, LinearLayout.LayoutParams(size, size).apply { marginEnd = Tuils.dpToPx(context, 6) })
        }
        panel.addView(row("■", R.string.home_edit_colour, swatches))

        if (label != UIManager.Label.ascii) {
            val size = LauncherSettings.getInt(d.size)
            panel.addView(row("⤢", R.string.home_edit_size,
                button("−", context.getString(R.string.home_edit_smaller)) { change(mapOf(d.size to max(6, size - 1).toString())) },
                text(size.toString()),
                button("+", context.getString(R.string.home_edit_bigger)) { change(mapOf(d.size to min(60, size + 1).toString())) }))
        }

        val align = appearance.number(d.alignment).let { if (it > 0) 1 else if (it < 0) -1 else 0 }
        panel.addView(row("≡", R.string.home_edit_align, *listOf(-1 to R.string.home_edit_align_left, 0 to R.string.home_edit_align_centre, 1 to R.string.home_edit_align_right).map { (v, s) ->
            button(context.getString(s)) { change(mapOf(d.alignment to v.toString())) }.apply { if (v == align) setTextColor(ink) }
        }.toTypedArray()))

        panel.addView(row("⇅", R.string.home_edit_move,
            button("↑", context.getString(R.string.home_edit_move_up)) { move(label, -1) },
            button("↓", context.getString(R.string.home_edit_move_down)) { move(label, 1) }))

        if (label == UIManager.Label.time) {
            val format = LauncherSettings.get(Behavior.status_time_format).orEmpty()
            if (original == null) original = format
            val sample = runCatching { java.text.SimpleDateFormat(format, java.util.Locale.getDefault()).format(java.util.Date()) }.getOrDefault(format)
            panel.addView(row("◷", R.string.home_edit_format, button(sample) {
                val formats = (listOf(original ?: format) + timeFormats).distinct()
                val next = formats[(formats.indexOf(format) + 1).mod(formats.size)]
                change(mapOf(Behavior.status_time_format to next))
            }))
        }

        panel.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Tuils.dpToPx(context, 6), 0, 0)
            fun add(v: View) = addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Tuils.dpToPx(context, 6) })
            add(button("◌ " + context.getString(R.string.home_edit_hide)) { hide(context, label, name) })
            add(button("✎ " + context.getString(R.string.home_edit_all_settings)) { openSettings(context, name) })
        })
        panel.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Tuils.dpToPx(context, 6), 0, 0)
            fun add(v: View) = addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Tuils.dpToPx(context, 6) })
            add(button("↶ " + context.getString(R.string.home_edit_undo) + if (undo.isEmpty()) "" else " (${undo.size})") { undoLast() }.apply { isEnabled = undo.isNotEmpty(); alpha = if (undo.isEmpty()) .5f else 1f })
            add(button(context.getString(R.string.home_edit_close)) { dismiss() })
        })
        return panel
    }

    /** The distinct colours of the current look, the line's own colour first. */
    private fun palette(appearance: HomeAppearance): List<Int> {
        val roles = listOf(Theme.time_text_color, Theme.output_text_color, Theme.accent_color, Theme.link_text_color,
            Theme.battery_text_high, Theme.battery_text_medium, Theme.battery_text_low, Theme.notes_text_color,
            Theme.network_info_text_color, Theme.terminal_border_color, Theme.input_text_color, Theme.weather_text_color)
        return roles.map { appearance.color(it) or (0xFF shl 24) }.distinct().take(8)
    }

    // ── changes ───────────────────────────────────────────────────────────

    private fun change(values: Map<XMLPrefsSave, String?>) {
        val context = activity ?: return
        undo.add(values.keys.associateWith { LauncherSettings.raw(it) })
        apply(context, values)
    }

    /** Status sizes and the clock format are baked into the line text when the home screen is built, so those rebuild it. */
    private fun apply(context: Context, values: Map<XMLPrefsSave, String?>) {
        LauncherSettings.applyChanges(context, values)
        if (values.keys.any { key -> key == Behavior.status_time_format || key == Ui.input_output_size || key == Behavior.output_tray_mode ||
                StatusPresentation.descriptors.any { it.size == key } })
            LauncherActivity.instance?.refreshUiInPlace()
        refreshSoon()
    }

    private fun move(label: UIManager.Label, direction: Int) {
        val context = activity ?: return
        val rows = StatusPresentation.rows(HomeAppearance.saved())
        val at = rows.indexOfFirst { label.ordinal in it }
        val target = at + direction
        if (at < 0 || target !in rows.indices) return
        val indexOf = { ordinal: Int -> LauncherSettings.get(StatusRowResolver.settings[ordinal])?.toBigDecimalOrNull()?.toInt() ?: 1 }
        val neighbour = indexOf(rows[target].first())
        // reorder() inserts at the requested row and shifts the rest down, so going down lands one past the neighbour.
        val wanted = if (direction < 0) neighbour else neighbour + 1
        undo.add(StatusRowResolver.settings.associateWith { LauncherSettings.raw(it) })
        LauncherSettings.setStatusIndex(context, StatusRowResolver.settings[label.ordinal], wanted.toString())
        refreshSoon()
    }

    private fun hide(context: Context, label: UIManager.Label, name: String) {
        val d = StatusPresentation.descriptors[label.ordinal]
        LauncherSettings.applyChanges(context, mapOf(d.visible to "false"))
        dismiss()
        Toast.makeText(context, context.getString(R.string.home_edit_hidden, name), Toast.LENGTH_LONG).show()
        HomeEditMode.reattach()
    }

    private fun undoLast() {
        val context = activity ?: return
        val previous = undo.removeLastOrNull() ?: return
        apply(context, previous)
    }

    private fun openSettings(context: Context, name: String) {
        dismiss()
        HomeEditMode.openSettingsFrom(context, name)
    }

    /** Colours and sizes restyle in place; order, alignment and visibility rebuild the home screen first. */
    private fun refreshSoon() {
        val popup = window ?: return
        popup.contentView.postDelayed({ reattach() }, 350)
    }
}
