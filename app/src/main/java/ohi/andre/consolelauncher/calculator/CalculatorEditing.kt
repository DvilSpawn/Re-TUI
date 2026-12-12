package ohi.andre.consolelauncher.calculator

object CalculatorEditing {
    data class Edit(val text: String, val cursor: Int)
    fun insert(text: String, start: Int, end: Int, token: String): Edit {
        val a = minOf(start, end).coerceIn(0, text.length)
        val b = maxOf(start, end).coerceIn(a, text.length)
        return Edit(text.replaceRange(a, b, token), a + token.length)
    }
    fun backspace(text: String, start: Int, end: Int): Edit {
        val a = minOf(start, end).coerceIn(0, text.length)
        val b = maxOf(start, end).coerceIn(a, text.length)
        return insert(text, if (a == b && a > 0) text.offsetByCodePoints(a, -1) else a, b, "")
    }
    fun wrap(text: String, start: Int, end: Int, prefix: String, suffix: String): Edit {
        val a = minOf(start, end).coerceIn(0, text.length)
        val b = maxOf(start, end).coerceIn(a, text.length)
        val edit = insert(text, a, b, prefix + text.substring(a, b) + suffix)
        return edit.copy(cursor = if (a == b) a + prefix.length else edit.cursor)
    }
}
