package ohi.andre.consolelauncher.managers.settings

import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager.XMLPrefsRoot
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Theme

/**
 * Where every setting lives in the settings page: a path such as `home/status/battery` or `more/notifications`.
 * The first word is the tab (look, home, wall, apps, more); the rest is the section the setting shows in. Every
 * setting gets a path, so nothing is only reachable by editing files; the order below decides where each one lands.
 */
object SettingsMap {
    enum class Tab(val id: String) { LOOK("look"), HOME("home"), WALL("wall"), APPS("apps"), MORE("more") }

    /** Every setting the launcher has, in file order. */
    val all: List<XMLPrefsSave> by lazy { XMLPrefsRoot.entries.flatMap { root -> root.enums.map { it } } }

    /** Status lines: the prefix their settings share, and the part name the page uses for them. */
    val STATUS_PARTS: List<Pair<String, String>> = listOf(
        "ascii" to "ascii", "ram" to "memory", "battery" to "battery", "time" to "clock", "storage" to "storage",
        "network" to "network", "notes" to "notes", "weather" to "weather", "unlock" to "unlocks", "device" to "device",
        "session_info" to "session")

    /** Settings whose names don't carry their status line's prefix. */
    private val STATUS_EXTRA = mapOf(
        "status_time_format" to "clock", "show_device_name" to "device", "username" to "device",
        "show_network_info" to "network", "show_storage_info" to "storage", "show_unlock_counter" to "unlocks",
        "enable_battery_status" to "battery", "location_update_mintime" to "weather", "location_update_mindistance" to "weather",
        "show_weather_updates" to "weather", "deviceName" to "device", "locked_notes_text_color" to "notes",
        "unified_status_background_color" to "")

    /** Exact names, checked before the prefix rules. */
    private val EXACT: Map<String, String> = buildMap {
        listOf("status_lines_margins", "unified_status_border", "unified_pane_top").forEach { put(it, "home/status") }
        // They shape every text the launcher draws, in every mode.
        listOf("shadow_params", "text_redraw_times").forEach { put(it, "look/effects") }
        listOf("show_enter_button", "enter_icon_color", "auto_show_keyboard", "clear_input_after_command", "hint_color", "cursor_color").forEach { put(it, "home/input") }
        listOf("max_lines", "clear_after_cmds", "clear_after_seconds", "auto_scroll", "toggle_output_state", "auto_hide_output",
            "show_launch_history", "show_alias_content", "show_app_installed", "show_app_uninstalled", "app_launch_format",
            "app_installed_format", "app_updated_format", "app_uninstalled_format", "show_restart_message",
            "show_scroll_notes_message", "input_output_size", "alias_content_format", "restart_message_text_color",
            "app_installed_text_color", "app_uninstalled_text_color").forEach { put(it, "home/output") }
        listOf("show_module_dock", "home_default_module", "show_tmux_workspace_button").forEach { put(it, "home/dock") }
        // The Android widgets pane: its grid, and the toolbar button that opens it.
        put("show_android_widget_drawer_button", "home/widgets")
        listOf("launcher_mode", "orientation", "duo_mode", "duo_swap_top_panes", "split_duo_launcher", "fullscreen",
            "keyboard_visible_margin_override", "statusbar_light_icons", "landscape_fold_gutter_mm").forEach { put(it, "look/layout") }
        listOf("system_font", "font_file", "font_size_offset").forEach { put(it, "look/fonts") }
        // The border and window colours every home's panels take theirs from.
        listOf("terminal_border_color", "terminal_window_background_color", "terminal_header_background_color",
            "terminal_header_border_color").forEach { put(it, "look/colours") }
        listOf("enable_cyberdeck_mode", "enable_crt_filter", "enable_crt_vignette").forEach { put(it, "look/effects") }
        listOf("enable_dashed_border").forEach { put(it, "look/frames") }
        listOf("wallpaper_overlay_color", "settings_wallpaper_overlay_color", "system_wallpaper", "auto_color_pick").forEach { put(it, "wall") }
        listOf("swipe_up_apps_drawer", "app_groups_sorting", "apps_drawer_text_color").forEach { put(it, "apps/drawer") }
        put("default_search", "apps/search")
        listOf("swipe_down_notifications", "terminal_notifications").forEach { put(it, "more/notifications") }
        listOf("enable_music", "songs_folder", "songs_from_mediastore", "random_play", "show_music_widget", "auto_show_music_widget",
            "preferred_music_app").forEach { put(it, "more/music") }
        listOf("launcher_sounds").forEach { put(it, "more/sounds") }
        listOf("click_commands", "long_click_commands", "long_click_duration", "long_click_vibration_duration", "back_button_enabled")
            .forEach { put(it, "more/gestures") }
        listOf("qalculate").forEach { put(it, "more/calculator") }
        listOf("events_lookahead_days").forEach { put(it, "more/calendar") }
        listOf("htmlextractor_default_format").forEach { put(it, "more/rss") }
        listOf("multiple_cmd_separator", "optional_values_separator", "max_optional_depth", "append_quote_before_file", "home_path",
            "shell_requires_prefix", "enable_private_command", "not_available_text", "clear_on_lock", "regex_match_background_color").forEach { put(it, "more/commands") }
    }

