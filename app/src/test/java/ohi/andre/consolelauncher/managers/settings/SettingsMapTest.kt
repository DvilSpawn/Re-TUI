package ohi.andre.consolelauncher.managers.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The release gate for the settings page: every setting has a place in it, so the old settings screen can go.
 * The catch-all section is allowed to hold only behaviour settings nobody has placed yet, and that list is pinned
 * here so it can only shrink on purpose.
 */
class SettingsMapTest {
    @Test
    fun everySettingHasAPathInATab() {
        val tabs = SettingsMap.Tab.entries.map { it.id }.toSet()
        for (setting in SettingsMap.all) {
            val path = SettingsMap.pathOf(setting)
            assertTrue("${setting.label()} → $path", path.substringBefore('/') in tabs)
        }
        assertTrue("the launcher has hundreds of settings", SettingsMap.all.size > 400)
    }

    @Test
    fun everyStatusLineHasItsOwnSection() {
        val paths = SettingsMap.all.map { SettingsMap.pathOf(it) }.toSet()
        for ((_, part) in SettingsMap.STATUS_PARTS) {
            assertTrue("home/status/$part has settings", "home/status/$part" in paths)
        }
    }

    @Test
    fun statusSettingsLandOnTheirLine() {
        assertEquals("home/status/battery", SettingsMap.pathOf("battery_text_high", null))
        assertEquals("home/status/battery", SettingsMap.pathOf("show_battery", null))
        assertEquals("home/status/battery", SettingsMap.pathOf("enable_battery_status", null))
        assertEquals("home/search", SettingsMap.pathOf("search_results_border_color", null))
        assertEquals("home/status/memory", SettingsMap.pathOf("ram_format", null))
        assertEquals("home/status/clock", SettingsMap.pathOf("status_time_format", null))
        assertEquals("home/output", SettingsMap.pathOf("output_time_format", null))
        assertEquals("home/status/unlocks", SettingsMap.pathOf("unlock_counter_format", null))
        assertEquals("home/status/network", SettingsMap.pathOf("network_info_format", null))
        assertEquals("more/notifications", SettingsMap.pathOf("notification_format", null))
        assertEquals("home/dock", SettingsMap.pathOf("module_dock_background_color", null))
    }

    @Test
    fun theCatchAllOnlyHoldsWhatIsKnown() {
        val leftover = SettingsMap.all.filter { SettingsMap.pathOf(it) == "more/behaviour" }.map { it.label() }.toSet()
        assertEquals(emptySet<String>(), leftover - KNOWN_LEFTOVER)
    }

    @Test
    fun everyTabHasSections() {
        for (tab in SettingsMap.Tab.entries) assertTrue(tab.id, SettingsMap.sections(tab).isNotEmpty())
    }

    @Test
    fun settingsShownAgainAreRealSettings() {
        val names = SettingsMap.all.map { it.label() }.toSet()
        for (name in SettingsMap.alsoNames.flatten()) assertTrue(name, name in names)
    }

    @Test
    fun everyModeHasItsOwnSectionWithSettingsForIt() {
        val paths = SettingsMap.all.map { SettingsMap.pathOf(it) }.toSet()
        for ((mode, path) in SettingsMap.MODE_SECTION) {
            assertTrue(path, path in paths)
            val here = SettingsMap.at(path) + SettingsMap.alsoAt(path)
            assertTrue("$mode → $path", here.any { SettingModes.appliesTo(it, mode) })
        }
    }

    @Test
    fun terminalAndSearchHomesSeeWhatTheyDraw() {
        val ascii = SettingsMap.all.first { it.label() == "ascii_text_color" }
        val time = SettingsMap.all.first { it.label() == "time_text_color" }
        assertTrue(SettingModes.appliesTo(ascii, LauncherMode.TERMINAL))
        assertTrue(SettingModes.appliesTo(time, LauncherMode.SEARCH))
        assertTrue(SettingModes.appliesTo(time, LauncherMode.TERMINAL))
    }

    private companion object {
        /** Behaviour settings still waiting for a better section. */
        val KNOWN_LEFTOVER = setOf<String>()
    }

    @Test
    fun settingsNeverOffersColoursForItself() {
        val shown = SettingsMap.Tab.entries.flatMap { SettingsMap.sections(it) }.flatMap { SettingsMap.at(it) }.map { it.label().orEmpty() }
        assertTrue(shown.none { it.startsWith("settings_") || it.startsWith("dialog_") || it.startsWith("toggle_on") })
        assertTrue("home_default_module" in shown && "accent_color" in shown && "toggle_output_state" in shown)
    }
}
