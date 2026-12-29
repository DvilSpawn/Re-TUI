package ohi.andre.consolelauncher.presentation

import android.app.Activity
import android.content.Context
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.settingDisplayLabel
import ohi.andre.consolelauncher.managers.settings.FormatTokens
import ohi.andre.consolelauncher.managers.settings.LauncherMode
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.settings.SettingControls
import ohi.andre.consolelauncher.managers.settings.SettingGroups
import ohi.andre.consolelauncher.managers.settings.SettingModes
import ohi.andre.consolelauncher.managers.settings.UnifiedStatusSettings
import ohi.andre.consolelauncher.managers.settings.SettingsMap
import ohi.andre.consolelauncher.managers.settings.SettingsRefreshCoordinator
import ohi.andre.consolelauncher.managers.settings.SettingsTools
import ohi.andre.consolelauncher.managers.settings.StatusRowResolver
import ohi.andre.consolelauncher.managers.settings.StyleCards
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.Tuils

/**
 * The settings page's lower half: tmux-style tabs, the sections of the tab, then every setting of the chosen
 * section with the control its type calls for, and a prompt that shows (and takes) the command for each change.
 * Every setting in the launcher is reachable from here ([SettingsMap]).
 */
internal object SettingsPane {
    private const val SWATCH_SIZE_DP = 28

    /** The section shown, e.g. `home/status/battery`. */
    var path: String = ""
    private val lastByTab = HashMap<SettingsMap.Tab, String>()
    /** Non-null while searching. */
    private var query: String? = null
    /** The setting whose editor is open, by name. */
    private var open: String? = null
    /** The selected piece in the open format editor. */
    private var piece = -1
    /** How to put back each change, newest last. */
    /** Each change: the command that made it, and how to put it back. */
    private val undo = ArrayList<Pair<String, (Context) -> Unit>>()
    /** [u]ndo was tapped: the prompt asks before taking the last change back. */
    private var confirming = false
    /** The command the last change amounts to, shown on the prompt. */
    private var said = ""
    private var typing = false
    var scroll = 0
    /** Set when the section changed, so the next build starts at the top instead of the old scroll. */
    private var fresh = false
    /** A row to scroll to on the next build. */
    private var jump: String? = null
    /** Groups opened or closed by hand, by "path#group"; the rest start as [startsOpen] says. */
    private val folded = HashMap<String, Boolean>()

    /** True from a build until its scroll is put back; until then the new list reads as scrolled to the top. */
    private var restoring = false

    /**
     * Keeps the pane's scroll across a rebuild, unless the section changed. A rebuild that comes before the last
     * one was laid out (a change that reloads the home rebuilds the page more than once) keeps the saved scroll.
     */
    fun keepScroll(y: Int?) { if (fresh) fresh = false else if (y != null && !restoring) scroll = y }

    private val byName: Map<String, XMLPrefsSave> by lazy { SettingsMap.all.associateBy { it.label().orEmpty() } }

    fun setting(name: String): XMLPrefsSave? = byName[name]

    /**
     * What a setting holds as the home screen reads it. Text kept empty on purpose (a bare notes header) stays
     * empty; for colours, numbers and switches an empty value means the default.
     */
    fun value(s: XMLPrefsSave): String = when (s.type()) {
        XMLPrefsSave.TEXT -> LauncherSettings.raw(s) ?: s.defaultValue().orEmpty()
        else -> LauncherSettings.own(s)
    }

    /** The section the last change was made in. */
    private var changedAt = ""

    /**
     * What stands in for the preview on a section that does not change the home screen, or null where the preview
     * shows: the last change made there, or a line saying nothing here shows on the home.
     */
    fun placeholder(context: Context): String? {
        if (query != null || SettingsMap.changesHome(path)) return null
        return if (changedAt == path && said.isNotEmpty()) context.getString(R.string.settings_page_no_preview_changed, said)
        else context.getString(R.string.settings_page_no_preview)
    }

    /** Shows [command] on the prompt as what the last action amounts to. */
    fun say(command: String) { said = command }

    /** Saves what is typed in an open raw box but not yet confirmed, before the page closes or moves away. */
    private var unsaved: (() -> Unit)? = null

    fun saveTyped() { val save = unsaved; unsaved = null; save?.invoke() }

    fun reset() { unsaved = null; query = null; open = null; piece = -1; typing = false; scroll = 0; said = ""; confirming = false
        wallSource = null; wallScene = null; wallMenu = null }

    /** Moves to [newPath], keeping it as that tab's last place. */
    fun go(newPath: String, openRow: String? = null) {
        saveTyped()
        if (newPath != path) { open = null; piece = -1; scroll = 0; fresh = true; wallMenu = null }
        if (openRow != null) {
            open = openRow; jump = openRow
            // A row jumped to shows, whatever group it sits in.
            byName[openRow]?.let { s -> SettingGroups.of(newPath, s, SettingsMap.at(newPath))?.let { folded["$newPath#$it"] = true } }
        }
        path = newPath
        query = null
        lastByTab[SettingsMap.tabOf(newPath)] = newPath
    }

    private fun firstPath(tab: SettingsMap.Tab): String = lastByTab[tab] ?: sections(tab).firstOrNull() ?: tab.id

    /** The sections of a tab that matter in the current mode; on the home tab the mode's own section comes first. */
    private fun sections(tab: SettingsMap.Tab): List<String> {
        val mode = LauncherMode.current()
        val shown = SettingsMap.sections(tab).filter { p ->
            SettingsTools.at(p).isNotEmpty() || SettingsMap.at(p).any { SettingModes.appliesTo(it, mode) }
        }
        val own = SettingsMap.MODE_SECTION[mode]?.takeIf { it in shown } ?: return shown
        return listOf(own) + (shown - own)
    }

    /** Whether [p] is a section the page shows in the current mode. */
    fun fits(p: String): Boolean = p in sections(SettingsMap.tabOf(p))

    /** The setting whose editor is open, by name. */
    val openRow: String? get() = open

    private fun sectionName(p: String) = if (p == "home/status") "status" else SettingsMap.name(p)

    // ── building ──────────────────────────────────────────────────────────

