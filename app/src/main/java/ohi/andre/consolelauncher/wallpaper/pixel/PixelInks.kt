package ohi.andre.consolelauncher.wallpaper.pixel

/** The ink choices a pixel wallpaper can offer: the launcher's theme, a few ready-made colours, or one picked by hand. */
object PixelInks {
    const val THEME = "theme"
    const val CUSTOM = "custom"
    val PRESETS = linkedMapOf(
        "bone" to 0xFFE6E1D5.toInt(), "phosphor" to 0xFF78FFAA.toInt(), "amber" to 0xFFFFB246.toInt(),
        "ice" to 0xFF9AD7FF.toInt(), "rose" to 0xFFFF7A9A.toInt(), "signal red" to 0xFFFF4A2B.toInt()
    )
    val CHOICES = listOf(THEME) + PRESETS.keys + CUSTOM

    /** The colour for [choice]: "theme", a preset name, or a custom colour stored as #AARRGGBB. */
    fun ink(choice: String): Int = PRESETS[choice]
        ?: choice.takeIf { it.startsWith("#") }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
        ?: PixelLook.themeInk()
}

/** A wallpaper with looks to choose from; [WallpaperScenes] lists them. */
interface LookChoice {
    var look: String
}

/** A wallpaper whose ink the picker can set. */
interface InkChoice {
    /** "theme", a preset name, or a custom colour as #AARRGGBB. */
    var color: String
    /** The colour on show, for the colour picker to start from. */
    val inkColor: Int
    /** Choices this wallpaper offers besides theme, the presets and custom (fluid's rainbow). */
    val extraChoices: List<String> get() = emptyList()
}
