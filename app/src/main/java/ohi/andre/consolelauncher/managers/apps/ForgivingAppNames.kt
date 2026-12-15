package ohi.andre.consolelauncher.managers.apps

import java.util.Locale
import kotlin.math.abs

/**
 * Finds the app a typed name most likely means when it matches no app exactly: "whatsap", "play strore",
 * "maps goo". Adapted from InstalledAppNameMatcher in mcographics' Netrunner-Launcher (MIT), made stricter so a
 * near miss never opens the wrong app:
 * - only app names count, not package names;
 * - each typed word must be the start of a word in the name, or (from four letters, or three when several words
 *   are typed: "pay store") one letter off from one;
 * - an app is chosen only when it matches better than every other app. A tie opens nothing.
 */
internal object ForgivingAppNames {
    fun <T> find(query: String, apps: List<T>, label: (T) -> String?, uses: (T) -> Int = { 0 }): T? {
        val typed = words(query)
        if (typed.isEmpty() || typed.joinToString("").length < 3) return null
        val scored = apps.mapNotNull { app -> score(typed, label(app).orEmpty())?.let { app to it } }.sortedBy { it.second }
        val best = scored.firstOrNull() ?: return null
        val tied = scored.filter { it.second == best.second }
        // Equal matches: the one used far more often wins; otherwise opening one would be a guess.
        if (tied.size == 1) return best.first
        val byUse = tied.sortedByDescending { uses(it.first) }
        return byUse[0].first.takeIf { uses(it) > 0 && uses(it) >= 3 * uses(byUse[1].first).coerceAtLeast(1) }
    }

    /** How well [query] fits app name [name], lower is closer; null when a typed word is in no word of the name. */
    fun score(query: String, name: String): Int? = score(words(query), name)

    private fun score(typed: List<String>, name: String): Int? {
        if (typed.isEmpty()) return null
        val nameWords = (words(name, splitCamelCase = true) + words(name).joinToString("")).distinct()
        // With every word to match, a three-letter slip is safe enough: "pay store" can only be Play Store.
        val slip = if (typed.size > 1) 3 else 4
        var score = 0
        for (word in typed) score += nameWords.mapNotNull { wordScore(word, it, slip) }.minOrNull() ?: return null
        return score
    }

    private fun wordScore(typed: String, word: String, slip: Int): Int? = when {
        word == typed -> 0
        word.startsWith(typed) -> 4
        typed.length >= slip && word.length >= slip && oneEditApart(typed, word) -> 24
        // A slip early in a name typed only partly: "whatap" for WhatsApp.
        typed.length >= slip && word.length > typed.length &&
            (oneEditApart(typed, word.take(typed.length)) || oneEditApart(typed, word.take(typed.length + 1))) -> 28
        else -> null
    }

    /** One letter added, dropped, changed, or two neighbours swapped. */
    internal fun oneEditApart(a: String, b: String): Boolean {
        if (a == b || abs(a.length - b.length) > 1) return false
        if (a.length == b.length) {
            val diff = a.indices.filter { a[it] != b[it] }
            return diff.size == 1 || (diff.size == 2 && diff[1] == diff[0] + 1 && a[diff[0]] == b[diff[1]] && a[diff[1]] == b[diff[0]])
        }
        val (short, long) = if (a.length < b.length) a to b else b to a
        var i = 0
        while (i < short.length && short[i] == long[i]) i++
        return short.substring(i) == long.substring(i + 1)
    }

    private fun words(value: String, splitCamelCase: Boolean = false): List<String> {
        val expanded = if (splitCamelCase) value.replace(Regex("(?<=\\p{Ll})(?=\\p{Lu})"), " ") else value
        return Regex("[\\p{L}\\p{N}]+").findAll(expanded).map { it.value.lowercase(Locale.ROOT) }.toList()
    }
}
