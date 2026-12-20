package ohi.andre.consolelauncher.commands.tuixt

import android.graphics.Rect
import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.preset.PresetManager
import ohi.andre.consolelauncher.managers.preset.PresetManager.Part
import ohi.andre.consolelauncher.managers.preset.PresetWallpaper
import ohi.andre.consolelauncher.managers.settings.FormatTokens
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.tuils.Tuils
import java.util.Locale

/**
 * The one checklist of preset parts, used wherever a preset is saved, shared, exported, applied or reset, so every
 * place names the same six parts the same way. Rows look like the original `preset -save` checklist; each carries a
 * second line saying what ticking it does there.
 */
object PresetPartsSheet {
    enum class Use { SAVE, SHARE, APPLY, RESET }

    class Sheet(val view: LinearLayout, val chosen: MutableSet<Part>, internal val boxes: Map<Part, CheckBox>)

    fun label(part: Part): Int = when (part) {
        Part.COLOURS -> R.string.command_preset_part_colours
        Part.LOOK -> R.string.command_preset_part_look
        Part.MODE -> R.string.command_preset_part_mode
        Part.MONO -> R.string.command_preset_part_mono
        Part.BEHAVIOUR -> R.string.command_preset_part_behaviour
        Part.WALLPAPER -> R.string.command_preset_part_wallpaper
    }

    /**
     * [available]: parts this preset or setup can offer; others are greyed out. [checked]: ticked to start with.
     * [locked]: shown ticked and fixed (a shared preset always carries its colours). [onToggle] lets the caller ask
     * for more (the behaviour picker) and may veto a tick by returning false.
     */
    fun build(
        context: Context,
        use: Use,
        note: String?,
        available: Set<Part> = Part.entries.toSet(),
        checked: Set<Part> = available,
        locked: Set<Part> = emptySet(),
        warnings: List<String> = emptyList(),
        rows: List<Part> = Part.entries,
        artBox: Boolean = false,
        onToggle: (Part, Boolean, CheckBox) -> Boolean = { _, _, _ -> true }
    ): Sheet {
        val chosen = LinkedHashSet(checked.filter { it in available } + locked)
        val text = TuixtTheme.textColor()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (note != null) list.addView(TextView(context).apply {
            this.text = note
            typeface = Tuils.getTypeface(context); textSize = 12f
            setTextColor(text)
            setPadding(0, 0, 0, Tuils.dpToPx(context, 8))
        })
        val boxes = LinkedHashMap<Part, CheckBox>()
        for (part in rows) {
            val offered = part in available || part in locked
            list.addView(CheckBox(context).apply {
                boxes[part] = this
                isChecked = part in chosen
                isEnabled = offered && part !in locked
                typeface = Tuils.getTypeface(context); textSize = 13f
                setTextColor(text)
                buttonTintList = ColorStateList.valueOf(TuixtTheme.accentColor())
                minHeight = Tuils.dpToPx(context, 44)
                alpha = if (offered) 1f else 0.45f
                this.text = row(context, part, use, isChecked, offered, artBox)
                setOnCheckedChangeListener { box, on ->
                    if (!onToggle(part, on, this)) { box.isChecked = !on; return@setOnCheckedChangeListener }
                    if (on) chosen.add(part) else chosen.remove(part)
                    this.text = row(context, part, use, on, offered, artBox)
                }
            })
        }
        for (warning in warnings) list.addView(TextView(context).apply {
            this.text = warning
            typeface = Tuils.getTypeface(context); textSize = 12f
            setTextColor(TuixtTheme.dialogErrorColor())
            setPadding(0, Tuils.dpToPx(context, 6), 0, 0)
        })
        return Sheet(list, chosen, boxes)
    }

