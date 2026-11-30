package ohi.andre.consolelauncher.commands.tuixt

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Process
import android.os.UserManager
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.dp
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.rect
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleButton
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleChoice
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleColorPreview
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleInput
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleToggle
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.rowTextColor
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.rowAccentColor
import ohi.andre.consolelauncher.managers.settings.LauncherSettings.get
import ohi.andre.consolelauncher.managers.settings.LauncherSettings.set
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.apps.AppsManager
import ohi.andre.consolelauncher.managers.xml.options.Apps
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Cmd
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.tuils.Tuils
import java.io.File
import androidx.annotation.NonNull
import java.util.ArrayList
import java.util.HashMap
import java.util.Map
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.ToolbarShortcutManager
import ohi.andre.consolelauncher.managers.xml.options.Toolbar
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.managers.settings.AppearanceSettings
import ohi.andre.consolelauncher.managers.settings.ThemeColorResolver
import ohi.andre.consolelauncher.managers.settings.StatusRowResolver

internal class SectionAccordionState(initial: String? = null) {
    var active: String? = initial
        private set
    var searching = false
        private set

    fun toggle(section: String) { active = if (active == section) null else section }
    fun search(enabled: Boolean) { searching = enabled }
    fun collapsed(section: String): Boolean = !searching && active != section
}

