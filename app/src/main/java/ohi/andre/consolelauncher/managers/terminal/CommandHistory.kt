package ohi.andre.consolelauncher.managers.terminal

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.Executors
import ohi.andre.consolelauncher.tuils.Tuils

/** The commands that were run, oldest first, each one once. */
internal class CommandHistory(private val limit: Int = LIMIT) {
    /** A line that isn't [kept] can be stepped back to, but is neither offered as a completion nor saved. */
    private class Line(val text: String, val kept: Boolean)

    private val lines = ArrayList<Line>()

    fun add(text: String, kept: Boolean) {
        if (text.isBlank()) return
        // Mono and the sidebar's search hand what they run on to the home's command line, which adds it once more.
        val again = lines.lastOrNull()?.takeIf { it.text == text }
        lines.removeAll { it.text == text }
        lines.add(Line(text, kept && again?.kept != false))
        while (lines.size > limit) lines.removeAt(0)
    }

    fun at(position: Int): String? = lines.getOrNull(position)?.text

    /** The nearest line before [position] that starts with [start], or -1. */
    fun before(position: Int, start: String): Int =
        (minOf(position, lines.size) - 1 downTo 0).firstOrNull { matches(it, start) } ?: -1

    /** The nearest line after [position] that starts with [start], or -1. */
    fun after(position: Int, start: String): Int =
        (position + 1 until lines.size).firstOrNull { matches(it, start) } ?: -1

    /** What is left to type of the newest kept line that starts with [typed], or nothing. */
    fun completion(typed: String, offered: (String) -> Boolean = { true }): String {
        if (typed.isBlank()) return ""
        return lines.lastOrNull { it.kept && longer(it.text, typed) && offered(it.text) }?.text?.substring(typed.length).orEmpty()
    }

    fun kept(): List<String> = lines.filter { it.kept }.map { it.text }

    /** Puts [saved] before anything run so far. */
    fun restore(saved: List<String>) {
        val recent = lines.toList()
        lines.clear()
        saved.forEach { add(it, true) }
        recent.forEach { add(it.text, it.kept) }
    }

    fun clear() = lines.clear()

    private fun matches(at: Int, start: String) = start.isEmpty() || longer(lines[at].text, start)

    private fun longer(line: String, start: String) = line.length > start.length && line.startsWith(start, ignoreCase = true)

    companion object {
        const val LIMIT = 200

        /** Commands that carry what someone wrote, or an address with a key in it. */
        private val PRIVATE = setOf("reply", "webhook", "post", "private")

        /**
         * False for a line that must not reach the disk: one typed after a space, one that sends a message, and one
         * that names an app in [hiddenNames].
         */
        fun mayKeep(typed: String, commands: List<String>, hiddenNames: List<String>): Boolean =
            !typed.startsWith(' ') &&
                commands.none { it.trim().substringBefore(' ').lowercase() in PRIVATE } &&
                !names(typed, hiddenNames)

        /** True when [line] holds the name of one of [apps] as words of its own; a name also runs with its spaces left out. */
        fun names(line: String, apps: List<String>): Boolean =
            apps.any { holds(line, it.trim()) || holds(line, it.filterNot(Char::isWhitespace)) }

        private fun holds(line: String, name: String): Boolean {
            if (name.isEmpty()) return false
            var at = line.indexOf(name, ignoreCase = true)
            while (at >= 0) {
                val end = at + name.length
                if (line.getOrNull(at - 1)?.isLetterOrDigit() != true && line.getOrNull(end)?.isLetterOrDigit() != true) return true
                at = line.indexOf(name, at + 1, ignoreCase = true)
            }
            return false
        }
    }
}

/** The one history every home shares, so it outlives a mode change. Main thread only, apart from the file. */
internal object CommandHistoryStore {
    val history = CommandHistory()
    private val disk = Executors.newSingleThreadExecutor()
    private var loaded = false
    private var saving = false

    /** Not in the files a backup or a shared preset takes. */
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "command_history"))

    /** Follows the setting: the saved lines come back with it on, and leave the disk with it off. */
    fun open(context: Context, save: Boolean) {
        saving = save
        val file = file(context)
        if (!save) {
            loaded = false
            disk.execute { file.delete() }
        } else if (!loaded) {
            loaded = true
            if (file.baseFile.exists()) {
                try {
                    history.restore(String(file.readFully()).lines())
                } catch (e: java.io.IOException) {
                    Tuils.log(e)
                }
            }
        }
    }

    fun add(context: Context, line: String, kept: Boolean) {
        history.add(line, kept)
        if (saving && kept) write(context)
    }

    /** Callable from a command's own thread. */
    fun clear(context: Context) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            history.clear()
            disk.execute { file(app).delete() }
        }
    }

    private fun write(context: Context) {
        val text = history.kept().joinToString("\n").toByteArray()
        val file = file(context)
        disk.execute {
            var out: java.io.FileOutputStream? = null
            try {
                out = file.startWrite()
                out.write(text)
                file.finishWrite(out)
            } catch (e: java.io.IOException) {
                file.failWrite(out)
                Tuils.log(e)
            }
        }
    }
}
