package ohi.andre.consolelauncher.managers.modes

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.terminal.TerminalManager
import ohi.andre.consolelauncher.managers.apps.AppsManager
import ohi.andre.consolelauncher.managers.suggestions.SuggestionTextWatcher
import ohi.andre.consolelauncher.managers.suggestions.SuggestionsManager
import ohi.andre.consolelauncher.mono.MonoHomeView
import ohi.andre.consolelauncher.tuils.interfaces.CommandExecuter
import ohi.andre.consolelauncher.tuils.interfaces.OnTextChanged

/** Mono mode: its own two-colour home over the (themed) classic layout, which stays underneath for drawers. */
internal class MonoHomeMode(private val host: HomeModeHost) : HomeMode {
    private var mono: MonoHomeView? = null
    private var suggestions: SuggestionsManager? = null
    /** Set while a panel runs a command, so it does not open the output panel. */
    private var quiet = false

    override val managesOwnKeyboard get() = true

    override fun install() {
        val root = host.root ?: return
        val view = mono ?: MonoHomeView(host.context, source()).also { mono = it; it.doubleTap = host.doubleTap; wireSearch(it) }
        if (view.parent == null) root.addView(view, FrameLayout.LayoutParams(-1, -1))
        view.bringToFront()
        coverClassic(root, true)
        view.start()
        host.hideKeyboard()
    }

    override fun onStart() {
        host.root?.let { coverClassic(it, true) }
        mono?.closeInput()
        mono?.start()
        host.hideKeyboard()
    }

    // The home owns its panels' lives: they run only while it is in front.
    // Covering again too: closing the focus overlay shows the classic content it had hidden.
    override fun onResume() { host.root?.let { coverClassic(it, true) }; mono?.start(); mono?.placePending() }
    override fun onPause() { mono?.stop() }
    override fun dispose() { mono?.stop(); host.root?.let { coverClassic(it, false) } }

    /**
     * The classic home's own content sits under Mono, wholly covered: hidden, it is no longer drawn with every
     * frame (its status lines, the terminal pager and their frames came to about 600 views). The drawers and
     * overlays are left as they are.
     */
    private fun coverClassic(root: android.view.View, covered: Boolean) {
        for (id in intArrayOf(R.id.main_container, R.id.terminal_tray_container)) {
            root.findViewById<View?>(id)?.visibility = if (covered) View.INVISIBLE else View.VISIBLE
        }
    }

    override fun handleBack(): Boolean {
        val view = mono ?: return false
        view.back()
        return true
    }

    // Mono answers in its own output panel; nothing underneath needs to show.
    override fun beforeSearchCommand(command: String) {
        if (!quiet) mono?.echo(command)
    }

    override fun afterSearchCommand() {
        val view = mono ?: return
        host.hideKeyboard()
        view.postDelayed({ host.hideKeyboard() }, 400L)
    }

    override fun onOutput(text: CharSequence?) {
        mono?.let { view -> host.onMain { view.output(text) } }
    }

    override fun onDataChanged() {
        mono?.let { view -> host.onMain { view.dataChanged() } }
    }

    private fun source() = host.panelSource(
        run = { command -> quiet = true; try { host.executeSearchCommand(command) } finally { quiet = false } },
        settingsPath = "home/mono")

    /**
     * The mono input line runs on the same terminal and suggestion engine as the floating search: typing fills
     * the results above it, Enter or a result runs, and the answer lands in the session.
     */
    private fun wireSearch(mono: MonoHomeView) {
        // TerminalManager expects its output inside a ScrollView; mono shows answers in its session instead.
        val output = TextView(host.context)
        ScrollView(host.context).addView(output)
        // The suggestion engine also expects its chip row inside a LinearLayout inside a HorizontalScrollView.
        val chips = LinearLayout(host.context)
        android.widget.HorizontalScrollView(host.context).addView(LinearLayout(host.context).apply { addView(chips) })
        val run = CommandExecuter { command, obj ->
            host.onMain {
                if (obj is AppsManager.LaunchInfo) host.executeResolved(command, obj)
                else if (!command.isNullOrBlank()) host.executeSearchCommand(command)
                // The terminal takes the input back right after running; close it once it has.
                mono.closeInput()
                mono.post { mono.closeInput() }
            }
        }
        val terminal = TerminalManager(output, mono.input, mono.prefix, mono.submit, null, null, null, null, host.context, host.pack, run)
        terminal.setPlainWordsSearch(true)
        suggestions = SuggestionsManager(chips, host.pack, terminal, mono.results, true).also { manager ->
            mono.input.addTextChangedListener(SuggestionTextWatcher(manager,
                OnTextChanged { _, _ -> }))
            manager.setSearchInputActive(true)
            manager.requestSuggestion("")
        }
        // The prompt follows input_prefix; left at its default, Mono shows it as a shell's: ~ $.
        val prompt = ohi.andre.consolelauncher.managers.xml.XMLPrefsManager.get(ohi.andre.consolelauncher.managers.xml.options.Ui.input_prefix)
        mono.prefix.text = if (prompt == ohi.andre.consolelauncher.managers.xml.options.Ui.input_prefix.defaultValue()) "~ $" else prompt
        suggestions?.let { manager ->
            mono.noInputHidesEmpty = manager.hidesWhenEmpty
            mono.noInput = { manager.noInputResults().map { result -> result.title to { manager.open(result) } } }
            mono.refreshNoInput()
        }
        mono.styleInput()
    }
}