class TuixtAdapter(
    rows: MutableList<SettingsRow>,
    private val file: File?,
    private val onOpenSearchProviders: () -> Unit = {},
    private val accordionSections: Boolean = false,
    initialSection: String? = null,
    private val onDraftChanged: () -> Unit = {}
) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var rows: MutableList<SettingsRow>
    private val visibleRows: MutableList<SettingsRow> = ArrayList<SettingsRow>()
    private val collapsedSections: MutableSet<String> = HashSet<String>()
    private val accordionState = SectionAccordionState(initialSection)
    private val pendingChanges: MutableMap<XMLPrefsSave?, String?> =
        LinkedHashMap<XMLPrefsSave?, String?>()
    private var expandedColorItem: XMLPrefsSave? = null

    private fun rowColor(): Int = SettingsColorSafety.color(Theme.settings_row_background_color, ThemeColorResolver::color)
    private fun rowBorderColor(): Int = SettingsColorSafety.color(Theme.settings_row_border_color, ThemeColorResolver::color)

    init {
        this.rows = ArrayList<SettingsRow>(rows)
        rebuildVisibleRows()
    }

    fun updateRows(newRows: MutableList<SettingsRow>, revealAll: Boolean = false) {
        this.rows = ArrayList<SettingsRow>(newRows)
        accordionState.search(revealAll)
        rebuildVisibleRows()
        notifyDataSetChanged()
    }

    @JvmOverloads
    fun saveAll(context: Context? = null, recyclerView: RecyclerView? = null) {
        recyclerView?.let { captureVisibleInputs(it) }
        val invalid = pendingChanges.entries.firstOrNull { (item, value) ->
            item != null && SettingsInputValidation.error(item, value) != null
        }
        if (invalid != null) {
            val item = invalid.key!!
            val error = SettingsInputValidation.error(item, invalid.value)!!
            notifyDataSetChanged()
            throw IllegalArgumentException(context?.getString(R.string.settings_editor_fix_field,
                displayLabel(context, item), context.getString(error)) ?: item.label())
        }
        if (pendingChanges.keys.any { StatusRowResolver.isStatusIndex(it) }) {
            val rawRows = StatusRowResolver.settings.associateWith { get(it) }
            val edits = pendingChanges.entries.filter { StatusRowResolver.isStatusIndex(it.key) }
                .associate { (item, value) -> (item as Ui) to value }
            for ((item, value) in StatusRowResolver.reorder(rawRows, edits).values) {
                pendingChanges[item] = value
            }
        }
        ohi.andre.consolelauncher.managers.settings.LauncherSettings.applyChanges(context,
            pendingChanges.entries.filter { it.key != null }.associate { it.key!! to it.value })
        pendingChanges.clear()
        onDraftChanged()
    }

    private fun captureVisibleInputs(recyclerView: RecyclerView) {
        for (index in 0 until recyclerView.childCount) {
            val holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(index))
            if (holder !is ViewHolder || holder.input.visibility != View.VISIBLE) continue

            val position = holder.bindingAdapterPosition
            if (position == RecyclerView.NO_POSITION) continue
            val item = visibleRows[position].item ?: continue
            val value = holder.input.text.toString()
            // Only text changed since the row was filled: a field left open across another edit (the home writing
            // mono_layout, say) still shows the old value, and saving that back would undo the other edit.
            if (item in pendingChanges || value == holder.boundValue) continue
            pendingChanges[item] = value
        }
    }

    /** Fills the rows again from the saved settings, which may have changed while this screen was away. */
    fun reloadSaved() {
        if (pendingChanges.isEmpty()) notifyDataSetChanged()
    }

    fun hasPendingChanges(): Boolean {
        return !pendingChanges.isEmpty()
    }

    fun resetAdvancedThemeColors() {
        Theme.entries.filter { it.advanced }.forEach { role ->
            pendingChanges[role] = "auto"
        }
        expandedColorItem = null
        notifyDataSetChanged()
        onDraftChanged()
    }

    fun draftValue(item: XMLPrefsSave): String? = getCurrentValue(item)

    fun hasDraft(item: XMLPrefsSave): Boolean = pendingChanges.containsKey(item)

    private fun changeDraft(item: XMLPrefsSave, value: String) {
        pendingChanges[item] = value
        onDraftChanged()
    }

    fun saveDraftState(): android.os.Bundle = android.os.Bundle().apply {
        pendingChanges.forEach { (item, value) -> if (item != null) putString("${item.parent()?.path()}:${item.label()}", value) }
    }

    fun restoreDraftState(state: android.os.Bundle?) {
        if (state == null) return
        ohi.andre.consolelauncher.managers.xml.XMLPrefsManager.XMLPrefsRoot.entries.flatMap { it.enums.toList() }.forEach { item ->
            val key = "${item.parent()?.path()}:${item.label()}"
            if (state.containsKey(key)) pendingChanges[item] = state.getString(key)
        }
        notifyDataSetChanged()
        onDraftChanged()
    }

    override fun getItemViewType(position: Int): Int =
        if (visibleRows[position].sectionHeader) VIEW_TYPE_SECTION else VIEW_TYPE_SETTING

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == VIEW_TYPE_SECTION) {
            val title = TextView(parent.context)
            title.setGravity(Gravity.CENTER_VERTICAL)
            title.setPadding(dp(parent.context, 14f), dp(parent.context, 10f), dp(parent.context, 14f), dp(parent.context, 10f))
            title.setTypeface(Tuils.getTypeface(parent.context), Typeface.BOLD)
            title.setTextColor(rowAccentColor())
            title.setBackground(rect(parent.context, rowColor(), rowBorderColor(), 1.25f))
            return SectionHolder(title)
        }

        val view =
            LayoutInflater.from(parent.getContext()).inflate(R.layout.tuixt_row, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = visibleRows.get(position)
        if (holder is SectionHolder) {
            bindSection(holder, row)
            return
        }

        val settingHolder = holder as ViewHolder
        val item = row.item ?: return
        val title = displayLabel(settingHolder.itemView.context, item)
        settingHolder.title.text = if (!row.otherMode) title else android.text.SpannableString(
            title + "  " + settingHolder.itemView.context.getString(R.string.settings_other_mode)).apply {
            setSpan(android.text.style.RelativeSizeSpan(0.75f), title.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.ForegroundColorSpan(settingHolder.description.currentTextColor), title.length, length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        settingHolder.description.setText(item.info(settingHolder.itemView.context))

        val currentValue = getCurrentValue(item)
        settingHolder.boundValue = currentValue.orEmpty()

        settingHolder.input.removeTextChangedListener(settingHolder.textWatcher)
        settingHolder.input.inputType = when {
            StatusRowResolver.isStatusIndex(item) || item === Behavior.unlock_counter_cycle_start ->
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            item.type() == XMLPrefsSave.INTEGER -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            else -> InputType.TYPE_CLASS_TEXT
        }
        settingHolder.input.error = null
        settingHolder.title.labelFor = settingHolder.input.id
        settingHolder.toggle.setOnClickListener(null)
        settingHolder.action.setOnClickListener(null)
        settingHolder.action.visibility = View.GONE
        settingHolder.colorPreview.setOnClickListener(null)
        settingHolder.colorPicker.removeAllViews()
        settingHolder.colorPicker.visibility = View.GONE
        settingHolder.options.removeAllViews()
        settingHolder.options.orientation = LinearLayout.HORIZONTAL
        settingHolder.options.setVisibility(View.GONE)
        settingHolder.itemView.setBackground(
            rect(
                settingHolder.itemView.getContext(),
                rowColor(),
                rowBorderColor(),
                1.25f
            )
        )
        settingHolder.title.setTextColor(rowAccentColor())
        settingHolder.description.setTextColor(rowTextColor())
        styleInput(settingHolder.itemView.getContext(), settingHolder.input)

        val defaultApp = item is Apps && item.label()!!.startsWith("default_app_n")
        val quickApp = item === Behavior.edge_sidebar_quick_app
        if (item === Cmd.default_search || defaultApp || quickApp) {
            settingHolder.toggle.visibility = View.GONE
            settingHolder.colorPreview.visibility = View.GONE
            settingHolder.input.visibility = View.VISIBLE
            settingHolder.input.setText(currentValue)
            settingHolder.action.visibility = View.VISIBLE
            settingHolder.action.text = settingHolder.itemView.context.getString(
                if (defaultApp || quickApp) R.string.toolbar_icon_apps else R.string.editor_tuixtadapter_providers_1bec3)
            styleButton(settingHolder.itemView.context, settingHolder.action, false)
            settingHolder.action.setOnClickListener { if (quickApp) pickQuickApp(settingHolder, item) else if (defaultApp) pickDefaultApp(settingHolder, item) else onOpenSearchProviders() }
            settingHolder.textWatcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) { changeDraft(item, s.toString()) }
            }
            settingHolder.input.addTextChangedListener(settingHolder.textWatcher)
        } else if (item === Behavior.output_tray_mode) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, arrayOf<String>("native", "auto", "toggled"))
        } else if (item === Behavior.calculator_digit_grouping) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, ohi.andre.consolelauncher.calculator.CalculatorSession.GROUPINGS.toTypedArray())
        } else if (item === Behavior.ascii_effect_speed) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, ohi.andre.consolelauncher.tuils.asciifx.AsciiEffects.SPEEDS.toTypedArray())
        } else if (item === Behavior.ascii_effect) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, ohi.andre.consolelauncher.tuils.asciifx.AsciiEffects.NAMES.toTypedArray())
        } else if (item === Behavior.mono_preset) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, ohi.andre.consolelauncher.managers.settings.MonoMode.PRESETS)
        } else if (item === Behavior.dot_blink || item === Behavior.dot_hint) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, if (item === Behavior.dot_blink) arrayOf("blink", "steady", "breathe") else arrayOf("auto", "on", "off"))
        } else if (item === Behavior.launcher_mode) {
            // A choice, not a text box: nobody should have to know to type "mono".
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, ohi.andre.consolelauncher.managers.settings.LauncherMode.values.toList().toTypedArray())
        } else if (item === Behavior.mono_layout_style) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, arrayOf("pages", "scroll"))
        } else if (item === Behavior.output_header_mode) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindOptionSwitch(settingHolder, item, arrayOf<String>("normal", "arrows", "none"))
        } else if (item === Toolbar.shortcut_button_1_icon || item === Toolbar.shortcut_button_2_icon) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            settingHolder.options.setVisibility(View.VISIBLE)
            bindToolbarIconPicker(settingHolder, item, currentValue)
        } else if (XMLPrefsSave.BOOLEAN == item.type()) {
            settingHolder.toggle.setVisibility(View.VISIBLE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.GONE)
            val checked = currentValue.toBoolean()
            settingHolder.title.labelFor = settingHolder.toggle.id
            settingHolder.toggle.contentDescription = displayLabel(settingHolder.itemView.context, item)
            settingHolder.toggle.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.isChecked = getCurrentValue(item).toBoolean()
                }
            }
            styleToggle(settingHolder.itemView.getContext(), settingHolder.toggle, checked)
            settingHolder.toggle.setOnClickListener(View.OnClickListener { v: View? ->
                val next = !getCurrentValue(item).toBoolean()
                if (item === Behavior.enable_private_command && next) {
                    val context = settingHolder.itemView.context
                    TuixtDialog.showConfirm(context,
                        context.getString(R.string.private_space_compatibility_title),
                        context.getString(R.string.private_space_compatibility_notice),
                        context.getString(R.string.private_space_enable_command),
                        context.getString(android.R.string.cancel),
                        TuixtDialog.ConfirmAction {
                            changeDraft(item, "true")
                            notifyDataSetChanged()
                        })
                } else {
                    changeDraft(item, next.toString())
                    styleToggle(settingHolder.itemView.getContext(), settingHolder.toggle, next)
                    settingHolder.toggle.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
                }
            })
        } else if (XMLPrefsSave.COLOR == item.type() || XMLPrefsSave.AUTO_COLOR == item.type()) {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.VISIBLE)
            settingHolder.input.setVisibility(View.VISIBLE)
            settingHolder.input.setText(currentValue)
            showInputError(settingHolder, item, currentValue)
            updateColorPreview(settingHolder.colorPreview, item, currentValue)

            settingHolder.colorPreview.setOnClickListener(View.OnClickListener { v: View? ->
                expandedColorItem = if (expandedColorItem == item) null else item
                notifyDataSetChanged()
            })

            if (expandedColorItem == item) {
                showColorPicker(settingHolder, item, settingHolder.input.getText().toString())
            }

            settingHolder.textWatcher = object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                }

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    val `val` = s.toString()
                    if (SettingsInputValidation.error(item, `val`) == null) {
                        updateColorPreview(settingHolder.colorPreview, item, `val`)
                    }
                    showInputError(settingHolder, item, `val`)
                    changeDraft(item, `val`)
                }
            }
            settingHolder.input.addTextChangedListener(settingHolder.textWatcher)
        } else {
            settingHolder.toggle.setVisibility(View.GONE)
            settingHolder.colorPreview.setVisibility(View.GONE)
            settingHolder.input.setVisibility(View.VISIBLE)
            settingHolder.input.setText(currentValue)
            showInputError(settingHolder, item, currentValue)
            settingHolder.textWatcher = object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                }

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    showInputError(settingHolder, item, s.toString())
                    changeDraft(item, s.toString())
                }
            }
            settingHolder.input.addTextChangedListener(settingHolder.textWatcher)
        }
    }

    private fun pickDefaultApp(holder: ViewHolder, item: XMLPrefsSave) {
        val context = holder.itemView.context
        val pm = context.packageManager
        // shortcut: current profile only; work-profile apps can still be set with `apps -default_app`.
        val serial = (context.getSystemService(Context.USER_SERVICE) as UserManager).getSerialNumberForUser(Process.myUserHandle())
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { AppsManager.LaunchInfo(it.activityInfo.packageName, it.activityInfo.name, it.loadLabel(pm).toString(), profileSerial = serial) }
            .sortedBy { it.lowercaseLabel }
        val values = listOf(Apps.MOST_USED, Apps.NULL) + apps.map { it.write() }
        val labels = listOf(Apps.MOST_USED, Apps.NULL) + apps.map { it.publicLabel }
        TuixtDialog.showOptions(context, displayLabel(context, item), labels, values.indexOf(holder.input.text.toString())) {
            holder.input.setText(values[it])
        }
    }

    /** The sidebar's quick app is stored as a package name; the first choice clears it, which opens Notes. */
    private fun pickQuickApp(holder: ViewHolder, item: XMLPrefsSave) {
        val context = holder.itemView.context
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        val values = listOf("") + apps.map { it.first }
        val labels = listOf(context.getString(R.string.edge_sidebar_quick_app_notes)) + apps.map { it.second }
        TuixtDialog.showOptions(context, displayLabel(context, item), labels, values.indexOf(holder.input.text.toString().trim())) {
            holder.input.setText(values[it])
        }
    }

    private fun showInputError(holder: ViewHolder, item: XMLPrefsSave, value: String?) {
        holder.input.error = SettingsInputValidation.error(item, value)?.let { holder.itemView.context.getString(it) }
    }

    private fun bindSection(holder: SectionHolder, row: SettingsRow) {
        val title = row.section ?: holder.itemView.context.getString(R.string.editor_tuixtadapter_unsectioned_7d5f9)
        val collapsed = if (accordionSections) accordionState.collapsed(title) else collapsedSections.contains(title)
        holder.title.text = (if (collapsed) "[+] " else "[-] ") + title.uppercase()
        holder.title.setTextColor(rowAccentColor())
        holder.title.setOnClickListener {
            if (accordionSections) {
                accordionState.toggle(title)
            } else if (collapsed) {
                collapsedSections.remove(title)
            } else {
                collapsedSections.add(title)
            }
            rebuildVisibleRows()
            notifyDataSetChanged()
        }
    }

    fun restyleVisibleControls(recyclerView: RecyclerView?) {
        if (recyclerView == null) return
        for (index in 0 until recyclerView.childCount) {
            val holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(index))
            if (holder is SectionHolder) {
                holder.title.setTextColor(rowAccentColor())
                holder.title.background = rect(holder.itemView.context, rowColor(), rowBorderColor(), 1.25f)
                continue
            }
            if (holder !is ViewHolder) continue
            val position = holder.bindingAdapterPosition
            if (position == RecyclerView.NO_POSITION) continue
            val item = visibleRows[position].item ?: continue
            val context = holder.itemView.context
            holder.itemView.background = rect(context, rowColor(), rowBorderColor(), 1.25f)
            holder.title.setTextColor(rowAccentColor())
            holder.description.setTextColor(rowTextColor())
            if (holder.input.visibility == View.VISIBLE) styleInput(context, holder.input)
            if (holder.colorPreview.visibility == View.VISIBLE) {
                updateColorPreview(holder.colorPreview, item, getCurrentValue(item))
            }
            if (holder.colorPicker.childCount > 0) styleColorPicker(holder.colorPicker.getChildAt(0))
            if (holder.toggle.visibility == View.VISIBLE) {
                styleToggle(context, holder.toggle, getCurrentValue(item).toBoolean())
            }
            if (holder.action.visibility == View.VISIBLE) styleButton(context, holder.action, false)
            if (holder.options.visibility == View.VISIBLE) {
                val current = getCurrentValue(item)?.trim()?.lowercase().orEmpty()
                for (button in optionButtons(holder.options)) {
                    val iconPicker = item === Toolbar.shortcut_button_1_icon || item === Toolbar.shortcut_button_2_icon
                    if (iconPicker) styleButton(context, button, true)
                    else styleChoice(context, button, button.tag == current)
                }
            }
        }
    }

    private fun displayLabel(context: Context, item: XMLPrefsSave): String = settingDisplayLabel(context, item)

    private fun rebuildVisibleRows() {
        visibleRows.clear()
        var hidden = false
        for (row in rows) {
            if (row.sectionHeader) {
                hidden = if (accordionSections) accordionState.collapsed(row.section ?: "")
                else collapsedSections.contains(row.section)
                visibleRows.add(row)
            } else if (!hidden && !hiddenByDraft(row.item)) {
                visibleRows.add(row)
            }
        }
    }

    /** Rows that only matter for another setting's choice: Mono's own ink and paper, under the custom preset. */
    private fun hiddenByDraft(item: XMLPrefsSave?): Boolean =
        (item === Behavior.mono_ink_color || item === Behavior.mono_paper_color) &&
            getCurrentValue(Behavior.mono_preset)?.trim()?.lowercase() != ohi.andre.consolelauncher.managers.settings.MonoMode.CUSTOM

    private fun bindOptionSwitch(holder: ViewHolder, item: XMLPrefsSave, options: Array<String>) {
        var current = getCurrentValue(item)
        if (current == null) {
            current = item.defaultValue()
        }
        current = current!!.trim { it <= ' ' }.lowercase()
        // An empty launcher_mode means "whatever search_only_mode says": show the mode actually in use.
        if (item === Behavior.launcher_mode && current.isEmpty()) current = ohi.andre.consolelauncher.managers.settings.LauncherMode.current()

        // More than fit across one row (the ASCII effects, the launcher modes) wrap into rows, padded so every
        // button keeps the same width; long names like TERMINAL get three to a row so they are never cut.
        val context = holder.itemView.context
        val perRow = if (options.any { it.length > 6 }) OPTIONS_PER_ROW - 1 else OPTIONS_PER_ROW
        val wrap = options.size > perRow
        if (wrap) holder.options.orientation = LinearLayout.VERTICAL
        var row = holder.options
        for ((index, option) in options.withIndex()) {
            if (wrap && index % perRow == 0) {
                row = LinearLayout(context)
                row.orientation = LinearLayout.HORIZONTAL
                val rowParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                if (index > 0) rowParams.topMargin = dp(context, 6f)
                holder.options.addView(row, rowParams)
            }
            val button = TextView(holder.itemView.getContext())
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (row.getChildCount() > 0) {
                params.leftMargin = dp(holder.itemView.getContext(), 6f)
            }
            button.setLayoutParams(params)
            button.setText(option.uppercase())
            button.tag = option
            button.setGravity(Gravity.CENTER)
            button.setSingleLine(true)
            button.setPadding(
                dp(holder.itemView.getContext(), 6f),
                dp(holder.itemView.getContext(), 8f),
                dp(holder.itemView.getContext(), 6f),
                dp(holder.itemView.getContext(), 8f)
            )
            styleChoice(holder.itemView.getContext(), button, option == current)
            button.setOnClickListener(View.OnClickListener { v: View? ->
                changeDraft(item, option)
                if (item === Behavior.mono_preset) rebuildVisibleRows()
                notifyDataSetChanged()
            })
            row.addView(button)
        }
        while (wrap && row.childCount < perRow) {
            val spacer = View(context)
            val params = LinearLayout.LayoutParams(0, 0, 1f)
            params.leftMargin = dp(context, 6f)
            row.addView(spacer, params)
        }
    }

    /** The choice buttons in an options container, whether laid out in one row or wrapped into several. */
    private fun optionButtons(options: LinearLayout): List<TextView> = (0 until options.childCount).flatMap { index ->
        when (val child = options.getChildAt(index)) {
            is TextView -> listOf(child)
            is LinearLayout -> optionButtons(child)
            else -> emptyList()
        }
    }

    private fun bindToolbarIconPicker(holder: ViewHolder, item: XMLPrefsSave, currentValue: String?) {
        val context = holder.itemView.context
        val selected = ToolbarShortcutManager.normalizeIcon(currentValue)
        val choice = ToolbarShortcutManager.icons().first { it.key == selected }
        val button = TextView(context)
        button.text = context.getString(choice.labelRes).uppercase()
        button.gravity = Gravity.CENTER_VERTICAL
        button.setCompoundDrawablesWithIntrinsicBounds(choice.drawableRes, 0, 0, 0)
        button.compoundDrawablePadding = dp(context, 10f)
        styleButton(context, button, true)
        button.setOnClickListener {
            TuixtDialog.showCustom(context, context.getString(R.string.editor_tuixtadapter_toolbar_icon_b7566), TuixtDialog.ContentFactory { dialog ->
                val content = LinearLayout(context)
                content.orientation = LinearLayout.VERTICAL
                for (icon in ToolbarShortcutManager.icons()) {
                    val row = TextView(context)
                    row.text = context.getString(icon.labelRes).uppercase()
                    row.gravity = Gravity.CENTER_VERTICAL
                    row.setCompoundDrawablesWithIntrinsicBounds(icon.drawableRes, 0, 0, 0)
                    row.compoundDrawablePadding = dp(context, 12f)
                    TuixtTheme.styleListItem(context, row, icon.key == selected)
                    val params = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    params.bottomMargin = dp(context, 8f)
                    content.addView(row, params)
                    row.setOnClickListener {
                        changeDraft(item, icon.key)
                        dialog?.dismiss()
                        notifyDataSetChanged()
                    }
                }
                content
            })
        }
        holder.options.addView(
            button,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun updateColorPreview(view: View, item: XMLPrefsSave, hex: String?) {
        try {
            val color = if (hex.equals("auto", true)) inheritedColor(item) else Color.parseColor(hex)
            styleColorPreview(view.getContext(), view, color)
        } catch (e: Exception) {
            styleColorPreview(view.getContext(), view, inheritedColor(item))
        }
    }

    private fun inheritedColor(item: XMLPrefsSave): Int =
        if (item is Theme) ThemeColorResolver.inheritedColor(item)
        else AppearanceSettings.terminalBorderColor()

    private fun getCurrentValue(item: XMLPrefsSave?): String? {
        return if (pendingChanges.containsKey(item)) pendingChanges.get(item) else get(item)
    }

    private fun showColorPicker(holder: ViewHolder, item: XMLPrefsSave, currentHex: String?) {
        val dialogView = LayoutInflater.from(holder.itemView.getContext())
            .inflate(R.layout.color_picker_dialog, holder.colorPicker, false)
        styleColorPicker(dialogView)
        val preview = dialogView.findViewById<View>(R.id.color_preview)
        val seekAlpha = dialogView.findViewById<SeekBar>(R.id.seek_alpha)
        val seekHue = dialogView.findViewById<SeekBar>(R.id.seek_hue)
        val seekSat = dialogView.findViewById<SeekBar>(R.id.seek_sat)
        val seekVal = dialogView.findViewById<SeekBar>(R.id.seek_val)
        val hexText = dialogView.findViewById<TextView>(R.id.hex_preview)
        val autoButton = dialogView.findViewById<TextView>(R.id.auto_color)

        var initialColor: Int
        try {
            initialColor = if (currentHex.equals("auto", true)) inheritedColor(item) else Color.parseColor(currentHex)
        } catch (e: Exception) {
            initialColor = inheritedColor(item)
        }

        val hsv = FloatArray(3)
        Color.colorToHSV(initialColor, hsv)
        val alpha = Color.alpha(initialColor)

        seekAlpha.setProgress(alpha)
        seekHue.setProgress(hsv[0].toInt())
        seekSat.setProgress((hsv[1] * 100).toInt())
        seekVal.setProgress((hsv[2] * 100).toInt())

        val listener: OnSeekBarChangeListener = object : OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val newHsv = floatArrayOf(
                    seekHue.getProgress().toFloat(),
                    seekSat.getProgress().toFloat() / 100f,
                    seekVal.getProgress().toFloat() / 100f
                )
                val newAlpha = seekAlpha.getProgress()
                val newColor = Color.HSVToColor(newAlpha, newHsv)
                preview.setBackgroundColor(newColor)
                val hex = String.format("#%08X", newColor)
                hexText.setText(hex)
                if (fromUser) {
                    holder.input.setText(hex)
                    holder.input.setSelection(hex.length)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }

        seekAlpha.setOnSeekBarChangeListener(listener)
        seekHue.setOnSeekBarChangeListener(listener)
        seekSat.setOnSeekBarChangeListener(listener)
        seekVal.setOnSeekBarChangeListener(listener)

        if (item.type() == XMLPrefsSave.AUTO_COLOR) {
            autoButton.visibility = View.VISIBLE
            styleChoice(holder.itemView.context, autoButton, currentHex.equals("auto", true))
            autoButton.setOnClickListener {
                holder.input.setText("auto")
                holder.input.setSelection(4)
                val inherited = inheritedColor(item)
                preview.setBackgroundColor(inherited)
                hexText.text = holder.itemView.context.getString(R.string.editor_tuixtadapter_auto_a4b6e, String.format("#%08X", inherited))
            }
        } else {
            autoButton.visibility = View.GONE
        }

        // Initial trigger
        listener.onProgressChanged(null, 0, false)

        holder.colorPicker.addView(dialogView)
        holder.colorPicker.visibility = View.VISIBLE
    }

    private fun styleColorPicker(dialogView: View) {
        val context = dialogView.getContext()
        dialogView.setBackgroundColor(Color.TRANSPARENT)

        val title = dialogView.findViewById<TextView?>(R.id.picker_title)
        if (title != null) {
            title.setVisibility(View.GONE)
        }

        val accent = rowAccentColor()
        val text = rowTextColor()
        tintSeekBar(dialogView.findViewById<SeekBar?>(R.id.seek_alpha), accent)
        tintSeekBar(dialogView.findViewById<SeekBar?>(R.id.seek_hue), accent)
        tintSeekBar(dialogView.findViewById<SeekBar?>(R.id.seek_sat), accent)
        tintSeekBar(dialogView.findViewById<SeekBar?>(R.id.seek_val), accent)

        stylePickerLabels(dialogView, text)
        val hexText = dialogView.findViewById<TextView?>(R.id.hex_preview)
        if (hexText != null) {
            hexText.setTextColor(text)
            hexText.setTypeface(Tuils.getTypeface(context), Typeface.BOLD)
            hexText.setBackground(rect(context, rowColor(), rowBorderColor(), 1.25f))
            hexText.setPadding(
                dp(context, 8f),
                dp(context, 8f),
                dp(context, 8f),
                dp(context, 8f)
            )
        }
        dialogView.findViewById<TextView?>(R.id.auto_color)?.let { styleButton(context, it, false) }
    }

    private fun stylePickerLabels(root: View?, textColor: Int) {
        if (root !is ViewGroup) {
            return
        }
        val group = root
        for (i in 0..<group.getChildCount()) {
            val child = group.getChildAt(i)
            if (child is TextView && child.getId() != R.id.hex_preview && child.getId() != R.id.picker_title && child.getId() != R.id.auto_color) {
                val label = child
                label.setTextColor(textColor)
                label.setTypeface(Tuils.getTypeface(root.getContext()), Typeface.BOLD)
            } else {
                stylePickerLabels(child, textColor)
            }
        }
    }

    private fun tintSeekBar(seekBar: SeekBar?, color: Int) {
        if (seekBar == null) {
            return
        }
        TuixtTheme.styleSlider(seekBar.context, seekBar, color)
    }

    override fun getItemCount(): Int {
        return visibleRows.size
    }

    class SectionHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val title: TextView = itemView as TextView
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        var title: TextView
        var description: TextView
        var toggle: TextView
        var action: TextView
        var options: LinearLayout
        var colorPicker: ViewGroup
        var colorPreview: View
        var input: EditText
        var textWatcher: TextWatcher? = null
        /** The value the input was filled with, to tell a typed change from a stale one. */
        var boundValue: String = ""

        init {
            title = itemView.findViewById<TextView>(R.id.setting_title)
            description = itemView.findViewById<TextView>(R.id.setting_description)
            toggle = itemView.findViewById<TextView>(R.id.setting_switch)
            action = itemView.findViewById<TextView>(R.id.setting_action)
            options = itemView.findViewById<LinearLayout>(R.id.setting_options)
            colorPicker = itemView.findViewById<ViewGroup>(R.id.setting_color_picker)
            colorPreview = itemView.findViewById<View>(R.id.setting_color_preview)
            input = itemView.findViewById<EditText>(R.id.setting_input)
        }
    }

    data class SettingsRow(
        val item: XMLPrefsSave?,
        val section: String?,
        val sectionHeader: Boolean,
        /** A search result that does not change the current home mode. */
        val otherMode: Boolean = false
    ) {
        companion object {
            fun section(title: String): SettingsRow = SettingsRow(null, title, true)

            fun setting(item: XMLPrefsSave, section: String): SettingsRow = SettingsRow(item, section, false)
        }
    }

    companion object {
        private const val OPTIONS_PER_ROW = 4
        private const val VIEW_TYPE_SECTION = 0
        private const val VIEW_TYPE_SETTING = 1
    }
}