    fun build(act: Activity, k: HomeEditPopup.Kit, bg: Int): View {
        val pane = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; tag = "pane" }
        pane.addView(tabs(act, k, bg))
        pane.addView(if (query != null) searchField(act, k) else sectionsRow(act, k))
        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(act, 12)) }
        resultsBody = if (query != null) body else null
        if (query != null) results(act, k, bg, body) else section(act, k, bg, body)
        val scroller = ScrollView(act).apply {
            tag = "body"; isVerticalScrollBarEnabled = false
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Noted as it moves: a change that reloads the home takes this page off with it, before it can be read.
            setOnScrollChangeListener { _, _, y, _, _ -> if (!restoring) scroll = y }
        }
        // Restore the scroll once the new rows are laid out; before that the scroll view has nothing to scroll.
        restoring = true
        body.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                if (b - t <= 0) return
                v.removeOnLayoutChangeListener(this)
                val target = jump?.let { body.findViewWithTag<View>(it) }
                jump = null
                if (target != null) { scroll = target.top; fresh = false }
                scroller.scrollTo(0, scroll)
                restoring = false
            }
        })
        pane.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        pane.addView(prompt(act, k, bg))
        return pane
    }

    // 0:look 1:home 2:wall 3:apps 4:more          /
    private fun tabs(act: Activity, k: HomeEditPopup.Kit, bg: Int): View {
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val current = SettingsMap.tabOf(path)
        SettingsMap.Tab.entries.forEachIndexed { i, tab ->
            val on = tab == current && query == null
            row.addView(reverse(k.text(" $i:${tab.id} ", if (on) bg else k.dim, bold = on), on, k).apply {
                minHeight = dp(act, 36); gravity = Gravity.CENTER
                contentDescription = act.getString(R.string.settings_page_tab, tab.id)
                setOnClickListener { HomeEditMode.go(firstPath(tab)) }
            })
        }
        row.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(reverse(k.text(" / ", if (query != null) bg else k.accent, bold = true), query != null, k).apply {
            minHeight = dp(act, 36); minWidth = dp(act, 40); gravity = Gravity.CENTER
            contentDescription = act.getString(R.string.settings_page_search)
            setOnClickListener { query = if (query == null) "" else null; open = null; HomeEditMode.repaint() }
        })
        return row
    }

    // clock battery [memory] storage …
    private fun sectionsRow(act: Activity, k: HomeEditPopup.Kit): View {
        val names = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        var chosen: View? = null
        for (p in sections(SettingsMap.tabOf(path))) {
            val on = p == path
            val name = sectionName(p)
            names.addView(k.text(if (on) "[$name]" else " $name ", if (on) k.ink else k.dim, bold = on).apply {
                minHeight = dp(act, 36); gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, dp(act, 4), 0)
                setOnClickListener { HomeEditMode.go(p) }
                if (on) chosen = this
            })
        }
        return HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false; addView(names)
            chosen?.let { c -> androidx.core.view.OneShotPreDrawListener.add(this) { scrollTo((c.left - width / 3).coerceAtLeast(0), 0) } }
        }
    }

    private fun searchField(act: Activity, k: HomeEditPopup.Kit): View = field(act, k, query.orEmpty(), act.getString(R.string.settings_page_search_hint)) { text ->
        query = text; HomeEditMode.repaint()
    }.apply {
        // Search as you type.
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable) {
                if (s.toString() == query) return
                query = s.toString()
                removeCallbacks(searchNow); postDelayed(searchNow, 300)
            }
        })
        post { requestFocus(); setSelection(text.length); showKeyboard(this) }
    }

    private var resultsBody: LinearLayout? = null
    private val searchNow = Runnable {
        val body = resultsBody ?: return@Runnable
        val act = body.context as? Activity ?: return@Runnable
        val k = HomeEditPopup.Kit(act)
        body.removeAllViews()
        results(act, k, k.page, body)
    }

    private fun results(act: Activity, k: HomeEditPopup.Kit, bg: Int, body: LinearLayout) {
        val words = query.orEmpty().lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) { body.addView(note(act, k, act.getString(R.string.settings_page_search_empty))); return }
        val hits = SettingsMap.all.filter { s ->
            if (s.label() == "auto_color_pick" || SettingsMap.retired(s)) return@filter false  // a legacy migration flag, not a choice to offer
            val hay = (s.label().orEmpty().replace('_', ' ') + " " + settingDisplayLabel(act, s) + " " + SettingsMap.pathOf(s) + " " +
                runCatching { s.info(act) }.getOrDefault("") + " " +
                // What a format can show counts too: "wifi" finds the network format.
                FormatTokens.of(s).joinToString(" ") { it.meaning }).lowercase()
            words.all { it in hay }
        }.sortedBy { s -> if (words.all { it in s.label().orEmpty().replace('_', ' ') }) 0 else 1 }.take(40)
        body.addView(note(act, k, act.resources.getQuantityString(R.plurals.settings_page_found, hits.size, hits.size)))
        for (s in hits) {
            body.addView(k.text("~/" + SettingsMap.pathOf(s), k.dim).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(0, dp(act, 8), 0, 0)
                setOnClickListener { HomeEditMode.go(SettingsMap.pathOf(s), s.label()) }
            })
            body.addView(row(act, k, bg, s))
        }
    }

    private fun section(act: Activity, k: HomeEditPopup.Kit, bg: Int, body: LinearLayout) {
        val mode = LauncherMode.current()
        val settings = SettingsMap.at(path)
        // While the unified status pane is on, a status line's own look and format do nothing: set aside, with a way out.
        val unused = if (mode == LauncherMode.CLASSIC) settings.filter { SettingModes.appliesTo(it, mode) && UnifiedStatusSettings.ignores(it) } else emptyList()
        val shown = settings.filter { SettingModes.appliesTo(it, mode) && !hiddenByChoice(it) && it !in unused }
        val name = sectionName(path)
        body.addView(k.text("# $name · " + act.resources.getQuantityString(R.plurals.settings_page_count, shown.size, shown.size) +
            settings.count { !SettingModes.appliesTo(it, mode) }.let { n -> if (n > 0) " · " + act.getString(R.string.settings_page_other_modes, n) else "" }, k.dim)
            .apply { setPadding(0, dp(act, 6), 0, dp(act, 4)) })

        // Cards only where this home draws what they change (a status line's cards do nothing outside Classic).
        val cards = StyleCards.of(name)
        if (cards.isNotEmpty() && cards.first().values.keys.any { n -> byName[n]?.let { SettingModes.appliesTo(it, mode) && it !in unused } == true })
            body.addView(cardsRow(act, k, bg, name))

        // The art itself is a file; Terminal's fetch and Classic's ASCII line both show it.
        if ((path == "home/terminal" && mode == LauncherMode.TERMINAL) || path == "home/status/ascii") PageAscii.add(act, k, bg, body)
        PageTools.addFor(path, act, k, bg, body)
        if (path == "wall") wallActions(act, k, bg, body)
        if (path == "look/presets") presets(act, k, body)
        if (path == "home/status" && LauncherMode.current() == LauncherMode.CLASSIC) body.addView(HomeEditMode.statusOrder(act, k))

        val groups = SettingGroups.ordered(path, shown)
        for ((i, pair) in groups.withIndex()) {
            val (group, rows) = pair
            if (group == null) { rows.forEach { body.addView(row(act, k, bg, it)) }; continue }
            val key = "$path#$group"
            // With no open part, the first group starts open, so a section never opens to bare headings only.
            val isOpen = folded[key] ?: (i == 0) || rows.any { it.label() == open }
            body.addView(groupHeading(act, k, group, rows.size, isOpen) { folded[key] = !isOpen; HomeEditMode.repaint() })
            if (isOpen) rows.forEach { body.addView(row(act, k, bg, it)) }
        }
        if (unused.isNotEmpty()) {
            body.addView(note(act, k, act.resources.getQuantityString(R.plurals.settings_page_unified_unused, unused.size, unused.size)))
            body.addView(k.action("▸ " + act.getString(R.string.settings_page_unified_off)) {
                change(act, mapOf(ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption.unified_status_border to "false"),
                    "set unified_status_border false")
            })
        }

        // Settings from other sections that also shape this mode's home.
        val also = SettingsMap.alsoAt(path).filter { it !in shown && SettingModes.appliesTo(it, mode) }
        if (also.isNotEmpty()) {
            body.addView(k.text("# " + act.getString(R.string.settings_page_also, name), k.dim).apply { setPadding(0, dp(act, 14), 0, dp(act, 4)) })
            for (s in also) {
                body.addView(k.text("~/" + SettingsMap.pathOf(s), k.dim).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(0, dp(act, 6), 0, 0)
                    setOnClickListener { HomeEditMode.go(SettingsMap.pathOf(s), s.label()) }
                })
                body.addView(row(act, k, bg, s))
            }
        }
    }

    // ▸ colours · 5 ─────────────
    private fun groupHeading(act: Activity, k: HomeEditPopup.Kit, group: String, count: Int, isOpen: Boolean, flip: () -> Unit): View {
        val name = when (group) {
            SettingGroups.COLOURS -> act.getString(R.string.settings_page_group_colours)
            SettingGroups.BORDER -> act.getString(R.string.settings_page_group_border)
            SettingGroups.ADVANCED -> act.getString(R.string.settings_page_group_advanced)
            else -> group
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(act, 44)
            setPadding(0, dp(act, 6), 0, 0)
            addView(k.text((if (isOpen) "▾ " else "▸ ") + "$name · $count ", if (isOpen) k.accent else k.ink, bold = true))
            addView(View(act).apply { setBackgroundColor(k.dim) }, LinearLayout.LayoutParams(0, dp(act, 1), 1f))
            contentDescription = act.getString(if (isOpen) R.string.settings_page_group_close else R.string.settings_page_group_open, name, count)
            setOnClickListener { flip() }
        }
    }

    /**
     * Settings the page leaves out of their section: Mono's own ink and paper unless its custom preset is on, the font
     * switch and file the font picker above them sets, auto colour pick (presets and colour edits switch it off), and the
     * dash lengths while borders are solid.
     */
    private fun hiddenByChoice(s: XMLPrefsSave): Boolean = s.label() in setOf("system_font", "font_file", "auto_color_pick") ||
        (s.label() in setOf("dashed_border_dash_length", "dashed_border_gap_length") && byName["enable_dashed_border"]?.let { value(it).toBoolean() } == false) ||
        (s.label() == "mono_ink_color" || s.label() == "mono_paper_color") &&
            byName["mono_preset"]?.let { value(it).trim().lowercase() } != ohi.andre.consolelauncher.managers.settings.MonoMode.CUSTOM

    // ── style cards ───────────────────────────────────────────────────────

    private fun cardsRow(act: Activity, k: HomeEditPopup.Kit, bg: Int, part: String): View {
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(act, 4), 0, dp(act, 8)) }
        val current = StyleCards.current(part) { name -> byName[name]?.let { value(it) } }
        for (card in StyleCards.of(part)) {
            val on = card === current
            val box = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                val pad = dp(act, 8)
                setPadding(pad, pad / 2, pad, pad)
                background = k.box(if (on) k.accent else k.dim, heavier = on)
                minimumWidth = dp(act, 120)
                contentDescription = act.getString(R.string.settings_page_card, card.name)
                setOnClickListener { applyCard(act, part, card) }
            }
            box.addView(reverse(k.text(" ${card.name} ", if (on) bg else k.dim, bold = on), on, k).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) })
            box.addView(k.text(cardSample(card), k.ink).apply {
                setPadding(0, dp(act, 4), 0, 0); maxLines = 3; maxWidth = dp(act, 220)
            })
            row.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(act, 8) })
        }
        return HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun cardSample(card: StyleCards.Card): String = card.values.entries.joinToString("\n") { (name, value) ->
        when (name) {
            "status_time_format" -> clockSample(value)
            "battery_progress_bar" -> ""
            else -> FormatTokens.sample(value, FormatTokens.byName[name].orEmpty())
        }
    }.trim().let { if (card.values["battery_progress_bar"] == "true") "[■■■■■■■■□□] $it" else it }.ifEmpty { "—" }

    fun applyCard(context: Context, part: String, card: StyleCards.Card) {
        val values = card.values.mapNotNull { (name, value) -> byName[name]?.let { it to value } }.toMap()
        change(context, values, "style $part ${quote(card.name)}")
    }

    // ── a setting's row ───────────────────────────────────────────────────

    /** A setting's name as the page writes it: lowercase words, whether it is a key (deviceName) or a label. */
    fun displayName(context: Context, s: XMLPrefsSave): String = settingDisplayLabel(context, s)
        .replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').lowercase(java.util.Locale.getDefault())

    private fun row(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: XMLPrefsSave): View {
        val name = s.label().orEmpty()
        val kind = SettingControls.kindOf(s)
        val value = value(s)
        val isOpen = open == name
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(act, 6), 0, dp(act, 6)); tag = name }
        val top = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(act, 40) }
        val title = k.text((if (isOpen) "▾ " else "▸ ") + displayName(act, s), if (isOpen) k.accent else k.ink, bold = isOpen).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { open = if (isOpen) null else name; piece = -1; HomeEditMode.repaint() }
            setOnLongClickListener { change(act, mapOf(s to s.defaultValue()), "set $name ${quote(s.defaultValue().orEmpty())}"); true }
            contentDescription = settingDisplayLabel(act, s) + ", " + value
        }
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        when (kind) {
            SettingControls.Kind.TOGGLE -> {
                val on = value.toBoolean()
                top.addView(k.button(if (on) "■ on" else "□ off") { change(act, mapOf(s to (!on).toString()), "set $name ${!on}") }
                    .apply {
                        setTextColor(if (on) k.accent else k.dim)
                        // On and off are one width, so every switch on the page lines up.
                        minWidth = (maxOf(paint.measureText("■ on"), paint.measureText("□ off")) + paddingLeft + paddingRight).toInt() + 1
                    })
            }
            SettingControls.Kind.COLOUR -> {
                top.addView(k.text(value, k.dim).apply { setPadding(dp(act, 8), 0, dp(act, 8), 0); setOnClickListener { title.performClick() } })
                top.addView(swatch(act, k, LauncherSettings.getColor(s), true) { title.performClick() })
            }
            SettingControls.Kind.NUMBER -> {
                val n = value.trim().toIntOrNull() ?: 0
                val range = SettingControls.rangeOf(s)
                top.addView(k.button("−") { setNumber(act, s, (n - 1).coerceIn(range)) })
                top.addView(k.text(n.toString(), k.ink, bold = true).apply {
                    minWidth = dp(act, 36); gravity = Gravity.CENTER; setOnClickListener { title.performClick() }
                })
                top.addView(k.button("+") { setNumber(act, s, (n + 1).coerceIn(range)) })
            }
            SettingControls.Kind.CHOICE -> if (SettingControls.CHOICES[name].orEmpty().size > 4)
                top.addView(k.text(SettingControls.choiceName(name, value), k.ink).apply { setPadding(dp(act, 8), 0, 0, 0); setOnClickListener { title.performClick() } })
            else -> top.addView(k.text(value.replace("\n", "⏎"), k.dim).apply {
                setPadding(dp(act, 8), 0, 0, 0)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(act, 140)
                setOnClickListener { title.performClick() }
            })
        }
        col.addView(top)
        // What it shows, for the format kinds: the sample right under the name.
        if (kind == SettingControls.Kind.FORMAT && !isOpen) col.addView(k.text("  " + FormatTokens.sample(value, FormatTokens.of(s)).replace("\n", " ⏎ ").ifEmpty { "—" }, k.ink)
            .apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (kind == SettingControls.Kind.CLOCK) col.addView(k.text("  " + clockSample(value), k.ink))
        if (kind == SettingControls.Kind.CHOICE && SettingControls.CHOICES[name].orEmpty().size <= 4) col.addView(choices(act, k, bg, s))
        runCatching { s.info(act) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { info ->
            col.addView(k.text(info, k.dim).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = if (isOpen) 8 else 2; ellipsize = TextUtils.TruncateAt.END })
        }
        if (isOpen) col.addView(editor(act, k, bg, s, kind, value))
        return col
    }

    private fun choices(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: XMLPrefsSave): View {
        val name = s.label().orEmpty()
        val value = value(s)
        val flow = FlowLayout(act, dp(act, 6))
        for (option in SettingControls.CHOICES[name].orEmpty()) {
            val on = option.equals(value, ignoreCase = true)
            flow.addView(reverse(k.button(SettingControls.choiceName(name, option)) { change(act, mapOf(s to option), "set $name $option") }, on, k)
                .apply { setTextColor(if (on) bg else k.dim) })
        }
        return flow
    }

    /** The editor under an open row: the control's long form, then the raw value and the default. */
    private fun editor(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: XMLPrefsSave, kind: SettingControls.Kind, value: String): View {
        val name = s.label().orEmpty()
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(act, 12), dp(act, 4), 0, 0) }
        when (kind) {
            SettingControls.Kind.COLOUR -> {
                val fill = isFill(name)
                // A background keeps its see-through; a text colour is always solid.
                val current = LauncherSettings.getColor(s).let { if (fill) it else it or (0xFF shl 24) }
                val flow = FlowLayout(act, dp(act, 6))
                (if (fill) fills(k, s) else palette(k)).forEach { c ->
                    flow.addView(swatch(act, k, c, c == current) { change(act, mapOf(s to hex(c)), "set $name ${hex(c)}") })
                }
                // Any other colour: the wallpaper tab's picker, from the current one.
                flow.addView(k.button(act.getString(R.string.settings_page_colour_custom)) {
                    ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.showColorPicker(act, current, name, alpha = fill) { c ->
                        change(act, mapOf(s to hex(c)), "set $name ${hex(c)}")
                    }
                }.apply {
                    minHeight = dp(act, SWATCH_SIZE_DP)
                    setPadding(paddingLeft, 0, paddingRight, 0)
                })
                col.addView(flow)
                if (fill) col.addView(opacity(act, k, bg, s, current))
            }
            SettingControls.Kind.CHOICE -> if (SettingControls.CHOICES[name].orEmpty().size > 4) col.addView(choices(act, k, bg, s))
            SettingControls.Kind.FORMAT -> col.addView(FormatEditor.build(act, k, bg, s, value))
            SettingControls.Kind.CLOCK -> col.addView(clockEditor(act, k, bg, s, value))
            else -> {}
        }
        // The raw value, for anyone who knows exactly what they want.
        fun save(text: String) {
            if (kind == SettingControls.Kind.NUMBER) setNumber(act, s, text.trim().toIntOrNull() ?: return)
            else change(act, mapOf(s to text), "set $name ${quote(text)}")
        }
        val raw = field(act, k, value, s.defaultValue().orEmpty()) { text -> unsaved = null; save(text) }
        raw.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(t: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(t: android.text.Editable?) {
                val text = t?.toString().orEmpty()
                unsaved = if (text == value) null else ({ save(text) })
            }
        })
        if (kind == SettingControls.Kind.NUMBER) raw.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        col.addView(k.line(k.text("raw", k.dim), raw.apply { minWidth = dp(act, 180) }))
        // Pill marks the font cannot draw show as boxes: say which, as the widget creator does.
        if (s === Ui.terminal_pill_left || s === Ui.terminal_pill_right) {
            val paint = android.graphics.Paint().apply { typeface = Tuils.getTypeface(act) }
            val lacking = value.codePoints().toArray().map { String(Character.toChars(it)) }.filter { !paint.hasGlyph(it) }.distinct()
            if (lacking.isNotEmpty()) col.addView(k.text("! " + act.getString(R.string.settings_page_pill_glyphs, lacking.joinToString(" ")), k.accent))
        }
        col.addView(k.line(k.button("↺ " + act.getString(R.string.settings_page_default, s.defaultValue().orEmpty().ifEmpty { "—" })) {
            change(act, mapOf(s to s.defaultValue()), "set $name ${quote(s.defaultValue().orEmpty())}")
        }.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(act, 300) }))
        return col
    }

    private fun setNumber(context: Context, s: XMLPrefsSave, n: Int) = change(context, mapOf(s to n.toString()), "set ${s.label()} $n")

    // ── the clock ─────────────────────────────────────────────────────────

    private val CLOCK_PIECES = listOf("HH" to "hour", "h" to "hour 1–12", "mm" to "minutes", "ss" to "seconds", "a" to "am/pm",
        "EEE" to "day", "EEEE" to "weekday", "d" to "date", "MMM" to "month", "MM" to "month no.", "yyyy" to "year",
        "{clock_words}" to "time in words", ":" to ":", " " to "space", " · " to "·")

    fun clockSample(format: String): String = runCatching {
        java.util.Date().let { now -> java.text.SimpleDateFormat(format.replace("{clock_words}",
            "'" + ohi.andre.consolelauncher.managers.time.TimeManager.clockWords(now) + "'"), java.util.Locale.getDefault()).format(now) }
    }.getOrDefault(format)

    private fun clockEditor(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: XMLPrefsSave, value: String): View {
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(k.text(act.getString(R.string.settings_page_clock_add), k.dim))
        val flow = FlowLayout(act, dp(act, 6))
        for ((code, meaning) in CLOCK_PIECES) flow.addView(k.button("+ $meaning") {
            change(act, mapOf(s to value + code), "set ${s.label()} ${quote(value + code)}")
        })
        flow.addView(k.button("⌫") {
            val cut = CLOCK_PIECES.map { it.first }.sortedByDescending { it.length }.firstOrNull { value.endsWith(it) }?.length ?: 1
            val next = value.dropLast(cut.coerceAtMost(value.length))
            change(act, mapOf(s to next), "set ${s.label()} ${quote(next)}")
        })
        col.addView(flow)
        return col
    }

    // ── the wallpaper tab's own actions ───────────────────────────────────

    private const val SOURCE_RETUI = "Re:TUI"
    private const val SOURCE_SYSTEM = "system"
    private const val SOURCE_LIVE = "live"
    /** The source and scene picked on the wall tab; null follows what the phone shows. */
    private var wallSource: String? = null
    private var wallScene: String? = null
    /** The wall tab's open dropdown: "source", "scene" or none. */
    private var wallMenu: String? = null

    /**
     * Source (Re:TUI, a system picture or any live wallpaper), then for Re:TUI a scene with its settings inline and
     * a preview button that opens the full-screen wallpaper screen at it. While Re:TUI is the running wallpaper a
     * scene or setting changes it in place, and undo takes it back.
     */
    private fun wallActions(act: Activity, k: HomeEditPopup.Kit, bg: Int, body: LinearLayout) {
        val wallpapers = android.app.WallpaperManager.getInstance(act)
        val live = runCatching { wallpapers.wallpaperInfo?.component?.className }.getOrNull()
        val running = live == ohi.andre.consolelauncher.wallpaper.RetuiWallpaperService::class.java.name
        val source = wallSource ?: if (live != null && !running) SOURCE_LIVE else SOURCE_RETUI
        body.addView(dropdown(act, k, act.getString(R.string.settings_page_wall_source), source, "source"))
        if (wallMenu == "source") body.addView(menu(act, k, bg, listOf(SOURCE_RETUI, SOURCE_SYSTEM, SOURCE_LIVE), source) {
            wallSource = it; wallMenu = null; HomeEditMode.repaint()
        })
        when (source) {
            SOURCE_SYSTEM -> {
                body.addView(note(act, k, act.getString(R.string.settings_page_wall_system_note)))
                body.addView(k.action("▤ " + act.getString(R.string.settings_page_system_wallpaper)) {
                    HomeEditMode.startTool(act, android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SET_WALLPAPER), null))
                })
            }
            SOURCE_LIVE -> {
                body.addView(note(act, k, act.getString(R.string.settings_page_wall_live_note)))
                body.addView(k.action("≋ " + act.getString(R.string.settings_page_live_wallpaper)) {
                    HomeEditMode.startTool(act, android.content.Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                })
            }
            else -> wallScenes(act, k, bg, body, running)
        }
    }

    private fun wallScenes(act: Activity, k: HomeEditPopup.Kit, bg: Int, body: LinearLayout, running: Boolean) {
        val scenes = ohi.andre.consolelauncher.wallpaper.WallpaperScenes
        val current = ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings.scene(act)
        val scene = wallScene ?: current
        if (!running) body.addView(note(act, k, act.getString(R.string.settings_page_wall_off)))
        body.addView(dropdown(act, k, act.getString(R.string.settings_page_wall_scene), scene, "scene"))
        if (wallMenu == "scene") {
            val box = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(act, 8), dp(act, 4), dp(act, 8), dp(act, 6))
                background = k.box()
            }
            val pick = { name: String -> pickScene(act, name, current, running) }
            box.addView(k.text(act.getString(R.string.settings_page_wall_recommended), k.dim).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) })
            box.addView(menu(act, k, bg, scenes.RECOMMENDED, scene, framed = false, onPick = pick))
            val rest = scenes.ORDERED.drop(scenes.RECOMMENDED.size)
            box.addView(k.text(act.getString(R.string.settings_page_wall_all, scenes.ORDERED.size), k.dim).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(act, 6), 0, 0)
            })
            box.addView(menu(act, k, bg, rest, scene, framed = false, onPick = pick))
            body.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(act, 4) })
        }

        val choices = scenes.choices(act, scene)
        val key = "wall#settings"
        val isOpen = folded[key] ?: true
        if (choices.isNotEmpty()) {
            body.addView(groupHeading(act, k, act.getString(R.string.settings_page_wall_settings, scene), choices.size, isOpen) {
                folded[key] = !isOpen; HomeEditMode.repaint()
            })
        } else body.addView(note(act, k, act.getString(R.string.settings_page_wall_preview_note)))
        val preview = {
            HomeEditMode.startTool(act, android.content.Intent(act, ohi.andre.consolelauncher.wallpaper.RetuiWallpaperActivity::class.java)
                .putExtra("preview_scene", scene))
        }
        // Shown on the running wallpaper only when it is this scene; otherwise saved for when it is used.
        val refresh = { c: Context ->
            if (running && ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings.scene(c) == scene)
                c.sendBroadcast(android.content.Intent(ohi.andre.consolelauncher.wallpaper.RetuiWallpaperService.ACTION_REFRESH).setPackage(c.packageName))
        }
        if (isOpen) for (choice in choices) {
            val label = act.getString(choice.label).lowercase(java.util.Locale.getDefault())
            body.addView(k.text(label, k.dim).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(act, 6), 0, 0) })
            val value = choice.get(act)
            val flow = FlowLayout(act, dp(act, 6))
            for (option in choice.values) {
                val on = option == value
                flow.addView(reverse(k.button(option) {
                    // A colour of your own is picked on the full-screen screen.
                    if (option == choice.custom) { preview(); return@button }
                    if (on) return@button
                    choice.set(act, option); refresh(act)
                    changed("wallpaper " + quote(scene) + " " + label + " " + quote(option)) { c -> choice.set(c, value); refresh(c) }
                }, on, k).apply { setTextColor(if (on) bg else k.dim) })
            }
            body.addView(flow)
        }

        // The scene's "new …" and preview: equal halves, or preview alone.
        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(act, 8), 0, 0) }
        scenes.regrowLabel(scene)?.let { label ->
            buttons.addView(k.button("↻ " + act.getString(label).lowercase(java.util.Locale.getDefault())) {
                scenes.regrow(act, scene); refresh(act)
                changed("wallpaper " + quote(scene) + " new") { c -> scenes.regrow(c, scene, -1); refresh(c) }
            }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(act, 8) })
        }
        buttons.addView(k.button("▣ " + act.getString(R.string.settings_page_wall_preview)) { preview() }
            .apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(buttons)
    }

    /** Picks [name] on the wall tab; while Re:TUI is the wallpaper it switches there too (undo switches back). */
    private fun pickScene(act: Activity, name: String, current: String, running: Boolean) {
        wallScene = name; wallMenu = null
        // A photo and Nagomi (its own service) need the full-screen screen and Android's apply page.
        val inPlace = running && name != ohi.andre.consolelauncher.wallpaper.pixel.PhotoDitherView.SCENE &&
            name != ohi.andre.consolelauncher.wallpaper.nagomi.NagomiView.SCENE
        if (inPlace && name != current) {
            fun show(scene: String) {
                ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings.saveScene(act, scene)
                ohi.andre.consolelauncher.wallpaper.RetuiWallpaperService.applyStaged(act)
            }
            show(name)
            changed("wallpaper " + quote(name)) { show(current); wallScene = current }
        }
        HomeEditMode.repaint()
    }

    /** A dropdown's closed row: its name, and its value in a box that opens the list. */
    private fun dropdown(act: Activity, k: HomeEditPopup.Kit, name: String, value: String, id: String): View {
        val isOpen = wallMenu == id
        val flip = { wallMenu = if (isOpen) null else id; HomeEditMode.repaint() }
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(act, 44)
            addView(k.text((if (isOpen) "▾ " else "▸ ") + name, if (isOpen) k.accent else k.ink, bold = isOpen).apply {
                setOnClickListener { flip() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(k.button(value + "  " + if (isOpen) "▴" else "▾", act.getString(R.string.settings_page_wall_choose, name, value)) { flip() }.apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                minWidth = dp(act, 150)
                if (isOpen) background = k.box(k.accent)
            })
        }
    }

    /** A dropdown's open list: one row per value, the chosen one reversed. */
    private fun menu(act: Activity, k: HomeEditPopup.Kit, bg: Int, values: List<String>, chosen: String,
                     framed: Boolean = true, onPick: (String) -> Unit): View {
        val list = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            if (framed) { setPadding(dp(act, 8), dp(act, 4), dp(act, 8), dp(act, 4)); background = k.box() }
        }
        for (value in values) {
            val on = value == chosen
            list.addView(reverse(k.text(" $value", if (on) bg else k.ink, bold = on), on, k).apply {
                minHeight = dp(act, 36); gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { onPick(value) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return list
    }

    // ── presets ───────────────────────────────────────────────────────────

    /** A preset to offer for applying when the presets section next opens (set by the import and market screens). */
    var offer: String? = null

    private fun applyPreset(act: Activity, name: String) =
        ohi.andre.consolelauncher.commands.tuixt.PresetPartsSheet.askApply(act, name, overPage = true) { parts ->
            val message = ohi.andre.consolelauncher.commands.main.raw.preset.Apply.applyParts(act, name, parts)
            said = "preset -apply " + quote(name)
            android.widget.Toast.makeText(act, message, android.widget.Toast.LENGTH_LONG).show()
            LauncherActivity.instance?.refreshUiInPlace()
            HomeEditMode.repaintSoon()
        }

    /** Every preset, built-in and saved; tap one to pick which parts of it to take, as `preset -apply` does. */
    private fun presets(act: Activity, k: HomeEditPopup.Kit, body: LinearLayout) {
        val manager = ohi.andre.consolelauncher.managers.preset.PresetManager
        val names = runCatching { manager.listAllPresetNames() }.getOrDefault(mutableListOf())
        body.addView(note(act, k, act.getString(R.string.settings_page_presets_apply)))
        val flow = FlowLayout(act, dp(act, 6))
        for (name in names) {
            val builtIn = runCatching { manager.isBuiltInPreset(name) }.getOrDefault(false)
            flow.addView(k.button((if (builtIn) "◇ " else "◆ ") + name) { applyPreset(act, name) })
        }
        // A preset just imported or downloaded from this page comes back here to be applied in view of the preview.
        offer?.let { name -> offer = null; body.post { applyPreset(act, name) } }
        if (names.isEmpty()) flow.addView(k.text("—", k.dim))
        body.addView(flow)
        body.addView(k.action("↶ " + act.getString(R.string.settings_page_presets_undo)) {
            val message = try { manager.undo(); act.getString(R.string.command_preset_undone) }
                catch (e: Exception) { e.message ?: act.getString(R.string.output_error) }
            said = "preset -undo"
            android.widget.Toast.makeText(act, message, android.widget.Toast.LENGTH_LONG).show()
            LauncherActivity.instance?.refreshUiInPlace()
            HomeEditMode.repaintSoon()
        })
    }

    // ── the prompt ────────────────────────────────────────────────────────

    // $ set battery_format "%v%"▌                [u]ndo 3 [d]one
    // $ undo set battery_format "%v%"?             [y]es [n]o
    private fun prompt(act: Activity, k: HomeEditPopup.Kit, bg: Int): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(act, 2), 0, dp(act, 2))
        }
        row.addView(k.text("$ ", k.accent, bold = true))
        val last = undo.lastOrNull()
        if (confirming && last != null) {
            // A tap on [u]ndo could throw away a long edit: say which change goes back, and wait for a yes.
            row.addView(k.text(act.getString(R.string.settings_page_undo_ask, last.first), k.accent).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.START; gravity = Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(slim(act, k.button("[y]es") { confirming = false; undoLast(act) }))
            row.addView(slim(act, k.button("[n]o") { confirming = false; HomeEditMode.repaint() }), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(act, 4) })
            return row
        }
        confirming = false
        if (typing) {
            row.addView(field(act, k, "", act.getString(R.string.settings_page_prompt_hint)) { text -> typing = false; run(act, text) }.apply {
                post { requestFocus(); showKeyboard(this) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            row.addView(k.text(said.ifEmpty { "edit " + sectionName(path) } + "▌", if (said.startsWith("!")) k.accent else k.ink).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.START; gravity = Gravity.CENTER_VERTICAL
                contentDescription = act.getString(R.string.settings_page_prompt)
                setOnClickListener { typing = true; HomeEditMode.repaint() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        row.addView(slim(act, k.button("[u]ndo" + if (undo.isEmpty()) "" else " ${undo.size}") { confirming = true; HomeEditMode.repaint() }).apply {
            isEnabled = undo.isNotEmpty(); alpha = if (undo.isEmpty()) .45f else 1f
        })
        // The way out sits with the way back, at the thumb, rather than across the screen in the title.
        row.addView(slim(act, k.button("[d]one", act.getString(R.string.home_edit_done)) { HomeEditMode.exit() }).apply {
            setTextColor(bg)
            background = k.box(null, k.accent)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(act, 4) })
        return row
    }

    /** A prompt-line button only as tall as the line's text, so the buttons sit in the line rather than over it. */
    private fun slim(context: Context, b: TextView) = b.apply {
        minHeight = 0; minimumHeight = 0
        setPadding(dp(context, 6), 0, dp(context, 6), 0)
    }

    /** The section a word names: a path, a section's name, or a tab. */
    fun find(word: String): String? {
        val want = word.trim().trim('/').removePrefix("~/").lowercase()
        if (want.isEmpty()) return null
        return SettingsMap.Tab.entries.flatMap { SettingsMap.sections(it) }.firstOrNull { it == want || sectionName(it) == want }
            ?: SettingsMap.Tab.entries.firstOrNull { it.id == want }?.let { firstPath(it) }
    }

    /** Opens the search with [words] typed in. */
    fun search(words: String) { query = words; open = null }

    /** Runs what was typed on the prompt: the page's own commands, so it never leaves the page. */
    fun run(context: Context, line: String) {
        val words = split(line.trim())
        if (words.isEmpty()) { HomeEditMode.repaint(); return }
        val verb = words[0].lowercase()
        val rest = words.drop(1)
        when {
            (verb == "set" || verb == "config") && rest.isNotEmpty() -> {
                val args = if (rest[0] == "-set") rest.drop(1) else rest
                val s = args.firstOrNull()?.let { byName[it] }
                if (s == null) { said = "! " + context.getString(R.string.settings_page_unknown_setting, args.firstOrNull().orEmpty()); HomeEditMode.repaint(); return }
                change(context, mapOf(s to args.drop(1).joinToString(" ")), line.trim())
            }
            verb == "style" && rest.size >= 2 -> {
                val card = StyleCards.find(rest[0], rest.drop(1).joinToString(" "))
                if (card == null) { said = "! " + context.getString(R.string.settings_page_unknown_style, rest.joinToString(" ")); HomeEditMode.repaint(); return }
                applyCard(context, rest[0], card)
            }
            (verb == "cd" || verb == "edit") && rest.isNotEmpty() -> {
                val want = rest[0].trim('/').removePrefix("~/")
                val target = find(want)
                if (target == null) { said = "! " + context.getString(R.string.settings_page_unknown_place, want); HomeEditMode.repaint(); return }
                said = line.trim(); HomeEditMode.go(target)
            }
            verb == "search" || verb.startsWith("/") -> { query = (verb.removePrefix("/") + " " + rest.joinToString(" ")).trim().removePrefix("search").trim(); HomeEditMode.repaint() }
            verb == "undo" -> undoLast(context)
            verb == "done" || verb == "exit" || verb == "q" -> HomeEditMode.exit()
            // Anything that isn't one of the page's commands is looked up instead.
            else -> { query = line.trim(); HomeEditMode.repaint() }
        }
    }

    // ── changes ───────────────────────────────────────────────────────────

    fun change(context: Context, values: Map<XMLPrefsSave, String?>, command: String) {
        if (values.isEmpty()) return
        val before = values.keys.associateWith { LauncherSettings.raw(it) }
        if (apply(context, values)) {
            remember(command) { c -> apply(c, before.mapValues { (s, v) -> v ?: s.defaultValue() }) }
            said = command; changedAt = path
        }
        HomeEditMode.repaintSoon()
    }

    /** A change made outside the settings files (frames), with how to put it back. */
    fun changed(command: String, restore: (Context) -> Unit) {
        remember(command, restore)
        said = command; changedAt = path
        HomeEditMode.repaintSoon()
    }

    private fun remember(command: String, restore: (Context) -> Unit) {
        undo.add(command to restore)
        if (undo.size > 50) undo.removeAt(0)
    }

    /** Saves [values]; status line positions go through their own reordering. Returns false when a value was refused. */
    private fun apply(context: Context, values: Map<XMLPrefsSave, String?>): Boolean {
        val (index, rest) = values.entries.partition { (s, _) -> s is Ui && StatusRowResolver.isStatusIndex(s) }
        try {
            for ((s, v) in index) LauncherSettings.setStatusIndex(context, s as Ui, v)
            if (rest.isNotEmpty()) LauncherSettings.applyChanges(context, rest.associate { it.key to it.value })
        } catch (refused: IllegalArgumentException) {
            said = "! " + (refused.message ?: refused.javaClass.simpleName)
            return false
        }
        // Sizes are baked in when the home is built, and the saved change only restyles it. Formats and clocks
        // already rebuild the home through the change itself: a second rebuild here would only flash it again.
        if (values.keys.any { SettingControls.rebuilds(it) && SettingsRefreshCoordinator.effect(it) != SettingsRefreshCoordinator.Effect.HOME })
            LauncherActivity.instance?.refreshUiInPlace()
        return true
    }

    private fun undoLast(context: Context) {
        val previous = undo.removeLastOrNull() ?: return
        previous.second(context)
        said = "undo"
        HomeEditMode.repaintSoon()
    }

    // ── small pieces ──────────────────────────────────────────────────────

    internal fun dp(context: Context, v: Int) = Tuils.dpToPx(context, v)

    /** Reverse video: the accent behind, the background colour in front. */
    internal fun <T : TextView> reverse(view: T, on: Boolean, k: HomeEditPopup.Kit): T = view.apply {
        if (on) background = k.box(null, k.accent)
    }

    internal fun note(context: Context, k: HomeEditPopup.Kit, s: String) = k.text(s, k.dim).apply { setPadding(0, dp(context, 6), 0, dp(context, 4)) }

    internal fun swatch(context: Context, k: HomeEditPopup.Kit, colour: Int, on: Boolean, onTap: () -> Unit) = View(context).apply {
        val size = dp(context, SWATCH_SIZE_DP)
        layoutParams = LinearLayout.LayoutParams(size, size)
        minimumWidth = size; minimumHeight = size
        val face = k.swatch(colour, on, size)
        // A see-through colour over a checkerboard, so 50% black and clear do not look alike.
        background = if (colour ushr 24 == 0xFF) face else android.graphics.drawable.LayerDrawable(arrayOf(checker(context, k), face))
        // The checkerboard is square; clip it to the swatch's rounded corners.
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, kotlin.math.min(k.corner, size / 4f))
        }
        clipToOutline = true
        contentDescription = hex(colour)
        setOnClickListener { onTap() }
    }

    private fun hex(c: Int) = String.format("#%08X", c)

    private fun checker(context: Context, k: HomeEditPopup.Kit): android.graphics.drawable.Drawable {
        val cell = dp(context, 5)
        val bmp = android.graphics.Bitmap.createBitmap(cell * 2, cell * 2, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp); val p = android.graphics.Paint()
        p.color = 0xFFBDBDBD.toInt(); c.drawRect(0f, 0f, cell * 2f, cell * 2f, p)
        p.color = 0xFF6E6E6E.toInt(); c.drawRect(0f, 0f, cell.toFloat(), cell.toFloat(), p); c.drawRect(cell.toFloat(), cell.toFloat(), cell * 2f, cell * 2f, p)
        return android.graphics.drawable.BitmapDrawable(context.resources, bmp).apply {
            setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
        }
    }

    /** Settings that paint behind something (a pane, a line, a scrim), as against text and icons. */
    private fun isFill(name: String) = name.contains("background") || name.contains("scrim") || name.contains("overlay")

    /** For a background: the look's own backgrounds as they are (see-through included), then its colours, then plain ones. */
    private fun fills(k: HomeEditPopup.Kit, own: XMLPrefsSave): List<Int> {
        val backs = listOf(Theme.background_color, Theme.output_background_color, Theme.input_background_color,
            Theme.unified_status_background_color, Theme.time_status_background_color, Theme.suggestions_background_color,
            Theme.toolbar_background_color, Theme.module_panel_background_color, Theme.terminal_window_background_color)
        val plain = listOf(0xFF000000, 0xCC000000, 0x80000000, 0x00000000).map { it.toInt() }
        // Not the setting's own value: the swatches would move as it changes.
        return (backs.filter { it != own }.map { k.appearance.color(it) } + palette(k)).plus(plain).distinct().take(28)
    }

    /** How see-through a background is: the colour kept, its alpha stepped. */
    private fun opacity(act: Activity, k: HomeEditPopup.Kit, bg: Int, s: XMLPrefsSave, current: Int): View {
        val row = k.line(k.text(act.getString(R.string.settings_page_opacity), k.dim))
        val alpha = (current ushr 24) * 100 / 255
        for (pct in listOf(100, 80, 60, 40, 0)) {
            val c = (current and 0x00FFFFFF) or ((pct * 255 / 100) shl 24)
            val on = kotlin.math.abs(alpha - pct) <= 2
            row.addView(reverse(k.text(" $pct ", if (on) bg else k.ink, bold = on), on, k).apply {
                contentDescription = act.getString(R.string.settings_page_opacity_value, pct)
                setOnClickListener { change(act, mapOf(s to hex(c)), "set ${s.label()} ${hex(c)}") }
            })
        }
        return row
    }

    /** The look's own colours first, then a few plain ones. */
    private fun palette(k: HomeEditPopup.Kit): List<Int> {
        val roles = listOf(Theme.output_text_color, Theme.accent_color, Theme.time_text_color, Theme.link_text_color,
            Theme.battery_text_high, Theme.battery_text_medium, Theme.battery_text_low, Theme.notes_text_color,
            Theme.network_info_text_color, Theme.terminal_border_color, Theme.input_text_color, Theme.weather_text_color,
            Theme.muted_text_color, Theme.success_text_color, Theme.warning_text_color, Theme.error_text_color)
        val plain = listOf(0xFFFFFFFF, 0xFFBDBDBD, 0xFF6E6E6E, 0xFF000000, 0x00000000).map { it.toInt() }
        return (roles.map { k.appearance.color(it) or (0xFF shl 24) } + plain).distinct().take(22)
    }

    /** A one-line text field in the page's look; Enter or Done hands the text to [onDone]. */
    internal fun field(context: Context, k: HomeEditPopup.Kit, text: String, hint: String, onDone: (String) -> Unit): EditText = EditText(context).apply {
        setText(text); this.hint = hint
        setTextColor(k.ink); setHintTextColor(k.dim); typeface = k.font
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_DONE
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        background = k.box()
        val pad = dp(context, 8); setPadding(pad, pad / 2, pad, pad / 2)
        setOnEditorActionListener { v, action, event ->
            if (action == EditorInfo.IME_ACTION_DONE || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event == null || event.action == KeyEvent.ACTION_DOWN) { hideKeyboard(v); onDone(v.text.toString()) }
                true
            } else false
        }
    }

    private fun showKeyboard(v: View) {
        (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(v, 0)
    }

    private fun hideKeyboard(v: View) {
        (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /** Quotes a value for the prompt when it has spaces or is empty. */
    fun quote(v: String) = if (v.isEmpty() || v.any { it.isWhitespace() || it == '"' }) "\"" + v.replace("\"", "\\\"") + "\"" else v

    /** Splits a typed line into words, keeping "quoted parts" together. */
    internal fun split(line: String): List<String> {
        val out = ArrayList<String>()
        val word = StringBuilder()
        var quoted = false
        var i = 0
        var started = false
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && quoted && i + 1 < line.length -> { word.append(line[i + 1]); i++ }
                c == '"' -> { quoted = !quoted; started = true }
                c.isWhitespace() && !quoted -> { if (started) { out += word.toString(); word.clear(); started = false } }
                else -> { word.append(c); started = true }
            }
            i++
        }
        if (started) out += word.toString()
        return out
    }

    /** Wraps its children onto as many lines as they need. */
    internal class FlowLayout(context: Context, private val gap: Int) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec).let { if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else it }
            var x = 0; var y = 0; var line = 0; var widest = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                if (c.visibility == GONE) continue
                measureChild(c, MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                if (x > 0 && x + c.measuredWidth > width) { x = 0; y += line + gap; line = 0 }
                x += c.measuredWidth + gap
                widest = maxOf(widest, x - gap)
                line = maxOf(line, c.measuredHeight)
            }
            val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else widest
            setMeasuredDimension(w, y + line + paddingTop + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            var x = 0; var y = paddingTop; var line = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                if (c.visibility == GONE) continue
                if (x > 0 && x + c.measuredWidth > width) { x = 0; y += line + gap; line = 0 }
                c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
                x += c.measuredWidth + gap
                line = maxOf(line, c.measuredHeight)
            }
        }

        init { setPadding(0, gap / 2, 0, gap / 2) }
    }
}
