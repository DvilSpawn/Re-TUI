package ohi.andre.consolelauncher.managers.terminal

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.widget.EditText
import ohi.andre.consolelauncher.commands.CommandTuils
import ohi.andre.consolelauncher.commands.main.MainPack
import ohi.andre.consolelauncher.managers.apps.AppsManager
import ohi.andre.consolelauncher.managers.modules.ModulePromptManager
import ohi.andre.consolelauncher.managers.net.WebSearchFallback
import ohi.andre.consolelauncher.managers.settings.ThemeColorResolver
import ohi.andre.consolelauncher.managers.termux.TermuxWorkspaceLauncherManager
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.tuils.OutlineEditText

/**
 * Colours the command line as it is typed and offers the rest of an earlier command after the cursor.
 * The idea comes from the fish shell, by way of Luna-Davis' T-UI fork.
 */
internal class CommandLineAssist(
    private val context: Context,
    private val input: EditText,
    private val pack: MainPack,
    /** False while a command waits for an answer: what is typed then is not a command. */
    private val takesCommands: () -> Boolean
) : TextWatcher {
    /** In a home whose bar searches, plain words are a search, not a mistake. */
    var plainWordsSearch = false

    private val completes = XMLPrefsManager.getBoolean(Behavior.input_completion)
    private val colours = XMLPrefsManager.getBoolean(Behavior.input_colours)
    private val shellWithoutPrefix = !XMLPrefsManager.getBoolean(Behavior.shell_requires_prefix)
    private val separator = XMLPrefsManager.get(Behavior.multiple_cmd_separator).orEmpty()
    private val commands by lazy { pack.commandGroup.commands.mapTo(HashSet()) { it.javaClass.simpleName.lowercase() } }

    private class PartSpan(color: Int) : ForegroundColorSpan(color)

    init {
        CommandHistoryStore.open(context, XMLPrefsManager.getBoolean(Behavior.input_save_history))
        if (completes || colours) input.addTextChangedListener(this)
    }

    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: Editable) {
        val active = s.isNotEmpty() && answersCommands()
        if (colours) colour(s, active)
        if (completes) {
            val hidden = if (active) hiddenNames() else emptyList()
            (input as? OutlineEditText)?.completion =
                if (active) CommandHistoryStore.history.completion(s.toString()) { !CommandHistory.names(it, hidden) } else ""
        }
    }

    /** Takes the offered completion; false when there is none. */
    fun complete(): Boolean = (input as? OutlineEditText)?.acceptCompletion() == true

    fun remember(typed: String) {
        val line = typed.trim()
        CommandHistoryStore.add(context, line, answersCommands() && mayKeep(typed, line))
    }

    private fun answersCommands() = takesCommands() && !ModulePromptManager.isActive(context)

    private fun mayKeep(typed: String, line: String): Boolean {
        val parts = if (separator.isEmpty()) listOf(line) else line.split(separator.toRegex())
        val run = parts + parts.mapNotNull { pack.aliasManager.getAlias(it.trim(), true)[0] }
        if (!CommandHistory.mayKeep(typed, run, hiddenNames())) return false
        // A search or a slip is not worth offering again, and could name an app in a locked Private Space.
        return name(line)?.known == true ||
            shellWithoutPrefix && !(pack.appsManager.hasPrivateSpace() && pack.appsManager.isPrivateSpaceLocked())
    }

    private fun hiddenNames(): List<String> = pack.appsManager.unlistedLabels()

    private fun name(line: String): CommandLineWords.Name? {
        val names = pack.appsManager.shownApps().asSequence().mapNotNull { it.publicLabel } +
            pack.aliasManager.getAliases(true).asSequence().mapNotNull { it?.name } +
            (pack.appsManager.groups as List<AppsManager.Group?>).asSequence().mapNotNull { it?.name() }
        return CommandLineWords.name(line, names.filter { it.isNotEmpty() }) {
            it.replace("-", "").replace("_", "").lowercase() in commands || TermuxWorkspaceLauncherManager.resolve(context, it) != null
        }
    }

    private fun colour(s: Editable, active: Boolean) {
        for (span in s.getSpans(0, s.length, PartSpan::class.java)) s.removeSpan(span)
        if (!active) return
        val line = s.toString()
        val name = name(line)?.takeUnless { !it.known && mayBeMeant(line) }
        for (part in CommandLineWords.parts(line, name)) {
            s.setSpan(PartSpan(when (part.kind) {
                CommandLineWords.Kind.KNOWN -> readable(Theme.accent_color)
                CommandLineWords.Kind.UNKNOWN -> readable(Theme.error_text_color)
                CommandLineWords.Kind.QUIET -> dimmed(input.currentTextColor)
            }), part.start, part.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Words that are no command here can still be a search, or something for Android's shell. */
    private fun mayBeMeant(line: String) =
        plainWordsSearch || shellWithoutPrefix && !WebSearchFallback.looksLikeSearch(line, true)

    private fun readable(role: Theme) = CommandLineWords.readableOr(ThemeColorResolver.color(role), input.currentTextColor,
        ThemeColorResolver.color(Theme.input_background_color))

    private fun dimmed(color: Int) = Color.argb(Color.alpha(color) * 5 / 6, Color.red(color), Color.green(color), Color.blue(color))
}
