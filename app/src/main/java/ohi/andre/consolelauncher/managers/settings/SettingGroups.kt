package ohi.andre.consolelauncher.managers.settings

import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave

/**
 * How the settings page folds a section: the settings people change most stay open at the top (switches first), the
 * rest sit in groups that open on a tap. Colour-heavy sections group by the part they colour; the others by kind
 * (colours, border, advanced).
 */
object SettingGroups {
    /** Groups the page names with its own words; any other group is named by the part it colours. */
    const val COLOURS = "colours"
    const val BORDER = "border"
    const val ADVANCED = "advanced"

    /** Sections grouped by part: the prefix every part shares, then the parts, in the order the page lists them. */
    private val BY_PART: Map<String, Pair<String, List<String>>> = mapOf(
        "look/panels" to ("" to listOf("module", "widget", "workspace")),
        "look/controls" to ("" to listOf("button", "primary_button", "icon_button", "field", "list", "toggle", "slider", "chip",
            "tab", "settings", "dialog", "overlay")),
        "apps/drawer" to ("app_drawer_" to listOf("panel", "header", "row", "group", "alphabet", "selection")))

    /** Panel sizes stay open above the colour groups. */
    private val OPEN_IN_PARTS = setOf("module_corner_radius", "module_header_text_size", "module_body_text_size")

    /**
     * The group [setting] folds into in [path], or null for the open part. A section where every setting would land in
     * one group is not folded at all (look/colours, the terminal colours).
     */
    fun of(path: String, setting: XMLPrefsSave, among: List<XMLPrefsSave>): String? {
        val group = raw(path, setting) ?: return null
        return group.takeUnless { among.all { raw(path, it) == group } }
    }

    private fun raw(path: String, setting: XMLPrefsSave): String? {
        val name = setting.label().orEmpty()
        BY_PART[path]?.let { (prefix, parts) ->
            if (name in OPEN_IN_PARTS) return null
            val rest = name.removePrefix(prefix)
            parts.firstOrNull { rest.startsWith(it + "_") }?.let { return it.replace('_', ' ') }
        }
        val kind = SettingControls.kindOf(setting)
        return when {
            name.contains("border_enabled") || name.endsWith("_border_color") -> BORDER
            kind == SettingControls.Kind.COLOUR -> COLOURS
            name.endsWith("_index") || name.contains("alignment") || XMLPrefsManager.isAdvancedSuggestionSetting(setting) -> ADVANCED
            else -> null
        }
    }

    /** [settings] in page order: the open part (switches first), then each group in turn. */
    fun ordered(path: String, settings: List<XMLPrefsSave>): List<Pair<String?, List<XMLPrefsSave>>> {
        val byGroup = settings.groupBy { of(path, it, settings) }
        val open = byGroup[null].orEmpty().sortedBy { if (SettingControls.kindOf(it) == SettingControls.Kind.TOGGLE) 0 else 1 }
        val rest = byGroup.filterKeys { it != null }.toList().sortedBy { (g, _) ->
            when (g) { COLOURS -> 100; BORDER -> 101; ADVANCED -> 102; else -> BY_PART[path]?.second?.indexOf(g!!.replace(' ', '_')) ?: 0 }
        }
        return (if (open.isEmpty()) emptyList() else listOf(null to open)) + rest
    }
}
