package ohi.andre.consolelauncher.managers.settings

import android.graphics.Color
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Suggestions
import ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.commands.tuixt.SettingsColorSafety

/**
 * Mono mode: the launcher in two colours. The only choice left to the user is the pair, ink and paper; the
 * font, borders, shadows and every colour role are taken over while the mode is on. Nothing is written to the
 * user's settings, so switching to another mode restores their own setup exactly.
 */
object MonoMode {
    /** The pixel face the dot wallpapers draw their words in. */
    const val FONT_ASSET = "VT323-Regular.ttf"
    /** Mono's own face, for its home and everything else while the mode is on. */
    const val FACE_ASSET = ohi.andre.consolelauncher.tuils.Tuils.BUNDLED_FONT_ASSET
    private const val FONT_BOOST = 2

    /** Guards the mode check against reading settings that are themselves overridden. */
    private val checking = ThreadLocal<Boolean>()

    fun active(): Boolean {
        if (checking.get() == true) return false
        checking.set(true)
        try {
            return LauncherMode.resolve(LauncherSettings.raw(Behavior.launcher_mode),
                LauncherSettings.raw(Behavior.search_only_mode).toBoolean()) == LauncherMode.MONO
        } finally {
            checking.set(false)
        }
    }

    /** The pair comes from a preset, from the user's own ink and paper under [CUSTOM], or from their theme under [THEME]. */
    const val EINK_LITE = "e-ink lite"
    const val EINK_DARK = "e-ink dark"
    const val CUSTOM = "custom"
    const val THEME = "theme"
    val PRESETS = arrayOf(EINK_LITE, EINK_DARK, CUSTOM, THEME)

    /** E-ink paper and its ink, as the eReader's grey and night papers draw them. */
    private val pairs = mapOf(EINK_LITE to (0xFF1E1E1C.toInt() to 0xFFE3E1DA.toInt()), EINK_DARK to (0xFFD8D5CC.toInt() to 0xFF2A2A28.toInt()))

    private fun preset(): Pair<Int, Int>? = if (followsTheme()) themePair()
        else pairs[LauncherSettings.raw(Behavior.mono_preset)?.trim()?.lowercase()]

    /** Whether ink and paper come from the user's theme colours. */
    fun followsTheme(): Boolean = LauncherSettings.raw(Behavior.mono_preset)?.trim()?.lowercase() == THEME

    /**
     * The user's own output text on their own background (their settings, never Mono's stand-ins). The paper stays as
     * set; the ink gives way to black or white only when it would not read on it.
     */
    private fun themePair(): Pair<Int, Int> {
        val paper = SettingsColorSafety.composite(themeColorOf(Theme.background_color), Color.BLACK)
        return SettingsColorSafety.readable(themeColorOf(Theme.output_text_color) or Color.BLACK, paper) to paper
    }

    private fun themeColorOf(role: Theme): Int =
        runCatching { Color.parseColor(LauncherSettings.own(role)) }.getOrElse { Color.parseColor(role.defaultValue()) }

    fun ink(): Int = preset()?.first ?: colorOf(Behavior.mono_ink_color, 0xFF8DB8F2.toInt())
    fun paper(): Int = preset()?.second ?: colorOf(Behavior.mono_paper_color, 0xFF0B0D12.toInt())

    private fun colorOf(setting: Behavior, fallback: Int): Int =
        runCatching { Color.parseColor(LauncherSettings.raw(setting)) }.getOrDefault(fallback) or 0xFF000000.toInt()

    private fun hex(color: Int) = String.format("#%08X", color)

    // The CRT filter, vignette and cyberdeck frames are left to the user: they still read as mono in one ink.
    private val fixedFalse: Set<XMLPrefsSave> = setOf(Ui.system_wallpaper, Ui.system_font,
        Ui.auto_color_pick)
    // Borders: the "dashed" style with no gap draws one solid square line around every surface.
    // Suggestions are plain words in ink, with no chip behind them.
    private val fixedTrue: Set<XMLPrefsSave> = setOf(Ui.enable_dashed_border, Suggestions.transparent_suggestions)
    private val fixedZero: Set<XMLPrefsSave> = setOf(Ui.dashed_border_corner_radius, Ui.module_corner_radius,
        Ui.output_corner_radius, Ui.header_corner_radius)

