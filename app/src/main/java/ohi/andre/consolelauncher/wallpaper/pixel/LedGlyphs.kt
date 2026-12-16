package ohi.andre.consolelauncher.wallpaper.pixel

/**
 * The LED panel's glyphs, as Topo Noise draws them: one 7-pixel cell holds a 6x6 glyph, from a small dot up to a
 * solid square, so brightness reads as how much of the cell is lit.
 */
object LedGlyphs {
    const val DOT = 0
    const val HOLLOW = 1
    const val RING = 2
    const val SOLID = 3

    fun draw(px: IntArray, gw: Int, gh: Int, kind: Int, x0: Int, y0: Int, color: Int) {
        fun plot(x: Int, y: Int) { if (x in 0 until gw && y in 0 until gh) px[y * gw + x] = color }
        when (kind) {
            DOT -> for (y in 2..3) for (x in 2..3) plot(x0 + x, y0 + y)
            HOLLOW -> for (k in 1..5) { plot(x0 + k, y0 + 1); plot(x0 + k, y0 + 5); plot(x0 + 1, y0 + k); plot(x0 + 5, y0 + k) }
            RING -> for (y in 0 until 6) for (x in 0 until 6) if (x < 2 || y < 2 || x > 3 || y > 3) plot(x0 + x, y0 + y)
            else -> for (y in 0 until 6) for (x in 0 until 6) plot(x0 + x, y0 + y)
        }
    }
}
