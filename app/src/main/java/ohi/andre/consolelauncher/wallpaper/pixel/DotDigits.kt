package ohi.andre.consolelauncher.wallpaper.pixel

/** A 3×5 font: the tiny numbers around the dot, and the letters and marks Lua canvases write with. */
object DotDigits {
    const val WIDTH = 3
    const val HEIGHT = 5
    const val ADVANCE = 4

    private val glyphs: Map<Char, IntArray> = mapOf(
        '0' to "111 101 101 101 111", '1' to "010 110 010 010 111", '2' to "111 001 111 100 111",
        '3' to "111 001 111 001 111", '4' to "101 101 111 001 001", '5' to "111 100 111 001 111",
        '6' to "111 100 111 101 111", '7' to "111 001 010 010 010", '8' to "111 101 111 101 111",
        '9' to "111 101 111 001 111", '°' to "010 101 010 000 000", '-' to "000 000 111 000 000",
        'C' to "111 100 100 100 111", 'F' to "111 100 110 100 100", 'K' to "101 101 110 101 101",
        ' ' to "000 000 000 000 000",
        'A' to "010 101 111 101 101", 'B' to "110 101 110 101 110", 'D' to "110 101 101 101 110",
        'E' to "111 100 110 100 111", 'G' to "011 100 101 101 011", 'H' to "101 101 111 101 101",
        'I' to "111 010 010 010 111", 'J' to "001 001 001 101 010", 'L' to "100 100 100 100 111",
        'M' to "101 111 111 101 101", 'N' to "110 101 101 101 101", 'O' to "010 101 101 101 010",
        'P' to "110 101 110 100 100", 'Q' to "010 101 101 110 011", 'R' to "110 101 110 101 101",
        'S' to "011 100 010 001 110", 'T' to "111 010 010 010 010", 'U' to "101 101 101 101 111",
        'V' to "101 101 101 101 010", 'W' to "101 101 111 111 101", 'X' to "101 101 010 101 101",
        'Y' to "101 101 010 010 010", 'Z' to "111 001 010 100 111",
        ':' to "000 010 000 010 000", '.' to "000 000 000 000 010", ',' to "000 000 000 010 100",
        '/' to "001 001 010 100 100", '%' to "101 001 010 100 101", '!' to "010 010 010 000 010",
        '?' to "110 001 010 000 010", '+' to "000 010 111 010 000", '(' to "001 010 010 010 001",
        ')' to "100 010 010 010 100", '\'' to "010 010 000 000 000", '_' to "000 000 000 000 111",
        '=' to "000 111 000 111 000", '<' to "001 010 100 010 001", '>' to "100 010 001 010 100",
        '#' to "101 111 101 111 101", '*' to "101 010 101 000 000",
        '[' to "110 100 100 100 110", ']' to "011 001 001 001 011", '@' to "010 101 111 100 011",
        '~' to "000 001 111 100 000", '$' to "011 110 010 011 110", '&' to "010 101 010 101 011",
        '"' to "101 101 000 000 000", ';' to "000 010 000 010 100", '|' to "010 010 010 010 010",
        '\\' to "100 100 010 001 001", '^' to "010 101 000 000 000", '{' to "011 010 110 010 011",
        '}' to "110 010 011 010 110", '·' to "000 000 010 000 000", '•' to "000 010 111 010 000"
    ).mapValues { (_, rows) -> rows.split(' ').map { it.toInt(2) }.toIntArray() }

    fun width(text: String): Int = if (text.isEmpty()) 0 else text.length * ADVANCE - 1

    /** Calls [dot] for every lit cell of [text] centred on (cx, cy) in grid cells. */
    inline fun drawCentred(text: String, cx: Int, cy: Int, dot: (Int, Int) -> Unit) {
        val left = cx - width(text) / 2
        val top = cy - HEIGHT / 2
        text.forEachIndexed { index, c ->
            val rows = rows(c)
            for (row in 0 until HEIGHT) for (col in 0 until WIDTH) {
                if (rows[row] shr (WIDTH - 1 - col) and 1 != 0) dot(left + index * ADVANCE + col, top + row)
            }
        }
    }

    /** A character the font has no letter for draws as a checked box, so it shows instead of vanishing. */
    private val MISSING = intArrayOf(0b111, 0b101, 0b010, 0b101, 0b111)

    fun has(c: Char): Boolean = glyphs.containsKey(c.uppercaseChar())

    fun rows(c: Char): IntArray = glyphs[c.uppercaseChar()] ?: MISSING

    /** A lightning bolt, 3×5, that stands in for the dot while charging. */
    val BOLT = intArrayOf(0b001, 0b010, 0b111, 0b010, 0b100)
}