    /** The part's name, then a dimmer line saying what the tick does in this place. */
    private fun row(context: Context, part: Part, use: Use, on: Boolean, offered: Boolean, artBox: Boolean = false): CharSequence {
        val hint = context.getString(when {
            !offered && use == Use.APPLY -> R.string.preset_part_not_in_preset
            !offered -> R.string.preset_part_not_available
            !on && (use == Use.APPLY || use == Use.RESET) -> R.string.preset_part_kept
            !on -> R.string.preset_part_left_out
            use == Use.APPLY && part == Part.BEHAVIOUR -> R.string.preset_part_adds
            use == Use.APPLY && part == Part.WALLPAPER -> R.string.preset_part_sets_wallpaper
            use == Use.APPLY -> R.string.preset_part_replaces
            use == Use.RESET -> R.string.preset_part_to_default
            // Shared presets carry ASCII art only when its own box is ticked: the art can hold private text.
            use == Use.SHARE && part == Part.LOOK && artBox -> R.string.preset_part_included_no_art
            else -> R.string.preset_part_included
        })
        return hinted(context.getString(label(part)), hint.lowercase(Locale.getDefault()))
    }

    /** A checklist label with a dimmer second line. */
    private fun hinted(label: String, hint: String): CharSequence {
        val out = SpannableStringBuilder(label)
        val start = out.length
        out.append('\n').append(hint)
        out.setSpan(RelativeSizeSpan(0.85f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(ForegroundColorSpan(ColorStateList.valueOf(TuixtTheme.textColor()).withAlpha(150).defaultColor),
            start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }

    /** Over the settings page, the sheet takes the pane's half and leaves the preview above it in view. */
    private const val PAGE_SHEET = 0.5f

    /**
     * A download or import matches saved preset [existing]: [install] with it to replace it, or with null to keep
     * both and save a copy beside it.
     */
    fun askReplace(context: Context, existing: String, install: (String?) -> Unit) {
        TuixtDialog.showChoice(context, existing, context.getString(R.string.preset_exists_message, existing),
            context.getString(R.string.preset_exists_replace), context.getString(R.string.preset_exists_keep_both),
            TuixtDialog.ConfirmAction { install(existing) }, TuixtDialog.ConfirmAction { install(null) })
    }

    /**
     * After a preset that set colours only, over a layout that is not the default one: offer the default layout too.
     * It keeps the apply's undo copy, so preset -undo takes back both. [done] gets the result line.
     */
    fun offerDefaultLook(context: Context, name: String, result: PresetManager.ApplyResult, done: (String) -> Unit) {
        if (result.parts - Part.WALLPAPER != setOf(Part.COLOURS) || !runCatching { PresetManager.lookDiffersFromDefaults(PresetManager.LAYOUT_KEPT) }.getOrDefault(false)) return
        TuixtDialog.showChoice(context, context.getString(R.string.preset_default_look_title),
            context.getString(R.string.preset_default_look_message), context.getString(R.string.preset_default_look_use),
            context.getString(R.string.preset_default_look_keep), TuixtDialog.ConfirmAction {
                done(try {
                    PresetManager.reset(setOf(Part.LOOK), keepUndo = true, keep = PresetManager.LAYOUT_KEPT)
                    context.getString(R.string.preset_default_look_done, name.trim())
                } catch (e: Exception) { e.message ?: context.getString(R.string.output_error) })
            }, TuixtDialog.ConfirmAction { })
    }

    /** Asks which parts of preset [name] to apply, then [onApply] with them. */
    fun askApply(context: Context, name: String, overPage: Boolean = false, onApply: (Set<Part>) -> Unit) {
        val available = runCatching { PresetManager.partsFor(name) }.getOrElse { onApply(Part.entries.toSet()); return }
        val sheet = build(context, Use.APPLY, context.getString(R.string.preset_apply_note), available,
            warnings = PresetManager.warningsFor(context, name))
        TuixtDialog.showContent(context, context.getString(R.string.preset_apply_title, name.trim()), sheet.view,
            context.getString(R.string.preset_apply_button), context.getString(R.string.command_preset_cancel_77dfd),
            TuixtDialog.ConfirmAction { onApply(sheet.chosen.toSet()) }, overPage, if (overPage) PAGE_SHEET else null, overPage)
    }

    /** Asks which parts to set back to defaults; colours, look and Mono start ticked, never the wallpaper. */
    fun askReset(context: Context, overPage: Boolean = false, onReset: (Set<Part>) -> Unit) {
        val sheet = build(context, Use.RESET, context.getString(R.string.preset_reset_note),
            available = Part.entries.toSet() - Part.WALLPAPER, checked = setOf(Part.COLOURS, Part.LOOK, Part.MONO))
        TuixtDialog.showContent(context, context.getString(R.string.preset_reset_title), sheet.view,
            context.getString(R.string.preset_reset_button), context.getString(R.string.command_preset_cancel_77dfd),
            TuixtDialog.ConfirmAction { if (sheet.chosen.isNotEmpty()) onReset(sheet.chosen.toSet()) }, overPage, if (overPage) PAGE_SHEET else null, overPage)
    }

    /** Asks which parts preset [name] keeps, then [onSave] with them. */
    fun askSave(context: Context, name: String, onSave: (Set<Part>) -> Unit) {
        val sheet = build(context, Use.SAVE, context.getString(R.string.command_preset_parts_note))
        TuixtDialog.showContent(context, context.getString(R.string.command_preset_parts_title, name.trim()), sheet.view,
            context.getString(R.string.command_preset_save), context.getString(R.string.command_preset_cancel_77dfd),
            TuixtDialog.ConfirmAction { onSave(sheet.chosen.toSet()) })
    }

    /** A shared preset's parts: what it carries, and the behaviour settings picked one by one for it. */
    class Share(val sheet: Sheet, private val picked: () -> Set<String>?, private val art: () -> Boolean = { false }) {
        val layout: Boolean get() = Part.LOOK in sheet.chosen
        /** The ASCII art goes along: only with the look, and only when its own box is ticked. */
        val ascii: Boolean get() = layout && art()
        val wallpaper: Boolean get() = Part.WALLPAPER in sheet.chosen
        val labels: Set<String>? get() = PresetManager.shareLabels(sheet.chosen, picked())
    }

    /**
     * The checklist for sharing (marketplace) and exporting (Themer): colours always go, look starts ticked, and
     * ticking behaviour opens the one-by-one picker for the setup or saved preset [presetName].
     */
    fun share(context: Context, presetName: String?, note: String?, extras: Boolean = false): Share {
        var picked: Set<String>? = null
        var confirmed = false
        // A file export can also carry the ASCII art and an image wallpaper; both start unticked.
        val image = extras && runCatching { PresetWallpaper.shareableImage(context, presetName) != null }.getOrDefault(false)
        val rows = listOf(Part.COLOURS, Part.LOOK, Part.MODE, Part.MONO, Part.BEHAVIOUR) + if (extras) listOf(Part.WALLPAPER) else emptyList()
        val available = Part.entries.toSet() - if (image) emptySet() else setOf(Part.WALLPAPER)
        val sheet = build(context, Use.SHARE, note, available = available, checked = setOf(Part.COLOURS, Part.LOOK),
            locked = setOf(Part.COLOURS), rows = rows, artBox = extras) { part, on, box ->
            if (part != Part.BEHAVIOUR) return@build true
            if (!on) { picked = null; return@build true }
            if (confirmed) { confirmed = false; return@build true }
            pickBehaviour(context, presetName) { labels ->
                if (labels.isEmpty()) return@pickBehaviour
                picked = labels; confirmed = true; box.isChecked = true
            }
            false
        }
        fun pick(label: String, on: Boolean) {
            val next = if (on) picked.orEmpty() + label else picked.orEmpty() - label
            picked = next.takeIf { it.isNotEmpty() }
            val box = sheet.boxes.getValue(Part.BEHAVIOUR)
            if (box.isChecked != next.isNotEmpty()) { confirmed = next.isNotEmpty(); box.isChecked = next.isNotEmpty() }
        }
        if (!extras) return Share(sheet, { picked }).also { addSearch(context, presetName, sheet, { picked.orEmpty() }, ::pick) }
        val hasArt = runCatching { PresetManager.shareableAscii(presetName) }.getOrDefault(false)
        val artRow = CheckBox(context).apply {
            isChecked = false
            isEnabled = hasArt
            typeface = Tuils.getTypeface(context); textSize = 13f
            setTextColor(TuixtTheme.textColor())
            buttonTintList = ColorStateList.valueOf(TuixtTheme.accentColor())
            minHeight = Tuils.dpToPx(context, 44)
            alpha = if (hasArt) 1f else 0.45f
            fun label(on: Boolean) = hinted(context.getString(R.string.preset_part_ascii), context.getString(when {
                !hasArt -> R.string.preset_part_not_available
                on -> R.string.preset_part_included
                else -> R.string.preset_part_left_out
            }).lowercase(Locale.getDefault()))
            text = label(false)
            setOnCheckedChangeListener { _, on -> text = label(on) }
        }
        // Under the look, which it belongs to.
        sheet.view.addView(artRow, rows.indexOf(Part.LOOK) + (if (note != null) 1 else 0) + 1)
        return Share(sheet, { picked }) { artRow.isChecked }.also { addSearch(context, presetName, sheet, { picked.orEmpty() }, ::pick) }
    }

    /**
     * A search over every setting the parts of [sheet] can carry. A behaviour setting is ticked on its own; any other
     * travels with its whole part, so ticking it ticks that part.
     */
    private fun addSearch(context: Context, presetName: String?, sheet: Sheet, picked: () -> Set<String>, pick: (String, Boolean) -> Unit) {
        val all by lazy { runCatching { PresetManager.shareableSettings(presetName) }.getOrDefault(emptyList()).map { it to searchText(context, it.setting, it.value) } }
        val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        fun small(words: String) = TextView(context).apply {
            text = words; typeface = Tuils.getTypeface(context); textSize = 12f; setTextColor(TuixtTheme.textColor())
        }
        fun render(query: String) {
            results.removeAllViews()
            val hits = all.filter { (_, text) -> matches(text, query) }.map { it.first }
                .sortedBy { if (matches(it.setting.label().orEmpty().replace('_', ' '), query)) 0 else 1 }
            results.addView(small(context.resources.getQuantityString(R.plurals.settings_page_found, hits.size, hits.size)))
            val rows = ArrayList<Pair<PresetManager.Shareable, CheckBox>>()
            fun ticked(hit: PresetManager.Shareable) =
                if (hit.part == Part.BEHAVIOUR) hit.setting.label() in picked() else hit.part in sheet.chosen
            var syncing = false
            for (hit in hits.take(MAX_RESULTS)) {
                val name = context.getString(label(hit.part)).substringBefore(':')
                results.addView(CheckBox(context).apply {
                    text = hinted(hit.setting.label().orEmpty().replace('_', ' ').uppercase(Locale.getDefault()), "$name · ${hit.value}")
                    isChecked = ticked(hit)
                    isEnabled = hit.part == Part.BEHAVIOUR || sheet.boxes[hit.part]?.isEnabled == true
                    typeface = Tuils.getTypeface(context); textSize = 12f
                    setTextColor(TuixtTheme.textColor())
                    buttonTintList = ColorStateList.valueOf(TuixtTheme.accentColor())
                    minHeight = Tuils.dpToPx(context, 44)
                    rows += hit to this
                    setOnCheckedChangeListener { _, on ->
                        if (syncing) return@setOnCheckedChangeListener
                        if (hit.part == Part.BEHAVIOUR) pick(hit.setting.label().orEmpty(), on) else sheet.boxes[hit.part]?.isChecked = on
                        // The rest of a whole part is ticked or left out with it.
                        syncing = true; rows.forEach { (other, box) -> box.isChecked = ticked(other) }; syncing = false
                    }
                })
            }
        }
        val parts = (0 until sheet.view.childCount).map(sheet.view::getChildAt).associateWith { it.visibility }
        val field = TuixtDialog.searchField(context, context.getString(R.string.settings_page_search)) { query ->
            val searching = query.isNotBlank()
            if (searching) render(query)
            parts.forEach { (view, shown) -> view.visibility = if (searching) View.GONE else shown }
            results.visibility = if (searching) View.VISIBLE else View.GONE
            // Asking for more than fits puts the field at the top, so the results are not behind the keyboard.
            if (searching) sheet.view.post { sheet.view.requestRectangleOnScreen(Rect(0, 0, sheet.view.width, sheet.view.rootView.height)) }
        }
        sheet.view.addView(field, 0)
        sheet.view.addView(results, 1)
    }

    /** More than this is not a search yet. */
    private const val MAX_RESULTS = 40

    /** The words the settings page searches too, so "wifi" finds the network format. */
    private fun searchText(context: Context, setting: XMLPrefsSave, value: String): String =
        setting.label().orEmpty().replace('_', ' ') + " " + value + " " + runCatching { setting.info(context) }.getOrDefault("") + " " +
            FormatTokens.of(setting).joinToString(" ") { it.meaning }

    private fun matches(text: String, query: String): Boolean =
        query.split(' ').filter { it.isNotBlank() }.all { text.contains(it, ignoreCase = true) }

    /** The one-by-one behaviour picker; settings that can hold personal text start unticked. */
    fun pickBehaviour(context: Context, presetName: String?, onDone: (Set<String>) -> Unit) {
        val values = runCatching { PresetManager.shareableBehaviorValues(presetName) }.getOrElse {
            android.widget.Toast.makeText(context, it.message ?: context.getString(R.string.themer_unable_to_read_preset_behavior_e8a41),
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val defaults = PresetManager.defaultShareableBehaviorLabels()
        val selected = LinkedHashSet<String>()
        val rows = LinkedHashMap<CheckBox, String>()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = context.getString(R.string.themer_choose_which_behavior_values_to_include_the_existing_safe_56372)
                typeface = Tuils.getTypeface(context); textSize = 12f; setTextColor(TuixtTheme.textColor())
                setPadding(0, 0, 0, Tuils.dpToPx(context, 8))
            })
            values.forEach { (setting, value) ->
                val label = setting.label().orEmpty()
                if (label in defaults) selected.add(label)
                addView(CheckBox(context).apply {
                    text = label.replace('_', ' ').uppercase(Locale.getDefault()) + "\n" + context.getString(R.string.themer_value_a89f9) + value
                    isChecked = label in defaults
                    setTextColor(TuixtTheme.textColor()); typeface = Tuils.getTypeface(context); textSize = 12f
                    buttonTintList = ColorStateList.valueOf(TuixtTheme.accentColor())
                    minHeight = Tuils.dpToPx(context, 44)
                    setOnCheckedChangeListener { _, on -> if (on) selected.add(label) else selected.remove(label) }
                    rows[this] = searchText(context, setting, value)
                })
            }
        }
        TuixtDialog.showContent(context, context.getString(R.string.themer_behavior_sharing_441b1), content,
            context.getString(R.string.themer_continue_2e026), context.getString(R.string.themer_cancel_77dfd),
            TuixtDialog.ConfirmAction { onDone(selected.toSet()) }, fillHeight = true, heightFraction = 0.88f,
            // Rows are hidden, not removed: what is ticked stays ticked.
            onSearch = { query -> rows.forEach { (box, text) -> box.visibility = if (matches(text, query)) View.VISIBLE else View.GONE } })
    }

    /** What a finished apply or reset says: what changed, what was kept, what was left out, and how to undo. */
    fun summary(context: Context, result: PresetManager.ApplyResult): String {
        fun names(parts: Collection<Part>) = parts.joinToString(", ") {
            context.getString(label(it)).substringBefore(':').lowercase(Locale.getDefault())
        }
        return listOfNotNull(
            result.parts.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.preset_summary_changed, names(it)) },
            (Part.entries - result.parts - Part.WALLPAPER).takeIf { it.isNotEmpty() }?.let { context.getString(R.string.preset_summary_kept, names(it)) },
            result.skipped.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.command_preset_skipped, it.size, it.joinToString(", ")) },
            context.getString(R.string.command_preset_undo_hint)
        ).joinToString("\n")
    }
}
