package ohi.andre.consolelauncher.managers.settings

import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption

/**
 * The unified status pane (unified_status_border) draws its own rows in the output colour, so most of the status
 * lines' own settings change nothing while it is on. These are the ones it still reads
 * ([ohi.andre.consolelauncher.presentation.UnifiedStatusPresentation], UIManager.captureUnifiedContent).
 */
object UnifiedStatusSettings {
    private val USED = setOf(
        "show_time", "show_battery", "show_weather", "show_storage_info", "show_network_info", "show_ram", "show_unlock_counter",
        "status_time_format", "time_format_separator", "time_size", "battery_low", "battery_text_low",
        "time_text_color", "ram_text_color", "storage_text_color", "weather_text_color",
        "weather_location", "weather_temperature_measure", "weather_update_time", "location_update_mintime",
        "location_update_mindistance", "show_weather_updates")

    fun on(): Boolean = LauncherSettings.getBoolean(SurfaceBorderOption.unified_status_border)

    /** Whether [setting] is a status line's own and the unified pane, being on, leaves it unused. */
    fun ignores(setting: XMLPrefsSave): Boolean =
        SettingsMap.pathOf(setting).startsWith("home/status/") && setting.label() !in USED && on()
}