/** The name a settings row shows for [item]; settings search uses the same names. */
internal fun settingDisplayLabel(context: Context, item: XMLPrefsSave): String {
    return when (item.label()) {
        "enable_private_command" -> context.getString(R.string.setting_behavior_enable_private_command_label)
        "breath_out" -> context.getString(R.string.setting_behavior_breath_out_label)
        "breath_out_seconds" -> context.getString(R.string.setting_behavior_breath_out_seconds_label)
        "unified_status_border" -> context.getString(R.string.editor_tuixtadapter_unified_bottom_console_d8bbf)
        "show_ascii" -> context.getString(R.string.editor_tuixtadapter_show_ascii_txt_871d6)
        "show_ascii_landscape" -> context.getString(R.string.editor_tuixtadapter_show_ascii_in_landscape_587c0)
        "ascii_max_lines" -> context.getString(R.string.editor_tuixtadapter_ascii_viewport_rows_30da0)
        "ascii_pane_height_rows" -> context.getString(R.string.editor_tuixtadapter_ascii_pane_height_2d2b7)
        "ascii_animation" -> context.getString(R.string.editor_tuixtadapter_enable_animated_ascii_5a922)
        "ascii_animation_frame_delay_ms" -> context.getString(R.string.editor_tuixtadapter_animation_frame_delay_46de0)
        "ascii_animation_max_file_kb" -> context.getString(R.string.editor_tuixtadapter_max_ascii_import_file_size_7ae47)
        "ascii_index" -> context.getString(R.string.editor_tuixtadapter_ascii_position_4b86a)
        "ascii_size" -> context.getString(R.string.editor_tuixtadapter_legacy_ascii_text_size_37f49)
        "ascii_status_alignment" -> context.getString(R.string.editor_tuixtadapter_ascii_alignment_bb48f)
        "ascii_text_color" -> context.getString(R.string.editor_tuixtadapter_ascii_text_color_ee845)
        "ascii_status_background_color" -> context.getString(R.string.editor_tuixtadapter_ascii_background_color_e5078)
        "ascii_status_text_shadow_color" -> context.getString(R.string.editor_tuixtadapter_ascii_text_shadow_color_1219b)
        else -> item.label()
    } ?: ""
}
