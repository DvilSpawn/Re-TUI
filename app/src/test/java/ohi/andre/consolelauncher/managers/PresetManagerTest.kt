package ohi.andre.consolelauncher.managers

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import ohi.andre.consolelauncher.managers.preset.PresetManager
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui

class PresetManagerTest {
    @Test fun resetDefaultsBehaviourOnlyWhenSelected() {
        val folder = Files.createTempDirectory("preset-reset-defaults").toFile()
        try {
            val parts = PresetManager.Part.entries.toSet() - PresetManager.Part.WALLPAPER
            val changes = PresetManager.changesForParts(folder, parts, explicit = true, own = false, resetting = true)
            for (setting in listOf(Behavior.status_time_format, Behavior.device_format, Behavior.ram_format,
                Behavior.storage_format, Behavior.launcher_mode, Behavior.mono_layout, Ui.font_file, Ui.show_ascii)) {
                assertEquals(setting.label(), setting.defaultValue().orEmpty(), changes[setting])
            }
            assertFalse(changes.containsKey(Ui.username))
            assertFalse(changes.containsKey(Ui.deviceName))
            val onlyLook = PresetManager.changesForParts(folder, setOf(PresetManager.Part.LOOK),
                explicit = true, own = false, resetting = true)
            assertFalse(onlyLook.containsKey(Behavior.status_time_format))
            assertFalse(onlyLook.containsKey(Behavior.launcher_mode))
            assertFalse(onlyLook.containsKey(Theme.wallpaper_overlay_color))
            assertEquals("false", onlyLook[Ui.enable_dashed_border])
            assertEquals("false", onlyLook[Ui.show_weather])
            assertEquals("false", onlyLook[Ui.show_unlock_counter])
            assertEquals("-1", onlyLook[Ui.ram_status_alignment])
            val onlyColours = PresetManager.changesForParts(folder, setOf(PresetManager.Part.COLOURS),
                explicit = true, own = false, resetting = true)
            assertEquals("#FF000000", onlyColours[Theme.wallpaper_overlay_color])
            assertEquals("#FF5CE1E6", onlyColours[Theme.output_text_color])
            assertEquals("false", onlyColours[Ui.auto_color_pick])
            assertFalse(onlyColours.containsKey(Ui.enable_dashed_border))
        } finally { folder.deleteRecursively() }
    }

    @Test fun ordinaryApplyMergesBehaviourAndUndoUsesTheSavedValues() {
        val folder = Files.createTempDirectory("preset-behaviour-merge").toFile()
        try {
            File(folder, "behavior.xml").writeText("<BEHAVIOR><status_time_format value=\"HH:mm\" /></BEHAVIOR>")
            File(folder, "ui.xml").writeText("<UI><font_file value=\"my.ttf\" /><auto_color_pick value=\"true\" /></UI>")
            val parts = setOf(PresetManager.Part.LOOK, PresetManager.Part.BEHAVIOUR, PresetManager.Part.COLOURS)
            val apply = PresetManager.changesForParts(folder, parts, explicit = true, own = false, resetting = false)
            assertEquals("HH:mm", apply[Behavior.status_time_format])
            assertFalse(apply.containsKey(Behavior.ram_format))
            assertFalse(apply.containsKey(Ui.font_file))
            assertEquals("false", apply[Ui.auto_color_pick])
            val undo = PresetManager.changesForParts(folder, parts, explicit = true, own = true, resetting = false)
            assertEquals("HH:mm", undo[Behavior.status_time_format])
            assertEquals("my.ttf", undo[Ui.font_file])
            assertEquals("true", undo[Ui.auto_color_pick])
        } finally { folder.deleteRecursively() }
    }

