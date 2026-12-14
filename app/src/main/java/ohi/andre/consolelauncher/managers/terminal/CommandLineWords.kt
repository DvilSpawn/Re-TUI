package ohi.andre.consolelauncher.managers.terminal

/** Splits a command line into the parts that are drawn in their own colour. */
internal object CommandLineWords {
    enum class Kind { KNOWN, UNKNOWN, QUIET }

    data class Part(val start: Int, val end: Int, val kind: Kind)

    /** What the first words of a line are. [length] is how many characters of it the name takes. */
    data class Name(val known: Boolean, val length: Int)

    /**
     * [names] are the app, alias and group names a line can start with, in any case; [isCommand] says whether a word is
     * a command. A name still being typed is neither known nor unknown.
     */
    fun name(line: String, names: Sequence<String>, isCommand: (String) -> Boolean): Name? {
        val text = line.trimStart()
        val word = text.substringBefore(' ')
        if (word.isEmpty()) return null
        val typed = text.trimEnd()
        var unfinished = false
        var longest = if (isCommand(word)) word.length else 0
        for (name in names) {
            if (name.length > longest && typed.startsWith(name, ignoreCase = true) &&
                (typed.length == name.length || typed[name.length] == ' ')) longest = name.length
            else if (name.startsWith(typed, ignoreCase = true)) unfinished = true
        }
        if (longest > 0) return Name(true, longest)
        return if (unfinished || text.length == word.length) null else Name(false, word.length)
    }

    fun parts(line: String, name: Name?): List<Part> {
        val parts = ArrayList<Part>()
        val begin = line.indexOfFirst { it != ' ' }
        if (begin < 0) return parts
        var i = begin + (name?.length ?: line.substring(begin).substringBefore(' ').length)
        if (name != null) parts.add(Part(begin, i, if (name.known) Kind.KNOWN else Kind.UNKNOWN))
        while (i < line.length) {
            val c = line[i]
            if (c == ' ') { i++; continue }
            val start = i
            val close = if (c == '"' || c == '\'') line.indexOf(c, i + 1) else -1
            i = if (close > 0) close + 1 else line.indexOf(' ', i).let { if (it < 0) line.length else it }
            if (close > 0 || c == '-' && i - start > 1) parts.add(Part(start, i, Kind.QUIET))
        }
        return parts
    }
}