    /** Whether Mono replaces [setting]'s value, so changing it has no effect there. The font size offset still counts. */
    fun overrides(setting: XMLPrefsSave): Boolean = setting != Ui.font_size_offset && takesOver(setting)

    /** Whether mono mode takes [setting] over at all; cheap, so ordinary reads cost nothing extra. */
    private fun takesOver(setting: XMLPrefsSave): Boolean = when (setting) {
        Behavior.launcher_mode, Behavior.search_only_mode, Behavior.mono_ink_color, Behavior.mono_paper_color, Behavior.mono_preset -> false
        in fixedFalse, in fixedTrue, in fixedZero, Ui.font_file, Ui.font_size_offset, Ui.dashed_border_gap_length, Ui.dashed_border_stroke_width, Ui.shadow_params, Ui.text_redraw_times, Ui.statusbar_light_icons -> true
        is Theme -> true
        is Suggestions -> setting.type() == XMLPrefsSave.COLOR
        is SurfaceBorderOption -> setting !== SurfaceBorderOption.unified_status_border && setting !== SurfaceBorderOption.unified_pane_top
        else -> false
    }

    /** The value mono mode uses for [setting], or null when the user's own value stands. */
    fun override(setting: XMLPrefsSave?): String? {
        if (setting == null || !takesOver(setting) || !active()) return null
        return when (setting) {
            in fixedFalse -> "false"
            in fixedTrue -> "true"
            Ui.dashed_border_gap_length -> "0"
            Ui.dashed_border_stroke_width -> "1"
            in fixedZero -> "0"
            Ui.font_file -> ""
            // Mono's sizes sit a little above the defaults; the user's own offset still counts.
            Ui.font_size_offset -> ((LauncherSettings.raw(Ui.font_size_offset)?.toIntOrNull() ?: 0) + FONT_BOOST).toString()
            Ui.shadow_params -> "0,0,0"
            Ui.text_redraw_times -> "1"
            Ui.statusbar_light_icons -> (luminance(paper()) < 0.5f).toString()
            is Theme -> hex(themeColor(setting))
            is Suggestions -> hex(suggestionColor(setting))
            is SurfaceBorderOption -> if (setting.type() == XMLPrefsSave.COLOR) hex(ink()) else "true"
            else -> hex(ink())
        }
    }

    /** Suggestions are ink words on the paper. */
    private fun suggestionColor(setting: Suggestions): Int = when {
        setting.name.endsWith("background_color") -> paper()
        else -> ink()
    }

    /**
     * Every colour role as ink or paper, by what it is: backgrounds are paper and everything drawn on them is ink,
     * except selected, pressed and active things, which are inverted. Shadows vanish.
     */
    fun themeColor(role: Theme): Int {
        val ink = ink()
        val paper = paper()
        val name = role.name
        val inverted = listOf("selected", "selection", "pressed", "primary_button", "active", "toggle_on", "regex_match")
            .any { name.contains(it) }
        return when {
            name.contains("shadow") -> Color.TRANSPARENT
            name.startsWith("ansi_") -> if (name == "ansi_black" || name == "ansi_bright_black") paper else ink
            name.contains("scrim") -> (paper and 0x00FFFFFF) or 0xCC000000.toInt()
            name.contains("background") || name.endsWith("overlay_color") || name == "settings_screen_color" ||
                name.contains("slider_track") -> if (inverted) ink else paper
            inverted && !name.contains("border") -> paper
            else -> ink
        }
    }

    private fun luminance(color: Int) =
        ((color shr 16 and 255) * 299 + (color shr 8 and 255) * 587 + (color and 255) * 114) / 255000f
}