    @Test fun shareableUiExcludesPersonalAndNonportableSettings() {
        val xml = PresetManager.shareableUiXml()
        assertTrue(xml.contains("<UI>"))
        assertTrue(xml.contains("<system_font "))
        assertTrue(xml.contains("<module_corner_radius "))
        assertTrue(xml.contains("<enable_crt_vignette "))
        assertTrue(xml.contains("<ram_border_enabled "))
        assertTrue(xml.contains("<unified_status_border "))
        assertTrue(xml.contains("<suggestions_border_color "))
        assertFalse(xml.contains("<username "))
        assertFalse(xml.contains("<deviceName "))
        assertFalse(xml.contains("<font_file "))
        assertFalse(xml.contains("<auto_color_pick "))
    }

    @Test fun shareableBehaviorKeepsTypedConfigurationWithoutFreeformPersonalData() {
        val xml = PresetManager.shareableBehaviorXml()
        assertTrue(xml.contains("<BEHAVIOR>"))
        assertTrue(xml.contains("<enable_cyberdeck_mode "))
        assertTrue(xml.contains("<output_tray_mode "))
        assertTrue(xml.contains("<launcher_sounds "))
        assertFalse(xml.contains("<double_tap_cmd "))
        assertFalse(xml.contains("<home_path "))
        assertFalse(xml.contains("<songs_folder "))
        assertFalse(xml.contains("<tui_notification_click_cmd "))
        assertFalse(xml.contains("<weather_location "))
        assertFalse(xml.contains("<weather_format "))
        assertFalse(xml.contains("<status_time_format "))
        assertFalse(xml.contains("<preferred_music_app "))
    }

    @Test fun duplicatePresetCopiesRawBehaviorAndFramesWithoutSanitizing() {
        val root = Files.createTempDirectory("preset-duplicate").toFile()
        val source = File(root, "Black Dawn").apply { mkdirs() }
        val target = File(root, "Black Dawn Copy")
        File(source, "behavior.xml").writeText(
            "<BEHAVIOR><double_tap_cmd value=\"wallpaper -auto\" /></BEHAVIOR>"
        )
        File(source, "frames/custom.retui-frame").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }

        PresetManager.copyPresetFolder(source, target)

