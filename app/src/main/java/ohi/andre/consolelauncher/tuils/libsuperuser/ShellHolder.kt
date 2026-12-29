package ohi.andre.consolelauncher.tuils.libsuperuser

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern
import ohi.andre.consolelauncher.managers.terminal.TerminalManager
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.tuils.CommandRun
import ohi.andre.consolelauncher.tuils.Tuils

/** One home's shell. Two homes can overlap for a moment, so each uses and closes only its own. */
class ShellHolder(private val context: Context) {
    private val p: Pattern = Pattern.compile("^\\n")

    private var shell: Shell.Interactive? = null
    private var closed = false
    /** The typed command [shell] is at: it takes them one by one, so what it prints is that one's. */
    private var at = AtomicLong()
    private val main = Handler(Looper.getMainLooper())
    private val lines = GatheredLines({ main.post(it) }) { run, text, several ->
        CommandRun.within(run) {
            Tuils.sendOutput(context, text, if (several) TerminalManager.CATEGORY_OUTPUT_LINES else TerminalManager.CATEGORY_OUTPUT)
        }
    }

    /** Starts a shell in place of the one there was; a home that is gone gets none. */
    @Synchronized
    fun build() {
        shell?.kill()
        if (closed) return
        val at = AtomicLong(CommandRun.current)
        this.at = at
        val print = StreamGobbler.OnLineListener { line -> lines.add(at.get(), p.matcher(line).replaceAll(Tuils.EMPTYSTRING)) }
        val interactive = Shell.Builder()
            // ctrlc builds one on a thread of its own: its lines come to the main thread too.
            .setHandler(main)
            .setOnSTDOUTLineListener(print)
            .setOnSTDERRLineListener(print)
            .open()

        interactive.addCommand("cd " + XMLPrefsManager.get(File::class.java, Behavior.home_path))
        shell = interactive
    }

    @Synchronized
    fun run(command: String, code: Int = 0, result: Shell.OnCommandResultListener? = null) {
        val run = CommandRun.current
        val at = at
        // Does nothing but say when this command's turn has come.
        shell?.addCommand(":", 0, Shell.OnCommandResultListener { _, _, _ -> at.set(run) })
        shell?.addCommand(command, code, result?.let { listener ->
            Shell.OnCommandResultListener { c, exit, output -> CommandRun.within(run) { listener.onCommandResult(c, exit, output) } }
        })
    }

    @Synchronized
    fun close() {
        closed = true
        shell?.kill()
    }
}

/**
 * Lines a command prints, shown together when more of them come than the home gets to: the first asks for its turn with
 * [soon], and what has come until then goes out with it. So a slow command still shows line by line, and nothing waits.
 */
internal class GatheredLines(private val soon: (Runnable) -> Unit, private val show: (run: Long, text: String, several: Boolean) -> Unit) {
    private val waiting = ArrayList<String>()
    private var run = 0L

    fun add(run: Long, line: String) {
        // Two commands' lines never go out as one.
        if (run != this.run) showNow()
        this.run = run
        waiting += line
        if (waiting.size == 1) soon(Runnable { showNow() })
    }

    private fun showNow() {
        if (waiting.isEmpty()) return
        val text = waiting.joinToString("\n")
        val several = waiting.size > 1
        waiting.clear()
        show(run, text, several)
    }
}
