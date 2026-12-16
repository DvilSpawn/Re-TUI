package ohi.andre.consolelauncher.tuils

/**
 * Text as block art, from Re:TUI's own 5×7 pixel letters: solid `██` blocks, compact half blocks (two pixel rows to a
 * line) or blocks with a light shade shadow. Lower case draws as upper case; anything without a letter draws as `?`.
 */
object BlockLetters {
    const val BLOCKS = "blocks"
    const val HALF = "half blocks"
    const val SHADE = "shade"
    val STYLES = listOf(BLOCKS, HALF, SHADE)

    private const val ROWS = 7

    private val GLYPHS: Map<Char, List<String>> = mapOf(
        'A' to "01110 10001 10001 11111 10001 10001 10001", 'B' to "11110 10001 10001 11110 10001 10001 11110",
        'C' to "01110 10001 10000 10000 10000 10001 01110", 'D' to "11110 10001 10001 10001 10001 10001 11110",
        'E' to "11111 10000 10000 11110 10000 10000 11111", 'F' to "11111 10000 10000 11110 10000 10000 10000",
        'G' to "01110 10001 10000 10111 10001 10001 01111", 'H' to "10001 10001 10001 11111 10001 10001 10001",
        'I' to "111 010 010 010 010 010 111", 'J' to "00111 00010 00010 00010 00010 10010 01100",
        'K' to "10001 10010 10100 11000 10100 10010 10001", 'L' to "10000 10000 10000 10000 10000 10000 11111",
        'M' to "10001 11011 10101 10101 10001 10001 10001", 'N' to "10001 10001 11001 10101 10011 10001 10001",
        'O' to "01110 10001 10001 10001 10001 10001 01110", 'P' to "11110 10001 10001 11110 10000 10000 10000",
        'Q' to "01110 10001 10001 10001 10101 10010 01101", 'R' to "11110 10001 10001 11110 10100 10010 10001",
        'S' to "01111 10000 10000 01110 00001 00001 11110", 'T' to "11111 00100 00100 00100 00100 00100 00100",
        'U' to "10001 10001 10001 10001 10001 10001 01110", 'V' to "10001 10001 10001 10001 10001 01010 00100",
        'W' to "10001 10001 10001 10101 10101 10101 01010", 'X' to "10001 10001 01010 00100 01010 10001 10001",
        'Y' to "10001 10001 01010 00100 00100 00100 00100", 'Z' to "11111 00001 00010 00100 01000 10000 11111",
        '0' to "01110 10001 10011 10101 11001 10001 01110", '1' to "00100 01100 00100 00100 00100 00100 01110",
        '2' to "01110 10001 00001 00010 00100 01000 11111", '3' to "11111 00010 00100 00010 00001 10001 01110",
        '4' to "00010 00110 01010 10010 11111 00010 00010", '5' to "11111 10000 11110 00001 00001 10001 01110",
        '6' to "00110 01000 10000 11110 10001 10001 01110", '7' to "11111 00001 00010 00100 01000 01000 01000",
        '8' to "01110 10001 10001 01110 10001 10001 01110", '9' to "01110 10001 10001 01111 00001 00010 01100",
        ' ' to "000 000 000 000 000 000 000", '.' to "0 0 0 0 0 0 1", ',' to "00 00 00 00 00 01 10",
        ':' to "0 0 1 0 0 1 0", ';' to "00 00 01 00 00 01 10", '!' to "1 1 1 1 1 0 1", '\'' to "1 1 0 0 0 0 0",
        '"' to "101 101 000 000 000 000 000", '-' to "000 000 000 111 000 000 000", '_' to "00000 00000 00000 00000 00000 00000 11111",
        '?' to "01110 10001 00001 00010 00100 00000 00100", '/' to "00001 00001 00010 00100 01000 10000 10000",
        '+' to "00000 00100 00100 11111 00100 00100 00000", '=' to "00000 00000 11111 00000 11111 00000 00000",
        '(' to "001 010 100 100 100 010 001", ')' to "100 010 001 001 001 010 100",
        '#' to "01010 01010 11111 01010 11111 01010 01010", '*' to "00000 10101 01110 11111 01110 10101 00000",
        '&' to "01100 10010 10100 01000 10101 10010 01101", '@' to "01110 10001 10111 10101 10111 10000 01111",
        '<' to "0001 0010 0100 1000 0100 0010 0001", '>' to "1000 0100 0010 0001 0010 0100 1000",
        '%' to "11001 11001 00010 00100 01000 10011 10011", '$' to "00100 01111 10100 01110 00101 11110 00100",
        '[' to "111 100 100 100 100 100 111", ']' to "111 001 001 001 001 001 111", '|' to "1 1 1 1 1 1 1"
    ).mapValues { (_, rows) -> rows.split(' ') }

    /** The text's pixels, one row per letter row, with a blank column between letters. */
    internal fun pixels(text: String): List<BooleanArray> {
        val glyphs = text.uppercase().map { GLYPHS[it] ?: GLYPHS.getValue('?') }
        val width = (glyphs.sumOf { it[0].length + 1 } - 1).coerceAtLeast(0)
        return List(ROWS) { row ->
            BooleanArray(width).also { line ->
                var x = 0
                for (glyph in glyphs) {
                    glyph[row].forEachIndexed { i, c -> if (c == '1') line[x + i] = true }
                    x += glyph[0].length + 1
                }
            }
        }
    }

    fun render(text: String, style: String): String {
        val words = text.trim()
        if (words.isEmpty()) return ""
        val px = pixels(words)
        val width = px[0].size
        fun on(r: Int, c: Int) = r in px.indices && c in 0 until width && px[r][c]
        val lines = when (style) {
            HALF -> (0 until ROWS step 2).map { r ->
                buildString { for (c in 0 until width) append(when {
                    on(r, c) && on(r + 1, c) -> '█'; on(r, c) -> '▀'; on(r + 1, c) -> '▄'; else -> ' ' }) }
            }
            SHADE -> (0..ROWS).map { r ->
                buildString { for (c in 0..width) append(when {
                    on(r, c) -> "██"; on(r - 1, c - 1) -> "░░"; else -> "  " }) }
            }
            else -> px.map { row -> buildString { row.forEach { append(if (it) "██" else "  ") } } }
        }
        return lines.joinToString("\n") { it.trimEnd() }
    }
}
