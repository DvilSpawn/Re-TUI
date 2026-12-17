package ohi.andre.consolelauncher.managers.modes

import android.graphics.Typeface
import android.util.DisplayMetrics
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.termux.TerminalHomeView
import ohi.andre.consolelauncher.managers.settings.ThemeColorResolver
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.tuils.onWindowLayout
import ohi.andre.consolelauncher.tuils.Tuils

/** Terminal mode: a live terminal as the home, with the search bar layout opening over it on demand. */
internal class TerminalHomeMode(private val host: HomeModeHost) : HomeMode {
    private var home: TerminalHomeView? = null
    private var fetch: TerminalFetchView? = null
    private var searchOpen = false

    override val usesSearchLayout get() = true
    override val managesOwnKeyboard get() = true
    override val showsTerminalTabs get() = true
    override val viewsBehindModules: List<View> get() = listOfNotNull(home)

    override fun install() {
        if (home != null) return
        val tray = host.tray ?: return
        val parent = tray.parent as? FrameLayout ?: return
        val home = TerminalHomeView(host.context)
        this.home = home
        home.doubleTap = host.doubleTap
        parent.addView(home, parent.indexOfChild(tray), FrameLayout.LayoutParams(-1, -1))
        // The pane opens with the launcher's own fetch; the sessions follow below it.
        val fetch = TerminalFetchView(host.context, apps = { runCatching { host.pack.appsManager.shownApps().size }.getOrDefault(0) }, now = ::nowLines)
        this.fetch = fetch
        home.setHeader(fetch)
        // Widgets are Mono's panels, reading the same data; text a panel offers goes on the search line.
        home.setPanels(host.panelSource(run = { command -> host.executeSearchCommand(command) }, settingsPath = "home/terminal")) { text ->
            host.root?.findViewById<android.widget.EditText>(R.id.input_view)?.let { input ->
                input.setText(text); input.setSelection(input.text.length); host.activateInput()
            }
        }
        // The bar's height can change (a second line of input, the tab row hiding); the pane's clearance follows it.
        tray.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) host.applyDisplayMargins()
        }
        // Shared layout code (theme redraws, the home snapshot, suggestion refreshes) can show the results area again;
        // in Terminal mode it only belongs on screen while searching and showing something (the list is invisible while
        // the bar is idle, e.g. after the keyboard went down), or the pane keeps its room blank.
        host.root?.findViewById<View>(R.id.search_mode_results_scroll)?.let { results ->
            results.onWindowLayout {
                val wanted = if (resultsShown()) View.VISIBLE else View.GONE
                if (results.visibility != wanted) results.visibility = wanted
            }
        }
        host.root?.findViewById<View>(R.id.terminal_home_add_tab)?.setOnClickListener {
            setSearchOpen(false); home.showAdd()
        }
        host.root?.findViewById<View>(R.id.terminal_home_settings_tab)?.setOnClickListener {
            // Like mono's soft key: the settings page, opened on this mode's section.
            setSearchOpen(false)
            ohi.andre.consolelauncher.presentation.HomeEditMode.openSettingsFrom(host.context, "home/terminal")
        }
        host.inputBar?.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) host.applyDisplayMargins()
        }
        val inputContainer = host.inputBar as? LinearLayout
        if (inputContainer != null) {
            val keys = LayoutInflater.from(host.context).inflate(R.layout.termux_special_keys, inputContainer, false)
            keys.visibility = View.GONE
            (keys.layoutParams as LinearLayout.LayoutParams).topMargin = Tuils.dpToPx(host.context, 2)
            val inputGroup = inputContainer.findViewById<View>(R.id.input_group)
            inputContainer.addView(keys, inputContainer.indexOfChild(inputGroup) + 1)
            home.bindSpecialKeys(keys)
            home.onTerminalFocusChanged = { focused ->
                val terminalFocused = focused && !searchOpen
                inputGroup.visibility = if (terminalFocused) View.GONE else View.VISIBLE
                inputContainer.findViewById<View>(R.id.search_mode_tabs)?.visibility = if (terminalFocused) View.GONE else View.VISIBLE
                keys.visibility = if (terminalFocused && host.keyboardUp) View.VISIBLE else View.GONE
                host.applyDisplayMargins()
            }
        }
        setSearchOpen(false)
        host.applyDisplayMargins()
        home.resume()
    }

    private fun resultsShown() = searchOpen &&
        host.root?.findViewById<View>(R.id.search_mode_results_group)?.visibility == View.VISIBLE

    private fun setSearchOpen(show: Boolean) {
        if (!show) host.closeSearchModules()
        searchOpen = show
        home?.releaseInput()
        host.configureSearchLayout(closeDrawers = true)
        home?.importantForAccessibility = if (show) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        if (show) { host.activateInput(); host.refreshSuggestions() } else host.dropKeyboard()
    }

    override fun onStart() = setSearchOpen(false)

    /**
     * Search can close and the keyboard go away while another app is in front, when the pane does not lay out; it then
     * came back still keeping the results' and keyboard's room blank. Work the room out again once it has laid out.
     */
    private fun settleMargins() {
        val view = home ?: return
        view.post { host.applyDisplayMargins() }
    }

    override fun handleBack(): Boolean {
        if (searchOpen) setSearchOpen(false) else home?.releaseInput()
        return true
    }

    /** The search bar was touched or typed in, so the terminal gives way to search. */
    override fun onInputEngaged() {
        if (!searchOpen) setSearchOpen(true)
    }

    // The module opens in the results layer, so the search overlay has to be up for it.
    override fun beforeModuleOpens() = onInputEngaged()

    override fun onKeyboardChanged(visible: Boolean) {
        home?.updateKeyboardVisibility(visible)
    }

    override fun layoutSearchTray(tray: View) {
        tray.visibility = View.VISIBLE
        // The results sit above the bar at their own height, so the tray only grows by what they need.
        host.root?.findViewById<View>(R.id.search_mode_results_scroll)?.let { results ->
            results.visibility = if (resultsShown()) View.VISIBLE else View.GONE
            (results.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                if (params.height != ViewGroup.LayoutParams.WRAP_CONTENT || params.weight != 0f) {
                    params.height = ViewGroup.LayoutParams.WRAP_CONTENT; params.weight = 0f
                    results.layoutParams = params
                }
            }
        }
        (tray.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
            if (params.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                tray.layoutParams = params
            }
        }
    }

    private fun styleCommandLine() {
        val root = host.root ?: return
        root.findViewById<TextView>(R.id.input_view)?.typeface = Typeface.MONOSPACE
        root.findViewById<TextView>(R.id.search_mode_clock_tab)?.typeface = Typeface.MONOSPACE
        val prefix = root.findViewById<TextView>(R.id.prefix_view) ?: return
        prefix.typeface = Typeface.MONOSPACE
        prefix.background = null
        prefix.setTextColor(ThemeColorResolver.color(Theme.terminal_pill_color))
        prefix.gravity = android.view.Gravity.CENTER_VERTICAL
        (prefix.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            val gap = Tuils.dpToPx(host.context, 6)
            if (it.marginEnd < gap) {
                it.marginEnd = gap
                prefix.layoutParams = it
            }
        }
    }

    override fun finishSearchLayout() {
        styleCommandLine()
        val terminalFocused = !searchOpen && host.keyboardUp && home?.hasTerminalFocus == true
        host.root?.findViewById<View>(R.id.search_mode_tabs)?.visibility = if (terminalFocused) View.GONE else View.VISIBLE
        host.root?.findViewById<View>(R.id.input_group)?.visibility = if (terminalFocused) View.GONE else View.VISIBLE
    }

    override fun onDisplayMargins(topMm: IntArray, bottomMm: IntArray, metrics: DisplayMetrics?, imeOffset: Int, searchInset: Int, systemTop: Int) {
        // The pane gives up room for the bar and its tab row only: search results float over the pane rather than
        // pushing it up, so it stays still while they open, change and close.
        val tray = host.tray
        val bar = host.root?.findViewById<View>(R.id.persistent_input_container)
        val bottomChrome = if (tray != null && bar != null && bar.parent === tray) (tray.height - bar.top).coerceAtLeast(0)
            else tray?.height ?: host.inputBar?.height ?: 0
        val bottomClearance = bottomChrome + searchInset + Tuils.mmToPx(metrics, bottomMm[3])
        home?.setSearchBarClearance(bottomClearance, bottomChrome, push = false)
        host.applySectionMargins(home, topMm, metrics, imeOffset, systemTop)
    }

    override fun onAppearanceChanged() {
        home?.refreshAppearance()
        fetch?.refresh()
        styleCommandLine()
        // A theme change redraws the home through the shared search layout, which opens the results area full height;
        // put Terminal's tray back (results only while searching) so the pane does not keep that room blank.
        host.tray?.let(::layoutSearchTray)
    }

    override fun onAppsChanged() {
        fetch?.refreshApps()
    }

    override fun onDataChanged() {
        fetch?.let { view -> host.onMain { view.refreshLive() } }
        home?.let { view -> host.onMain { view.refreshWidgets() } }
    }

    /** The live lines under the fetch: the time and date, the weather, what's playing, the next alarm. */
    private fun nowLines(): List<Pair<String, String>> {
        val context = host.context
        val now = java.util.Date()
        val twentyFour = android.text.format.DateFormat.is24HourFormat(context)
        val lines = ArrayList<Pair<String, String>>()
        // One row, labelled like the fetch details, so the time reads in the value colour with the date.
        lines += context.getString(R.string.term_now_time) to
            java.text.SimpleDateFormat(if (twentyFour) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(now) + " · " +
            java.text.SimpleDateFormat("EEE d MMM yyyy", java.util.Locale.getDefault()).format(now)
        val weather = listOfNotNull(host.weatherDetails?.trim()?.takeIf { it.isNotEmpty() },
            host.weatherCondition?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" · ")
        if (weather.isNotEmpty()) lines += (host.weatherSymbol?.takeIf { it.isNotBlank() } ?: "~") to weather
        host.music?.let { music -> lines += (if (music.playing) "▶" else "❚❚") to listOfNotNull(music.title, music.artist).joinToString(" · ") }
        runCatching { (context.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager).nextAlarmClock?.triggerTime }
            .getOrNull()?.let { at ->
                lines += context.getString(R.string.term_now_alarm) to
                    java.text.SimpleDateFormat(if (twentyFour) "EEE HH:mm" else "EEE h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at))
            }
        return lines
    }

    override fun onPause() {
        home?.pause()
    }

    override fun onResume() {
        fetch?.refresh()
        home?.resume()
        // Coming back to Home starts with the search closed and the bar empty, as in Mono (onStart is not called).
        host.root?.findViewById<android.widget.EditText>(R.id.input_view)?.text?.clear()
        setSearchOpen(false)
        settleMargins()
    }

    override fun dispose() {
        home?.dispose()
        home = null
    }
}