    /** Prefix rules, in order: the first that matches wins. */
    private val PREFIX: List<Pair<String, String>> = listOf(
        "input_" to "home/input", "output_" to "home/output", "suggestions_" to "home/chips", "toolbar_" to "home/toolbar",
        "module_dock" to "home/dock", "android_widget_" to "home/widgets",
        "mono_" to "home/mono", "dot_" to "home/dot", "terminal_" to "home/terminal", "search_" to "home/search",
        "display_margin_" to "look/layout", "dashed_border_" to "look/frames",
        "app_drawer_" to "apps/drawer", "default_app_" to "apps/drawer",
        "notification" to "more/notifications", "tui_notification" to "more/notifications",
        "rss_" to "more/rss", "sound_" to "more/sounds", "double_tap_" to "more/gestures", "gesture_" to "more/gestures",
        "edge_" to "more/sidebar", "calculator_" to "more/calculator", "pomodoro_" to "more/timers", "breath_out" to "more/breath",
        "alias_" to "more/commands",
        "module_" to "look/panels", "widget_" to "look/panels", "workspace_" to "look/panels",
        "ansi_" to "look/terminal-colours",
        // The colours of the launcher's own controls, apart from the few core colours everything else takes from.
        "button_" to "look/controls", "primary_button_" to "look/controls", "icon_button_" to "look/controls",
        "field_" to "look/controls", "list_" to "look/controls", "toggle_" to "look/controls", "slider_" to "look/controls",
        "chip_" to "look/controls", "tab_" to "look/controls", "settings_" to "look/controls", "dialog_" to "look/controls",
        "overlay_" to "look/controls")

    /** The path for [setting]. */
    fun pathOf(setting: XMLPrefsSave): String = pathOf(setting.label().orEmpty(), rootOf(setting))

    internal fun pathOf(name: String, root: XMLPrefsRoot?): String {
        EXACT[name]?.let { return it }
        STATUS_EXTRA[name]?.let { return if (it.isEmpty()) "home/status" else "home/status/$it" }
        statusPart(name)?.let { return "home/status/$it" }
        PREFIX.firstOrNull { name.startsWith(it.first) }?.let { return it.second }
        if (name.endsWith("_corner_radius")) return "look/frames"
        if (name.endsWith("_text_size")) return "look/fonts"
        return when (root) {
            XMLPrefsRoot.SUGGESTIONS -> "home/chips"
            XMLPrefsRoot.TOOLBAR -> "home/toolbar"
            XMLPrefsRoot.NOTIFICATIONS -> "more/notifications"
            XMLPrefsRoot.RSS -> "more/rss"
            XMLPrefsRoot.APPS -> "apps/drawer"
            XMLPrefsRoot.CMD -> "apps/search"
            XMLPrefsRoot.THEME -> "look/colours"
            XMLPrefsRoot.UI -> "look/layout"
            else -> "more/behaviour"
        }
    }

    /** The status line a setting belongs to, from its prefix (with `show_`/`enable_` taken off first). */
    internal fun statusPart(name: String): String? {
        val bare = name.removePrefix("show_").removePrefix("enable_")
        return STATUS_PARTS.firstOrNull { (prefix, _) -> bare == prefix || bare.startsWith(prefix + "_") }?.second
    }

    private fun rootOf(setting: XMLPrefsSave): XMLPrefsRoot? = XMLPrefsRoot.entries.firstOrNull { setting in it.enums }

    fun tabOf(path: String): Tab = Tab.entries.firstOrNull { path == it.id || path.startsWith(it.id + "/") } ?: Tab.MORE

    /**
     * Colours kept only so older presets still load: settings, its windows and their controls take three colours from
     * the home screen instead (PagePalette), so the page does not offer them.
     */
    fun retired(setting: XMLPrefsSave): Boolean = setting is Theme && setting.name.let { name ->
        RETIRED_PREFIX.any(name::startsWith) || name in RETIRED
    }

    private val RETIRED_PREFIX = listOf("settings_", "dialog_", "disabled_", "pressed_", "toggle_", "slider_", "list_", "field_border", "field_background")
    private val RETIRED = setOf("focus_color", "divider_color", "primary_button_border_color", "chip_text_color", "chip_border_color",
        "tab_background_color", "tab_border_color", "overlay_scrim_color", "overlay_header_background_color",
        "overlay_header_text_color", "overlay_header_border_color")

    /** The settings the page shows at [path]. */
    fun at(path: String): List<XMLPrefsSave> = all.filter { pathOf(it) == path && !retired(it) }

    /** The sections of a tab, in the order the page lists them; sections with no settings are left out unless they have tools. */
    fun sections(tab: Tab): List<String> {
        val used = all.map { pathOf(it) }.filter { tabOf(it) == tab }.toSet() + SettingsTools.paths(tab)
        val order = ORDER[tab].orEmpty()
        return order.filter { it in used } + used.filter { it !in order }.sorted()
    }