        assertEquals(
            File(source, "behavior.xml").readText(),
            File(target, "behavior.xml").readText()
        )
        assertTrue(File(target, "frames/custom.retui-frame").readBytes().contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test fun duplicatePresetRefusesToOverwriteExistingFolder() {
        val root = Files.createTempDirectory("preset-duplicate-existing").toFile()
        val source = File(root, "Source").apply { mkdirs() }
        val target = File(root, "Target").apply { mkdirs() }

        assertThrows(IllegalArgumentException::class.java) {
            PresetManager.copyPresetFolder(source, target)
        }
    }

    @Test fun localPresetCopiesBehaviorWithoutSanitizing() {
        val root = Files.createTempDirectory("preset-local-behavior").toFile()
        val source = File(root, "behavior.xml").apply {
            writeText("<BEHAVIOR><double_tap_cmd value=\"wallpaper -auto\" /><weather_location value=\"Home\" /></BEHAVIOR>")
        }
        val destination = File(root, "preset/behavior.xml").apply { parentFile?.mkdirs() }

        PresetManager.copyLocalBehavior(source, destination)

        assertEquals(source.readText(), destination.readText())
    }

    @Test fun presetPartsChooseWhichBehaviorIsSaved() {
        val root = Files.createTempDirectory("preset-parts").toFile()
        val source = File(root, "behavior.xml").apply {
            writeText("<BEHAVIOR><launcher_mode value=\"mono\" /><mono_ink_color value=\"#FF000000\" />" +
                "<enable_crt_filter value=\"true\" /><weather_location value=\"Home\" /></BEHAVIOR>")
        }
        val destination = File(root, "preset/behavior.xml").apply { parentFile?.mkdirs() }
        val all = PresetManager.Part.entries.toSet()

        PresetManager.saveBehavior(source, destination, all)
        assertEquals(source.readText(), destination.readText())

        PresetManager.saveBehavior(source, destination, all - PresetManager.Part.MODE)
        destination.readText().let {
            assertFalse(it.contains("<launcher_mode "))
            assertTrue(it.contains("<mono_ink_color value=\"#FF000000\""))
            assertTrue(it.contains("<weather_location value=\"Home\""))
        }

        PresetManager.saveBehavior(source, destination, setOf(PresetManager.Part.MONO, PresetManager.Part.LOOK))
        destination.readText().let {
            assertTrue(it.contains("<mono_ink_color "))
            assertTrue(it.contains("<enable_crt_filter value=\"true\""))
            assertFalse(it.contains("<launcher_mode "))
            assertFalse(it.contains("<weather_location "))
        }

        PresetManager.saveBehavior(source, destination, setOf(PresetManager.Part.COLOURS))
        assertFalse(destination.exists())
    }

    @Test fun savedPartsListDecidesWhatAPresetReplaces() {
        val folder = Files.createTempDirectory("preset-parts").toFile()
        File(folder, "parts.txt").writeText("COLOURS,LOOK")
        assertEquals(setOf(PresetManager.Part.COLOURS, PresetManager.Part.LOOK) to true, PresetManager.partsOf(folder))
    }

    @Test fun olderPresetsHaveTheirPartsWorkedOutFromTheirFiles() {
        val folder = Files.createTempDirectory("preset-parts-old").toFile()
        File(folder, "theme.xml").writeText("<THEME><input_text_color value=\"#112233\" /></THEME>")
        File(folder, "suggestions.xml").writeText("<SUGGESTIONS />")
        File(folder, "ui.xml").writeText("<UI />")
        File(folder, "behavior.xml").writeText("<BEHAVIOR><mono_ink_color value=\"#FF112233\" /><enable_cyberdeck_mode value=\"true\" /></BEHAVIOR>")
        val (parts, explicit) = PresetManager.partsOf(folder)
        assertFalse(explicit)
        assertEquals(setOf(PresetManager.Part.COLOURS, PresetManager.Part.LOOK, PresetManager.Part.MONO), parts)

        File(folder, "theme.xml").writeText("<THEME />")
        File(folder, "ui.xml").delete()
        File(folder, "behavior.xml").writeText("<BEHAVIOR><launcher_mode value=\"mono\" /><auto_scroll value=\"false\" /></BEHAVIOR>")
        assertEquals(setOf(PresetManager.Part.MODE, PresetManager.Part.BEHAVIOUR), PresetManager.partsOf(folder).first)
    }

    @Test fun sanitizerRemovesPersonalTextUnknownFieldsAndInvalidValues() {
        val behavior = Files.createTempFile("preset-behavior", ".xml").toFile()
        behavior.writeText(
            """<?xml version="1.0" encoding="utf-8"?>
                <BEHAVIOR>
                    <enable_cyberdeck_mode value="true" />
                    <output_tray_mode value="toggled" />
                    <weather_location value="Mako's home" />
                    <status_time_format value="Mako HH:mm" />
                    <double_tap_cmd value="contact mako@example.com" />
                    <unknown value="private" />
                </BEHAVIOR>
            """.trimIndent()
        )

        val xml = PresetManager.sanitizeShareableXml(behavior, XMLPrefsManager.XMLPrefsRoot.BEHAVIOR)
        assertTrue(xml.contains("<enable_cyberdeck_mode value=\"true\""))
        assertTrue(xml.contains("<output_tray_mode value=\"toggled\""))
        assertFalse(xml.contains("Mako"))
        assertFalse(xml.contains("double_tap_cmd"))
        assertFalse(xml.contains("unknown"))
    }

    @Test fun sanitizerKeepsConstrainedLayoutAndSuggestionValuesOnly() {
        val ui = Files.createTempFile("preset-ui", ".xml").toFile()
        ui.writeText(
            """<UI>
                    <username value="Mako" />
                    <input_prefix value="${'$'}" />
                    <notes_header value="Mako's notes" />
                    <status_lines_margins value="3,3,0,0" />
                </UI>""".trimIndent()
        )
        val suggestions = Files.createTempFile("preset-suggestions", ".xml").toFile()
        suggestions.writeText(
            """<SUGGESTIONS>
                    <apps_background_color value="#00897B" />
                    <suggestions_order value="2(2)0(5)1(5)3(3)" />
                    <hide_suggestions_when_empty value="always" />
                    <default_text_color value="Mako" />
                </SUGGESTIONS>""".trimIndent()
        )

        val uiXml = PresetManager.sanitizeShareableXml(ui, XMLPrefsManager.XMLPrefsRoot.UI)
        val suggestionsXml = PresetManager.sanitizeShareableXml(
            suggestions,
            XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS
        )
        assertTrue(uiXml.contains("<input_prefix value=\"\$\""))
        assertTrue(uiXml.contains("<status_lines_margins value=\"3,3,0,0\""))
        assertFalse(uiXml.contains("Mako"))
        assertTrue(suggestionsXml.contains("<apps_background_color value=\"#00897B\""))
        assertTrue(suggestionsXml.contains("<suggestions_order value=\"2(2)0(5)1(5)3(3)\""))
        assertFalse(suggestionsXml.contains("Mako"))
    }

    @Test fun sanitizerKeepsDecimalStatusIndexes() {
        val ui = Files.createTempFile("preset-ui-status-index", ".xml").toFile()
        ui.writeText(
            """<UI>
                    <storage_index value="2.1" />
                    <ram_index value="5" />
                    <battery_index value="bad" />
                </UI>""".trimIndent()
        )

        val xml = PresetManager.sanitizeShareableXml(ui, XMLPrefsManager.XMLPrefsRoot.UI)

        assertTrue(xml.contains("<storage_index value=\"2.1\""))
        assertTrue(xml.contains("<ram_index value=\"5\""))
        assertFalse(xml.contains("battery_index"))
    }

    @Test fun sanitizerKeepsTerminalPromptPrefixes() {
        val ui = Files.createTempFile("preset-ui-input-prefix", ".xml").toFile()
        ui.writeText(
            """<UI>
                    <input_prefix value="t-ui ~$" />
                    <input_root_prefix value="retui #" />
                    <notes_header value="not a prompt" />
                </UI>""".trimIndent()
        )

        val xml = PresetManager.sanitizeShareableXml(ui, XMLPrefsManager.XMLPrefsRoot.UI)

        assertTrue(xml.contains("<input_prefix value=\"t-ui ~$\""))
        assertTrue(xml.contains("<input_root_prefix value=\"retui #\""))
        assertFalse(xml.contains("notes_header"))
    }

    @Test fun selectedBehaviorSanitizerKeepsOnlyExplicitKnownValues() {
        val behavior = Files.createTempFile("selected-behavior", ".xml").toFile()
        behavior.writeText(
            """<BEHAVIOR>
                    <enable_cyberdeck_mode value="true" />
                    <status_time_format value="[size=30]HH:mm[/size]" />
                    <double_tap_cmd value="wallpaper -auto &amp;&amp; apps" />
                    <weather_location value="Home" />
                </BEHAVIOR>""".trimIndent()
        )

        val xml = PresetManager.sanitizeSelectedBehaviorXml(
            behavior,
            setOf("status_time_format", "double_tap_cmd")
        )

        assertTrue(xml.contains("<status_time_format value=\"[size=30]HH:mm[/size]\""))
        assertTrue(xml.contains("<double_tap_cmd value=\"wallpaper -auto &amp;&amp; apps\""))
        assertFalse(xml.contains("enable_cyberdeck_mode"))
        assertFalse(xml.contains("weather_location"))
    }

    @Test fun sharingStartsWithTheLookOnly() {
        val defaults = PresetManager.defaultShareableBehaviorLabels()
        listOf("enable_cyberdeck_mode", "status_time_format", "device_format").forEach { assertTrue(it, it in defaults) }
        listOf("home_path", "double_tap_cmd", "double_tap_lock", "enable_music", "back_button_enabled", "launcher_sounds",
            "auto_show_keyboard", "swipe_up_apps_drawer", "songs_folder", "weather_location", "preferred_music_app",
            "tui_notification_title", "tui_notification_click_cmd", "launcher_mode").forEach { assertFalse(it, it in defaults) }
    }

    @Test fun sanitizerMigratesLegacyPresetColors() {
        val theme = Files.createTempFile("legacy-theme", ".xml").toFile()
        theme.writeText("<THEME><input_color value=\"#112233\" /></THEME>")
        val suggestions = Files.createTempFile("legacy-suggestions", ".xml").toFile()
        suggestions.writeText("<SUGGESTIONS><default_bg_color value=\"#445566\" /></SUGGESTIONS>")

        assertTrue(PresetManager.sanitizeShareableXml(theme, XMLPrefsManager.XMLPrefsRoot.THEME)
            .contains("<input_text_color value=\"#112233\""))
        assertTrue(PresetManager.sanitizeShareableXml(suggestions, XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS)
            .contains("<default_background_color value=\"#445566\""))
    }

    @Test fun sanitizerRoundTripsAdvancedAutoAndRgbaColors() {
        val theme = Files.createTempFile("advanced-theme", ".xml").toFile()
        theme.writeText(
            "<THEME><button_background_color value=\"auto\" />" +
                "<dialog_panel_background_color value=\"#00000000\" /></THEME>"
        )

        val xml = PresetManager.sanitizeShareableXml(theme, XMLPrefsManager.XMLPrefsRoot.THEME)

        assertTrue(xml.contains("<button_background_color value=\"auto\""))
        assertTrue(xml.contains("<dialog_panel_background_color value=\"#00000000\""))
    }

    @Test fun sanitizerRejectsDoctypeWithoutParserFeatureSupport() {
        val theme = Files.createTempFile("unsafe-theme", ".xml").toFile()
        theme.writeText("<!DOCTYPE THEME SYSTEM \"file:///tmp/nope\"><THEME />")

        assertThrows(IllegalArgumentException::class.java) {
            PresetManager.sanitizeShareableXml(theme, XMLPrefsManager.XMLPrefsRoot.THEME)
        }
    }

    @Test fun crtVignetteDefaultsOn() {
        assertEquals("true", Ui.enable_crt_vignette.defaultValue())
    }

    @Test fun unifiedStatusBorderPreservesIndividualFramesByDefault() {
        assertEquals("false", ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption.unified_status_border.defaultValue())
    }

    @Test fun unifiedStatusPaneFollowsTheStatusBackgroundUnlessSet() {
        assertEquals("auto", Theme.unified_status_background_color.defaultValue())
        val resolve = { values: Map<Theme, String> ->
            ohi.andre.consolelauncher.managers.settings.ThemeColorResolver.resolve(Theme.unified_status_background_color, { values[it] }, emptyMap())
        }
        // Black on a fresh install; a preset without the key takes its status lines' background, not black.
        assertEquals(0xFF000000.toInt(), resolve(emptyMap()))
        assertEquals(0xFFFFF5EB.toInt(), resolve(mapOf(Theme.time_status_background_color to "#fff5eb")))
        assertEquals(0x99000000.toInt(), resolve(mapOf(Theme.unified_status_background_color to "#99000000")))
        assertEquals("Status Lines", XMLPrefsManager.sectionFor(Theme.unified_status_background_color))
    }

    @Test fun wallpaperDefaultsToSystemWithAnOpaqueBlackOverlay() {
        assertEquals("true", Ui.system_wallpaper.defaultValue())
        assertEquals("#FF000000", Theme.wallpaper_overlay_color.defaultValue())
    }
}
