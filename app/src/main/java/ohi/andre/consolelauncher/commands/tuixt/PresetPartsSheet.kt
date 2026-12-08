package ohi.andre.consolelauncher.commands.tuixt

import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.preset.PresetManager
import ohi.andre.consolelauncher.managers.preset.PresetManager.Part
import ohi.andre.consolelauncher.managers.preset.PresetWallpaper
import ohi.andre.consolelauncher.tuils.Tuils
import java.util.Locale

/**
 * The one checklist of preset parts, used wherever a preset is saved, shared, exported, applied or reset, so every
 * place names the same six parts the same way. Rows look like the original `preset -save` checklist; each carries a
 * second line saying what ticking it does there.
 */
object PresetPartsSheet {
    enum class Use { SAVE, SHARE, APPLY, RESET }

    class Sheet(val view: LinearLayout, val chosen: MutableSet<Part>)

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
        for (part in rows) {
            val offered = part in available || part in locked
            list.addView(CheckBox(context).apply {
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
        return Sheet(list, chosen)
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
        return hinted(context, context.getString(label(part)), hint)
    }

    /** A checklist label with a dimmer second line. */
    private fun hinted(context: Context, label: String, hint: String): CharSequence {
        val out = SpannableStringBuilder(label)
        val start = out.length
        out.append('\n').append(hint.lowercase(Locale.getDefault()))
        out.setSpan(RelativeSizeSpan(0.85f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(ForegroundColorSpan(ColorStateList.valueOf(TuixtTheme.textColor()).withAlpha(150).defaultColor),
            start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }

    /** Over the settings page, the sheet takes the pane's half and leaves the preview above it in view. */
    private const val PAGE_SHEET = 0.5f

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
        if (!extras) return Share(sheet, { picked })
        val hasArt = runCatching { PresetManager.shareableAscii(presetName) }.getOrDefault(false)
        val artRow = CheckBox(context).apply {
            isChecked = false
            isEnabled = hasArt
            typeface = Tuils.getTypeface(context); textSize = 13f
            setTextColor(TuixtTheme.textColor())
            buttonTintList = ColorStateList.valueOf(TuixtTheme.accentColor())
            minHeight = Tuils.dpToPx(context, 44)
            alpha = if (hasArt) 1f else 0.45f
            fun label(on: Boolean) = hinted(context, context.getString(R.string.preset_part_ascii), context.getString(when {
                !hasArt -> R.string.preset_part_not_available
                on -> R.string.preset_part_included
                else -> R.string.preset_part_left_out
            }))
            text = label(false)
            setOnCheckedChangeListener { _, on -> text = label(on) }
        }
        // Under the look, which it belongs to.
        sheet.view.addView(artRow, rows.indexOf(Part.LOOK) + (if (note != null) 1 else 0) + 1)
        return Share(sheet, { picked }) { artRow.isChecked }
    }

    /** The one-by-one behaviour picker; settings that can hold personal text start unticked. */
    fun pickBehaviour(context: Context, presetName: String?, onDone: (Set<String>) -> Unit) {
        val values = runCatching { PresetManager.shareableBehaviorValues(presetName) }.getOrElse {
            android.widget.Toast.makeText(context, it.message ?: context.getString(R.string.themer_unable_to_read_preset_behavior_e8a41),
                android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val defaults = PresetManager.defaultShareableBehaviorLabels()
        val selected = LinkedHashSet<String>()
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
                })
            }
        }
        TuixtDialog.showContent(context, context.getString(R.string.themer_behavior_sharing_441b1), content,
            context.getString(R.string.themer_continue_2e026), context.getString(R.string.themer_cancel_77dfd),
            TuixtDialog.ConfirmAction { onDone(selected.toSet()) }, fillHeight = true, heightFraction = 0.88f)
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
