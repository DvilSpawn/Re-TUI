package ohi.andre.consolelauncher.wallpaper.pixel

import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels

/**
 * Inks for the full-colour space scenes (Astro Chart, Horizon): "world" keeps the palette's colours, "mono" is the
 * classic black-and-white halftone, and theme, a preset or a custom colour halftones the frame in that colour.
 */
object WorldInks {
    const val WORLD = "world"
    const val MONO = "mono"
    val EXTRAS = listOf(WORLD, MONO)
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun ink(choice: String, worldColour: Int): Int = when (choice) {
        WORLD -> worldColour
        MONO -> WHITE
        else -> PixelInks.ink(choice)
    }

    /** Halftones [px] in the chosen ink; leaves it untouched for "world". */
    fun apply(px: IntArray, w: Int, h: Int, choice: String) {
        if (choice == WORLD) return
        AstroPixels.monochrome(px, w, h, ink(choice, WHITE))
    }
}