    private val ORDER: Map<Tab, List<String>> = mapOf(
        Tab.LOOK to listOf("look/presets", "look/colours", "look/fonts", "look/frames", "look/effects", "look/layout", "look/panels",
            "look/controls", "look/terminal-colours"),
        Tab.HOME to listOf("home/status") + STATUS_PARTS.map { "home/status/${it.second}" } +
            listOf("home/input", "home/output", "home/chips", "home/toolbar", "home/dock", "home/widgets", "home/mono", "home/dot", "home/terminal", "home/search"),
        Tab.WALL to listOf("wall"),
        Tab.APPS to listOf("apps/drawer", "apps/search"),
        Tab.MORE to listOf("more/notifications", "more/rss", "more/music", "more/sounds", "more/gestures", "more/sidebar",
            "more/commands", "more/calculator", "more/timers", "more/calendar", "more/breath", "more/behaviour",
            "more/integrations", "more/system"))

    /** Each home mode's own section: where the page opens in that mode, first on the home tab. */
    val MODE_SECTION: Map<String, String> = mapOf(
        LauncherMode.MONO to "home/mono", LauncherMode.DOT to "home/dot",
        LauncherMode.TERMINAL to "home/terminal", LauncherMode.SEARCH to "home/search")

    /**
     * Settings that live elsewhere but also shape a mode's home, shown again under that mode's section so its
     * section holds everything that changes it (as the old per-mode settings lists did).
     */
    private val ALSO: Map<String, List<String>> = mapOf(
        "home/mono" to listOf("launcher_mode", "enable_crt_filter", "enable_crt_vignette", "show_weather", "weather_location",
            "weather_temperature_measure", "weather_update_time"),
        "home/dot" to listOf("launcher_mode", "show_settings_button", "weather_location", "weather_temperature_measure", "weather_update_time",
            "swipe_up_apps_drawer", "swipe_down_notifications"),
        "home/terminal" to listOf("launcher_mode", "show_settings_button", "terminal_pill_style", "terminal_pill_left", "terminal_pill_right", "terminal_border_color", "terminal_window_background_color",
            "terminal_header_background_color", "terminal_header_border_color", "time_text_color", "username", "deviceName", "ascii_text_color", "ascii_pane_height_rows",
            "ascii_animation", "ascii_animation_frame_delay_ms", "ascii_animation_max_file_kb", "ascii_effect", "ascii_effect_speed",
            "ascii_effect_loop_seconds",
            "input_text_color", "output_text_color", "workspace_output_text_color", "workspace_output_background_color",
            "weather_location", "weather_temperature_measure", "weather_update_time", "search_results_border_color"),
        // Everything the search home draws: the results (styled like suggestion chips), the clock tab and its border.
        "home/search" to listOf("launcher_mode", "show_settings_button", "default_search", "suggestions_size", "suggestions_background_color",
            "transparent_suggestions", "default_text_color", "default_background_color", "apps_text_color", "apps_background_color",
            "contact_text_color", "contact_background_color", "cmd_text_color", "cmd_background_color", "suggestions_text_shadow_color",
            "terminal_border_color", "time_text_color", "terminal_header_background_color", "terminal_header_border_color", "input_text_color"))

    private val byName: Map<String, XMLPrefsSave> by lazy { all.associateBy { it.label().orEmpty() } }

    /** The settings shown again at [path] from other sections, in order. */
    fun alsoAt(path: String): List<XMLPrefsSave> = ALSO[path].orEmpty().mapNotNull { byName[it] }

    internal val alsoNames: Collection<List<String>> get() = ALSO.values

    /** Sections whose settings change nothing the home screen draws: the page shows a line there, not the preview. */
    private val NO_HOME = setOf("home/widgets", "apps/search", "more/sounds", "more/gestures", "more/calculator", "more/timers",
        "more/calendar", "more/breath", "more/integrations", "more/system")

    fun changesHome(path: String): Boolean = path !in NO_HOME

    /** The last word of a path, as the page names a section: `home/status/battery` → `battery`. */
    fun name(path: String): String = path.substringAfterLast('/')
}

/**
 * Tools that are not a single setting (import a font, back up, open the wallpaper picker…). For now they open the
 * matching part of the old settings screen; each moves into the page as it gets its own pane.
 */
object SettingsTools {
    /** A section whose tools the page draws itself ([ohi.andre.consolelauncher.presentation.PageTools]). */
    class Tool(val path: String, val label: String)

    val all: List<Tool> = listOf(
        Tool("look/presets", "save, share, market, remove"),
        Tool("look/fonts", "fonts: import, pick, typography"),
        Tool("look/frames", "frames"),
        Tool("more/integrations", "keyboard shortcuts, music app, Tasker"),
        Tool("more/system", "language packs, backup, restore, crash log"))

    fun paths(tab: SettingsMap.Tab): Set<String> = all.map { it.path }.filter { SettingsMap.tabOf(it) == tab }.toSet()

    fun at(path: String): List<Tool> = all.filter { it.path == path }
}
