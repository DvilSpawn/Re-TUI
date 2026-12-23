package ohi.andre.consolelauncher.managers.preset

import ohi.andre.consolelauncher.R
import android.content.Context
import android.net.Uri
import ohi.andre.consolelauncher.BuildConfig
import ohi.andre.consolelauncher.managers.xml.options.Theme
import org.w3c.dom.Document
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.util.Collections
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import java.util.ArrayList
import java.util.HashSet
import java.util.HashMap
import java.util.LinkedHashMap
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.settings.LauncherMode
import ohi.andre.consolelauncher.managers.settings.StatusRowResolver
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager.XMLPrefsRoot
import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Suggestions
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.managers.xml.options.SurfaceBorderOption
import ohi.andre.consolelauncher.tuils.Tuils
import ohi.andre.consolelauncher.tuils.frame.FrameManager

object PresetManager {
    private const val PRESETS_FOLDER = "presets"
    private const val PRESET_PACKAGE_SUFFIX = ".retui-preset"
    private const val MANIFEST_FILE = "manifest.json"
    private val MAX_ENTRY_BYTES = 256 * 1024
    private const val WALLPAPER_ENTRY = "wallpaper"
    private const val MAX_WALLPAPER_BYTES = 15 * 1024 * 1024
    private val BUILT_IN_PRESETS =
        arrayOf<String?>("blue", "red", "green", "pink", "bw", "cyberpunk")
    private val REQUIRED_PRESET_XML_FILES = arrayOf<String>(
        XMLPrefsManager.XMLPrefsRoot.THEME.path,
        XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS.path
    )
    private val PRESET_XML_FILES = arrayOf<String>(
        *REQUIRED_PRESET_XML_FILES,
        XMLPrefsManager.XMLPrefsRoot.UI.path,
        XMLPrefsManager.XMLPrefsRoot.BEHAVIOR.path
    )
    private val SHAREABLE_THEME = Theme.entries.toTypedArray()
    private val SHAREABLE_SUGGESTIONS = Suggestions.entries.toTypedArray()
    private val SHAREABLE_UI = XMLPrefsManager.XMLPrefsRoot.UI.enums.filterNot {
        it == Ui.username || it == Ui.deviceName || it == Ui.font_file || it == Ui.auto_color_pick
    }.toTypedArray()
    private val SHAREABLE_BEHAVIOR = arrayOf(
        Behavior.breath_out,
        Behavior.breath_out_seconds,
        Behavior.double_tap_lock,
        Behavior.random_play,
        Behavior.launcher_sounds,
        Behavior.sound_boot,
        Behavior.sound_click,
        Behavior.sound_success,
        Behavior.sound_failure,
        Behavior.sound_notification,
        Behavior.sound_reminder,
        Behavior.sound_timer,
        Behavior.songs_from_mediastore,
        Behavior.tui_notification,
        Behavior.auto_show_keyboard,
        Behavior.launcher_mode,
        Behavior.mono_preset,
        Behavior.mono_ink_color,
        Behavior.mono_paper_color,
        Behavior.mono_layout,
        Behavior.mono_layout_style,
        Behavior.mono_padding_top,
        Behavior.mono_padding_bottom,
        Behavior.search_only_mode,
        Behavior.auto_scroll,
        Behavior.show_alias_content,
        Behavior.show_launch_history,
        Behavior.show_module_dock,
        Behavior.show_tmux_workspace_button,
        Behavior.show_android_widget_drawer_button,
        Behavior.enable_cyberdeck_mode,
        Behavior.enable_crt_filter,
        Behavior.ascii_animation,
        Behavior.ascii_animation_frame_delay_ms,
        Behavior.ascii_animation_max_file_kb,
        Behavior.ascii_effect,
        Behavior.ascii_effect_speed,
        Behavior.ascii_effect_loop_seconds,
        Behavior.clear_after_cmds,
        Behavior.clear_input_after_command,
        Behavior.input_completion,
        Behavior.input_colours,
        Behavior.clear_after_seconds,
        Behavior.max_lines,
        Behavior.time_format_separator,
        Behavior.battery_medium,
        Behavior.battery_low,
        Behavior.battery_progress_bar,
        Behavior.battery_progress_bar_symbol,
        Behavior.battery_progress_bar_length,
        Behavior.toggle_output_state,
        Behavior.output_tray_mode,
        Behavior.output_header_mode,
        Behavior.auto_hide_output,
        Behavior.output_auto_hide_seconds,
        Behavior.enable_music,
        Behavior.max_optional_depth,
        Behavior.tui_notification_click_showhome,
        Behavior.tui_notification_lastcmds_size,
        Behavior.tui_notification_lastcmds_updown,
        Behavior.tui_notification_priority,
        Behavior.long_click_vibration_duration,
        Behavior.long_click_duration,
        Behavior.click_commands,
        Behavior.long_click_commands,
        Behavior.append_quote_before_file,
        Behavior.notes_sorting,
        Behavior.notes_allow_link,
        Behavior.orientation,
        Behavior.duo_mode,
        Behavior.duo_swap_top_panes,
        Behavior.tui_notification_time_text_color,
        Behavior.tui_notification_input_text_color,
        Behavior.weather_temperature_measure,
        Behavior.unlock_time_divider,
        Behavior.unlock_time_order,
        Behavior.unlock_counter_cycle_start,
        Behavior.clear_on_lock,
        Behavior.back_button_enabled,
        Behavior.swipe_down_notifications,
        Behavior.weather_update_time,
        Behavior.location_update_mintime,
        Behavior.location_update_mindistance,
        Behavior.show_weather_updates,
        Behavior.swipe_up_apps_drawer,
        Behavior.show_music_widget,
        Behavior.auto_show_music_widget,
        Behavior.pomodoro_focus_minutes,
        Behavior.pomodoro_relax_minutes,
        Behavior.shell_requires_prefix,
        Behavior.events_lookahead_days
    )
    private val COLOR_VALUE = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")
    private val DECIMAL_VALUE = Regex("^-?[0-9]{1,6}(\\.[0-9]{1,4})?$")
    private val FOUR_NUMBERS = Regex("^-?[0-9]{1,5}(\\.[0-9]{1,3})?(,-?[0-9]{1,5}(\\.[0-9]{1,3})?){3}$")
    private val THREE_NUMBERS = Regex("^-?[0-9]{1,5}(\\.[0-9]{1,3})?(,-?[0-9]{1,5}(\\.[0-9]{1,3})?){2}$")
    private val SUGGESTION_ORDER = Regex("^([0-9]{1,2}\\([0-9]{1,3}\\)){1,16}$")
    private val SAFE_PUNCTUATION = Regex("^[!#$%&()*+,./:;<=>?@\\[\\]^_{|}~-]{0,8}$")
    private val SAFE_WORD = Regex("^[a-z_]{1,24}$")
    private val SAFE_MONO_LAYOUT = Regex("^[A-Za-z0-9_,|:x@.\\-]{0,1024}$")
    private val SAFE_PROMPT_PREFIX = Regex("^[A-Za-z0-9 !#$%&()*+,./:;<=>?@\\[\\]^_{|}~-]{0,24}$")

    val presetsDir: File
        get() = File(Tuils.getFolder(), PRESETS_FOLDER)

    fun listPresets(): MutableList<String> {
        val files: Array<File>? = presetsDir.listFiles()
        val presets: MutableList<String> = ArrayList<String>()
        val seen: MutableSet<String?> = HashSet<String?>()
        if (files != null) {
            for (file in files) {
                var name: String? = null
                if (file.isDirectory()) {
                    name = file.getName()
                } else if (file.isFile() && file.getName().lowercase(Locale.getDefault()).endsWith(
                        PRESET_PACKAGE_SUFFIX
                    )
                ) {
                    name = file.getName()
                        .substring(0, file.getName().length - PRESET_PACKAGE_SUFFIX.length)
                }
                if (name != null && seen.add(name.lowercase(Locale.getDefault()))) {
                    presets.add(name)
                }
            }
        }
        Collections.sort<String?>(presets, String.CASE_INSENSITIVE_ORDER)
        return presets
    }

    fun listSavedPresetFolders(): MutableList<kotlin.String?> {
        val files: Array<File>? = presetsDir.listFiles()
        val presets: MutableList<kotlin.String?> = ArrayList<kotlin.String?>()
        if (files != null) {
            for (file in files) {
                if (file.isDirectory()) {
                    presets.add(file.getName())
                }
            }
        }
        Collections.sort<kotlin.String?>(presets, String.CASE_INSENSITIVE_ORDER)
        return presets
    }

    fun listBuiltInPresets(): MutableList<kotlin.String> {
        val presets: MutableList<kotlin.String> = ArrayList<kotlin.String>()
        Collections.addAll<kotlin.String?>(presets, *BUILT_IN_PRESETS)
        return presets
    }

    fun listAllPresetNames(): MutableList<kotlin.String> {
        val presets = listPresets()
        for (builtIn in BUILT_IN_PRESETS) {
            if (!containsIgnoreCase(presets, builtIn)) {
                presets.add(builtIn!!)
            }
        }
        Collections.sort<kotlin.String?>(presets, String.CASE_INSENSITIVE_ORDER)
        return presets
    }

    fun isBuiltInPreset(name: kotlin.String?): Boolean {
        return containsIgnoreCase(listBuiltInPresets(), name)
    }

    /** Whether the current setup (null) or saved preset [name] has ASCII art a shared copy could carry. */
    fun shareableAscii(name: kotlin.String?): Boolean {
        val root = if (name.isNullOrBlank()) Tuils.getFolder() else getSavedPresetFolder(name)
        return File(root, ASCII_FILE).let { it.isFile && it.length() in 1..MAX_ASCII_BYTES.toLong() }
    }

    fun getSavedPresetFolder(name: kotlin.String): File {
        return File(presetsDir, cleanPresetPackageName(name))
    }

    fun remove(name: kotlin.String) {
        val cleanName = cleanPresetPackageName(name)
        val folder = File(presetsDir, cleanName)
        val file = packageFile(cleanName)
        require(folder.isDirectory || file.isFile) { "Saved preset not found" }
        if (folder.exists()) Tuils.delete(folder)
        if (file.exists() && !file.delete()) throw IllegalStateException("Unable to remove preset")
        check(!folder.exists()) { "Unable to remove preset" }
        PresetWallpaper.remove(cleanName)
    }

    fun duplicate(existingName: String, newName: String): String {
        val sourceName = cleanPresetPackageName(existingName)
        require(!isBuiltInPreset(sourceName)) { "Only saved presets can be duplicated" }

        var source = File(presetsDir, sourceName)
        if (!source.isDirectory && packageFile(sourceName).isFile) {
            importPackage(sourceName)
            source = File(presetsDir, sourceName)
        }
        require(source.isDirectory) { "Saved preset not found" }

        val targetName = cleanPresetPackageName(newName)
        require(!containsIgnoreCase(listAllPresetNames(), targetName)) { "Preset already exists" }
        val target = File(presetsDir, targetName)
        copyPresetFolder(source, target)
        // A copy is the user's own, not the download a later re-download would replace.
        File(target, SOURCE_FILE).delete()
        PresetWallpaper.duplicate(sourceName, targetName)
        return targetName
    }

    internal fun copyPresetFolder(source: File, target: File) {
        require(source.isDirectory) { "Saved preset not found" }
        require(!target.exists()) { "Preset already exists" }
        try {
            Tuils.copyDirectory(source, target)
        } catch (error: Exception) {
            if (target.exists()) Tuils.delete(target)
            throw error
        }
    }

    internal fun importExtractedFolder(name: kotlin.String, source: File): kotlin.String {
        return importExtractedFolder(name, source, null)
    }

    /**
     * The saved preset a download would replace: the one installed from site preset [sourceId], else one named [name].
     * Built-in presets are never replaced.
     */
    fun existingFor(sourceId: String?, name: String): String? {
        val saved = listSavedPresetFolders().filterNotNull().filterNot { it.startsWith(".") }
        if (sourceId != null) saved.firstOrNull { File(File(presetsDir, it), SOURCE_FILE).let { file ->
            file.isFile && file.length() < 256 && file.readText().trim() == sourceId } }?.let { return it }
        val clean = cleanPresetPackageName(name)
        return saved.firstOrNull { it.equals(clean, ignoreCase = true) }
    }

    /** Remembers which site preset [name] came from, so downloading it again offers to replace it. */
    internal fun markSource(name: String, sourceId: String) {
        File(getSavedPresetFolder(name), SOURCE_FILE).writeText(sourceId)
    }

    /** [replace]: overwrite the saved preset called [name] instead of saving a " (2)" copy beside it. */
    @Synchronized
    internal fun importExtractedFolder(
        name: kotlin.String,
        source: File,
        behaviorLabels: Set<String>?,
        replace: Boolean = false
    ): kotlin.String {
        validatePresetFolder(source)
        val base = cleanPresetPackageName(name)
        // The old copy is set aside, not deleted, until the new one is in place.
        val kept = File(presetsDir, base).takeIf { replace && it.isDirectory }?.let { old ->
            File(presetsDir, ".$base.replaced").also { it.deleteRecursively(); check(old.renameTo(it)) { "Unable to replace preset" } }
        }
        var cleanName = base
        // A copy of "SkyNet (2)" is "SkyNet (3)", not "SkyNet (2) (2)".
        val numbered = Regex("^(.*) \\((\\d{1,3})\\)$").find(base)
        val stem = numbered?.groupValues?.get(1) ?: base
        var suffix = numbered?.groupValues?.get(2)?.toInt()?.plus(1) ?: 2
        val existing = listAllPresetNames()
        while (containsIgnoreCase(existing, cleanName) || File(presetsDir, cleanName).exists() || packageFile(cleanName).exists()) {
            cleanName = "$stem ($suffix)"
            suffix++
        }
        val presetFolder = File(presetsDir, cleanName)
        try {
            check(presetFolder.mkdirs()) { "Unable to create preset folder" }
            copySanitizedXmlFiles(source, presetFolder, behaviorLabels)
            FrameManager.copyPortableState(source, presetFolder)
            // A shared preset may carry its ASCII art and an image wallpaper; both were checked when it was unpacked.
            copyAscii(File(source, ASCII_FILE), File(presetFolder, ASCII_FILE))
            if (kept != null) PresetWallpaper.remove(cleanName)
            File(source, SHARED_WALLPAPER_ENTRY).takeIf { it.isFile }?.let { saveWallpaper(cleanName, it.readBytes()) }
            kept?.deleteRecursively()
            return cleanName
        } catch (error: Exception) {
            presetFolder.deleteRecursively()
            if (kept != null) kept.renameTo(File(presetsDir, base)) else PresetWallpaper.remove(cleanName)
            throw error
        }
    }

    /**
     * What a saved preset can hold. COLOURS: every theme and suggestion colour. LOOK: fonts, borders, status rows,
     * frames and effects such as cyberdeck and the CRT filter. MODE: the launcher mode and layout. MONO: Mono's colours
     * and panels. BEHAVIOUR: everything else in behavior.xml. WALLPAPER: the wallpaper.
     */
    enum class Part { COLOURS, LOOK, MODE, MONO, BEHAVIOUR, WALLPAPER }

    private val MODE_SETTINGS: Set<XMLPrefsSave> = setOf(Behavior.launcher_mode, Behavior.search_only_mode, Behavior.orientation,
        Behavior.duo_mode, Behavior.duo_swap_top_panes)
    private val MONO_SETTINGS: Set<XMLPrefsSave> = setOf(Behavior.mono_preset, Behavior.mono_ink_color, Behavior.mono_paper_color,
        Behavior.mono_layout, Behavior.mono_layout_style, Behavior.mono_padding_top, Behavior.mono_padding_bottom)
    private val LOOK_BEHAVIOR: Set<XMLPrefsSave> = setOf(Behavior.enable_cyberdeck_mode, Behavior.enable_crt_filter,
        Behavior.ascii_animation, Behavior.ascii_animation_frame_delay_ms, Behavior.ascii_animation_max_file_kb,
        Behavior.ascii_effect, Behavior.ascii_effect_speed, Behavior.ascii_effect_loop_seconds)
    /** What the picker for sharing starts with: how the home screen reads, never how its owner uses the phone. */
    private val SHARED_BY_DEFAULT: Set<XMLPrefsSave> = LOOK_BEHAVIOR + setOf(
        Behavior.status_time_format, Behavior.output_time_format, Behavior.time_format_separator,
        Behavior.device_format, Behavior.ram_format, Behavior.battery_format, Behavior.storage_format,
        Behavior.network_info_format, Behavior.session_info_format, Behavior.weather_format,
        Behavior.unlock_counter_format, Behavior.unlock_time_divider, Behavior.unlock_time_order, Behavior.not_available_text,
        Behavior.battery_progress_bar, Behavior.battery_progress_bar_symbol, Behavior.battery_progress_bar_length,
        Behavior.input_format, Behavior.output_format, Behavior.output_header_mode, Behavior.output_tray_mode,
        Behavior.app_launch_format, Behavior.app_installed_format, Behavior.app_updated_format, Behavior.app_uninstalled_format,
        Behavior.alias_content_format, Behavior.show_module_dock, Behavior.show_tmux_workspace_button,
        Behavior.show_android_widget_drawer_button, Behavior.tui_notification_time_text_color, Behavior.tui_notification_input_text_color)

    /**
     * The user's own value for [setting], or its default. Mono mode stands in its own colours, font and borders for
     * the user's while it is on; a preset keeps the user's, so it does not come back two-coloured in another mode.
     */
    private fun own(setting: XMLPrefsSave): String? =
        LauncherSettings.raw(setting)?.takeIf { it.isNotEmpty() } ?: setting.defaultValue()

    /** Saves the current setup as preset [name], with only the [parts] chosen; the rest is left out of it. */
    @Throws(Exception::class)
    fun save(context: Context, name: kotlin.String, parts: Set<Part> = Part.entries.toSet()): PresetWallpaper.Saved {
        val cleanName = cleanPresetPackageName(name)
        require(!isBuiltInPreset(cleanName)) { "\"$cleanName\" is a built-in preset; pick another name" }
        val presetFolder: File = File(presetsDir, cleanName)
        check(!(!presetFolder.exists() && !presetFolder.mkdirs())) { context.getString(R.string.manager_presetmanager_unable_to_create_preset_folder_4e6c1) }

        // Theme and suggestions files are what make a folder a preset, so they stay, empty when colours are left out.
        val colours = Part.COLOURS in parts
        // A local preset keeps every value this build accepts, notes headers included; sharing sanitises separately.
        val local: (XMLPrefsSave, String) -> Boolean = ::validSetting
        writeXml(File(presetFolder, XMLPrefsRoot.THEME.path), XMLPrefsRoot.THEME, if (colours) SHAREABLE_THEME else emptyArray(), local)
        writeXml(File(presetFolder, XMLPrefsRoot.SUGGESTIONS.path), XMLPrefsRoot.SUGGESTIONS, if (colours) SHAREABLE_SUGGESTIONS else emptyArray(), local)
        val ui = File(presetFolder, XMLPrefsRoot.UI.path)
        if (Part.LOOK in parts) writeXml(ui, XMLPrefsRoot.UI, SHAREABLE_UI, local) else ui.delete()
        saveBehavior(File(Tuils.getFolder(), XMLPrefsRoot.BEHAVIOR.path), File(presetFolder, XMLPrefsRoot.BEHAVIOR.path), parts)
        val frames = File(presetFolder, "frames")
        if (Part.LOOK in parts) FrameManager.copyCurrentTo(context, presetFolder) else if (frames.exists()) Tuils.delete(frames)
        writeText(File(presetFolder, PARTS_FILE), parts.joinToString(",") { it.name })
        // The ASCII art travels with the look.
        val art = File(presetFolder, ASCII_FILE)
        if (Part.LOOK in parts) copyAscii(File(Tuils.getFolder(), ASCII_FILE), art) else art.delete()
        if (Part.WALLPAPER !in parts) {
            PresetWallpaper.remove(cleanName)
            return PresetWallpaper.Saved.NONE
        }
        return runCatching { PresetWallpaper.capture(context, cleanName) }.getOrDefault(PresetWallpaper.Saved.UNKNOWN)
    }

    /**
     * The behaviour settings for the chosen [parts]. With every part the active file is copied whole, as a local
     * preset always has; otherwise only the settings of the chosen parts are written, and none at all removes the file.
     */
    internal fun saveBehavior(source: File, destination: File, parts: Set<Part>) {
        val grouped = listOf(Part.MODE to MODE_SETTINGS, Part.MONO to MONO_SETTINGS, Part.LOOK to LOOK_BEHAVIOR)
        if (grouped.all { it.first in parts } && Part.BEHAVIOUR in parts) return copyLocalBehavior(source, destination)
        val left = grouped.filter { it.first !in parts }.flatMap { it.second }.toSet()
        val kept = grouped.filter { it.first in parts }.flatMap { it.second }.toSet()
        val wanted = Behavior.entries.filter { if (Part.BEHAVIOUR in parts) it !in left else it in kept }
        if (wanted.isEmpty() || !source.isFile) { destination.delete(); return }
        val values = readAllowed(source, XMLPrefsRoot.BEHAVIOR, wanted.toTypedArray()) { _, _ -> true }
        writeText(destination, xml(XMLPrefsRoot.BEHAVIOR, wanted.toTypedArray(), { values[it] }, { _, _ -> true }, useCurrentMode = false))
    }

    internal fun copyLocalBehavior(source: File, destination: File) {
        require(source.isFile) { "Active behavior settings are missing" }
        source.copyTo(destination, overwrite = true)
    }

    /** A wallpaper downloaded with a community preset; set when that preset is applied. */
    fun wallpaperFile(name: kotlin.String): File =
        File(File(Tuils.getFolder(), "preset-wallpapers"), cleanPresetPackageName(name))

    internal fun saveWallpaper(name: kotlin.String, bytes: ByteArray) {
        // Same as every other way a preset gets an image: scaled down if huge, and no stale live wallpaper left
        // beside it to win over the new image.
        val fitted = PresetWallpaper.fit(bytes) ?: throw IllegalArgumentException("The preset's wallpaper is not an image")
        PresetWallpaper.remove(name)
        val file = wallpaperFile(name)
        check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs()) { "Unable to store the preset wallpaper" }
        file.writeBytes(fitted)
    }

    /** Gives saved preset [name] its own ASCII art, which applying the look then brings. */
    internal fun saveAscii(name: kotlin.String, bytes: ByteArray) {
        require(bytes.size in 1..MAX_ASCII_BYTES) { "The preset's ASCII art is too large" }
        File(getSavedPresetFolder(name), ASCII_FILE).writeBytes(bytes)
    }

    /** Sets the preset's own wallpaper, if it has one. */
    fun applyWallpaper(context: Context, name: kotlin.String) = PresetWallpaper.apply(context, name)

    /** What applying a preset did: the parts it replaced and the settings it had to leave out. */
    data class ApplyResult(val parts: Set<Part>, val skipped: List<String>)

    /** Parts whose every setting is replaced: what the preset leaves out goes back to its default. */
    private val REPLACED_PARTS = setOf(Part.COLOURS, Part.LOOK, Part.MODE, Part.MONO)
    private const val PARTS_FILE = "parts.txt"
    private val NEVER_SAVED_BEFORE_900: Set<XMLPrefsSave> = setOf(Ui.notes_header, Ui.notes_footer, Ui.notes_divider,
        Ui.font_file, Ui.username, Ui.deviceName)
    private const val UNDO_FOLDER = ".preset-undo"
    internal const val ASCII_FILE = "ascii.txt"
    private const val ASCII_ABSENT = "ascii.absent"
    /** The id of the site preset a saved preset was downloaded from. */
    private const val SOURCE_FILE = "source.txt"
    /** A shared preset's image wallpaper inside the package. */
    internal const val SHARED_WALLPAPER_ENTRY = "wallpaper"
    internal const val MAX_ASCII_BYTES = 256 * 1024

    /** Copies ASCII art [from] to [to], or removes [to] when there is none. */
    private fun copyAscii(from: File, to: File) {
        if (!from.isFile || from.length() > MAX_ASCII_BYTES) { to.delete(); return }
        from.copyTo(to, overwrite = true)
    }

    /** The settings a part covers. [own] is the user's own snapshot (undo), which also holds the font and names. */
    private fun settingsOf(part: Part, own: Boolean = false): List<XMLPrefsSave> = when (part) {
        Part.COLOURS -> Theme.entries + Suggestions.entries
        Part.LOOK -> (if (own) XMLPrefsRoot.UI.enums.filter { it != Ui.auto_color_pick } else SHAREABLE_UI.toList()) + LOOK_BEHAVIOR
        Part.MODE -> MODE_SETTINGS.toList()
        Part.MONO -> MONO_SETTINGS.toList()
        Part.BEHAVIOUR -> Behavior.entries.filter { it !in MODE_SETTINGS && it !in MONO_SETTINGS && it !in LOOK_BEHAVIOR }
        Part.WALLPAPER -> emptyList()
    }

    /**
     * The parts a saved preset holds: written beside it since Build 900; for older and downloaded presets, worked
     * out from its files. Explicit parts also clear what the preset left empty (frames); inferred ones do not.
     */
    internal fun partsOf(folder: File): Pair<Set<Part>, Boolean> {
        val listed = File(folder, PARTS_FILE)
        if (listed.isFile) {
            val parts = listed.readText().split(',').mapNotNull { name -> Part.entries.firstOrNull { it.name == name.trim() } }.toSet()
            return parts to true
        }
        val parts = LinkedHashSet<Part>()
        val theme = File(folder, XMLPrefsRoot.THEME.path)
        if (theme.isFile && runCatching { parseXml(theme).documentElement.getElementsByTagName("*").length > 0 }.getOrDefault(false)) parts += Part.COLOURS
        if (File(folder, XMLPrefsRoot.UI.path).isFile || File(folder, "frames").isDirectory) parts += Part.LOOK
        val behavior = File(folder, XMLPrefsRoot.BEHAVIOR.path)
        if (behavior.isFile) {
            val labels = runCatching { readAllowed(behavior, XMLPrefsRoot.BEHAVIOR, Behavior.entries.toTypedArray()) { _, _ -> true }.keys }.getOrDefault(emptySet())
            if (labels.any { it in MODE_SETTINGS }) parts += Part.MODE
            if (labels.any { it in MONO_SETTINGS }) parts += Part.MONO
            if (labels.any { it !in MODE_SETTINGS && it !in MONO_SETTINGS && it !in LOOK_BEHAVIOR }) parts += Part.BEHAVIOUR
        }
        if (runCatching { PresetWallpaper.has(folder.name) }.getOrDefault(false)) parts += Part.WALLPAPER
        return parts to false
    }

    private fun validSetting(setting: XMLPrefsSave, value: String): Boolean =
        ohi.andre.consolelauncher.managers.settings.SettingsValidation.error(setting, value) == null

    /**
     * Applies preset [name]. Each part it holds replaces that part of the current setup whole, so nothing from the
     * last preset is left mixed in; parts it does not hold are left as they are. The setup before is kept for
     * [undo]. Values this build does not accept are left out and listed in the result, never half-applied.
     */
    /** The parts preset [name] can apply: what it holds, or colours alone for a built-in one. */
    fun partsFor(name: kotlin.String): Set<Part> {
        val cleanName = cleanPresetPackageName(name)
        val folder = File(presetsDir, cleanName)
        if (!folder.isDirectory && packageFile(cleanName).isFile) importPackage(cleanName)
        if (folder.isDirectory) return partsOf(folder).first
        if (isBuiltInPreset(cleanName)) return setOf(Part.COLOURS)
        throw IllegalArgumentException("Preset not found")
    }

    /** Things to know before applying preset [name]. */
    fun warningsFor(context: Context, name: kotlin.String): List<kotlin.String> {
        val warnings = ArrayList<kotlin.String>()
        if (isBuiltInPreset(cleanPresetPackageName(name))) warnings += context.getString(R.string.preset_warning_colours_only)
        // Mono draws in its own ink and paper: the colours are saved, but only show outside Mono.
        if (ohi.andre.consolelauncher.managers.settings.MonoMode.active()) warnings += context.getString(R.string.preset_warning_mono)
        if (runCatching { PresetWallpaper.isLive(cleanPresetPackageName(name)) }.getOrDefault(false))
            warnings += context.getString(R.string.preset_warning_live_wallpaper)
        return warnings
    }

    /** Behaviour settings a shared preset carries for [parts]: the user's [picked] ones plus whole Mode and Mono. */
    fun shareLabels(parts: Set<Part>, picked: Set<kotlin.String>?): Set<kotlin.String>? {
        val labels = LinkedHashSet<kotlin.String>()
        if (Part.BEHAVIOUR in parts) picked?.let { labels.addAll(it) }
        if (Part.LOOK in parts) LOOK_BEHAVIOR.mapNotNullTo(labels) { it.label() }
        if (Part.MODE in parts) MODE_SETTINGS.mapNotNullTo(labels) { it.label() }
        if (Part.MONO in parts) MONO_SETTINGS.mapNotNullTo(labels) { it.label() }
        return labels.takeIf { it.isNotEmpty() }
    }

    @Throws(Exception::class)
    fun apply(name: kotlin.String, only: Set<Part>? = null): ApplyResult = synchronized(ohi.andre.consolelauncher.managers.settings.SettingsFiles.lock) {
        val cleanName = cleanPresetPackageName(name)
        var presetFolder: File = File(presetsDir, cleanName)
        if (!presetFolder.isDirectory()) {
            val packageFile = packageFile(cleanName)
            if (packageFile.isFile()) {
                importPackage(cleanName)
                presetFolder = File(presetsDir, cleanName)
            }
        }

        if (!presetFolder.isDirectory()) {
            if (isBuiltInPreset(cleanName)) {
                if (only != null && Part.COLOURS !in only) return@synchronized ApplyResult(emptySet(), emptyList())
                snapshotForUndo()
                applyBuiltIn(cleanName)
                return@synchronized ApplyResult(setOf(Part.COLOURS), emptyList())
            }
            throw IllegalArgumentException("Preset not found")
        }

        val presetTheme = File(presetFolder, XMLPrefsManager.XMLPrefsRoot.THEME.path)
        val presetSuggestions = File(presetFolder, XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS.path)
        require(!(!presetTheme.isFile() || !presetSuggestions.isFile())) { "Preset is incomplete" }
        val (held, explicit) = partsOf(presetFolder)
        val parts = if (only == null) held else held intersect only
        snapshotForUndo()
        applyFolder(presetFolder, parts, explicit, own = false)
    }

    /** Puts back the setup from before the last preset apply or reset. Running it again swaps back. */
    @Throws(Exception::class)
    fun undo(): ApplyResult = synchronized(ohi.andre.consolelauncher.managers.settings.SettingsFiles.lock) {
        val undo = File(Tuils.getFolder(), UNDO_FOLDER)
        require(File(undo, PARTS_FILE).isFile) { "Nothing to undo" }
        val swap = File(Tuils.getFolder(), "$UNDO_FOLDER-next")
        swap.deleteRecursively()
        snapshotTo(swap)
        try {
            val result = applyFolder(undo, partsOf(undo).first, explicit = true, own = true)
            undo.deleteRecursively()
            check(swap.renameTo(undo)) { "Unable to keep the undo copy" }
            return@synchronized result
        } finally { swap.deleteRecursively() }
    }

    /**
     * Sets [parts] back to Re:TUI's defaults. The setup before is kept for [undo]; with [keepUndo] the copy from the
     * apply just before stays, so one undo takes back both. Settings in [keep] are left as they are.
     */
    @Throws(Exception::class)
    fun reset(parts: Set<Part>, keepUndo: Boolean = false, keep: Set<XMLPrefsSave> = emptySet()): ApplyResult = synchronized(ohi.andre.consolelauncher.managers.settings.SettingsFiles.lock) {
        if (!keepUndo) snapshotForUndo()
        val empty = File.createTempFile(".preset-reset-", ".tmp", Tuils.getFolder())
        check(empty.delete() && empty.mkdir())
        try { applyFolder(empty, parts, explicit = true, own = false, resetting = true, keep = keep) } finally { empty.deleteRecursively() }
    }

    /** The pane arrangement a "default layout" offer leaves as the user set it. */
    val LAYOUT_KEPT: Set<XMLPrefsSave> = setOf(SurfaceBorderOption.unified_status_border, SurfaceBorderOption.unified_pane_top)

    /** Whether a Look reset would change any setting but [keep], that is, the layout is not Re:TUI's default one. */
    fun lookDiffersFromDefaults(keep: Set<XMLPrefsSave> = emptySet()): Boolean =
        changesForParts(File(Tuils.getFolder(), ".preset-no-folder"), setOf(Part.LOOK), explicit = true, own = false, resetting = true)
            .any { (setting, value) -> setting !in keep && value.orEmpty() != ohi.andre.consolelauncher.managers.settings.LauncherSettings.raw(setting).orEmpty() }

    private fun snapshotForUndo() {
        val undo = File(Tuils.getFolder(), UNDO_FOLDER)
        undo.deleteRecursively()
        snapshotTo(undo)
    }

    /** The current setup, every part but the wallpaper, as a preset folder. */
    private fun snapshotTo(folder: File) {
        check(folder.mkdirs()) { "Unable to keep the undo copy" }
        for (root in arrayOf(XMLPrefsRoot.THEME, XMLPrefsRoot.SUGGESTIONS, XMLPrefsRoot.UI, XMLPrefsRoot.BEHAVIOR)) {
            val live = File(Tuils.getFolder(), root.path)
            val target = File(folder, root.path)
            if (live.isFile) live.copyTo(target, overwrite = true) else writeText(target, "<${root.name}/>")
        }
        XMLPrefsManager.settingsContext?.let { runCatching { FrameManager.copyCurrentTo(it, folder) } }
        val art = File(Tuils.getFolder(), ASCII_FILE)
        if (art.isFile) art.copyTo(File(folder, ASCII_FILE)) else writeText(File(folder, ASCII_ABSENT), "")
        writeText(File(folder, PARTS_FILE), listOf(Part.COLOURS, Part.LOOK, Part.MODE, Part.MONO, Part.BEHAVIOUR).joinToString(",") { it.name })
    }

    /** An empty reset supplies defaults for every selected part, including additive Behaviour. */
    internal fun changesForParts(folder: File, parts: Set<Part>, explicit: Boolean, own: Boolean, resetting: Boolean,
                                skipped: MutableList<String> = ArrayList()): Map<XMLPrefsSave, String?> {
        val accept: (XMLPrefsSave, String) -> Boolean = { setting, value -> validSetting(setting, value) }
        fun read(root: XMLPrefsRoot, settings: Array<out XMLPrefsSave>): Map<XMLPrefsSave, String> {
            val file = File(folder, root.path)
            return if (file.isFile) readAllowed(file, root, settings) { _, _ -> true } else emptyMap()
        }
        val uiSettings = if (own) XMLPrefsRoot.UI.enums.toTypedArray() else SHAREABLE_UI
        val values = HashMap<XMLPrefsSave, String>()
        values.putAll(read(XMLPrefsRoot.THEME, Theme.entries.toTypedArray()))
        values.putAll(read(XMLPrefsRoot.SUGGESTIONS, Suggestions.entries.toTypedArray()))
        values.putAll(read(XMLPrefsRoot.UI, uiSettings))
        values.putAll(read(XMLPrefsRoot.BEHAVIOR, Behavior.entries.toTypedArray()))

        val changes = linkedMapOf<XMLPrefsSave, String?>()
        for (part in parts) {
            val replaced = resetting || part in REPLACED_PARTS
            val settings = settingsOf(part, own)
            val resetFont = resetting && part == Part.LOOK
            for (setting in if (resetFont) settings + Ui.font_file else settings) {
                val value = values[setting]
                when {
                    value != null && accept(setting, value) -> changes[setting] = value
                    value != null -> { skipped += setting.label().orEmpty(); if (replaced) changes[setting] = setting.defaultValue().orEmpty() }
                    // A preset saved before Build 900 never held these (they were filtered out), so its silence
                    // does not mean "default": keep the user's own.
                    replaced && !explicit && setting in NEVER_SAVED_BEFORE_900 -> Unit
                    replaced -> changes[setting] = setting.defaultValue().orEmpty()
                }
            }
        }
        if (Part.COLOURS in parts) changes[Ui.auto_color_pick] =
            if (own) values[Ui.auto_color_pick] ?: Ui.auto_color_pick.defaultValue().orEmpty() else "false"
        // Defaults are always accepted; anything else that slipped through is dropped rather than failing the lot.
        changes.entries.removeAll { (setting, value) -> !validSetting(setting, value.orEmpty()) && skipped.add(setting.label().orEmpty()) }

        return changes
    }

    private fun applyFolder(folder: File, parts: Set<Part>, explicit: Boolean, own: Boolean,
                            resetting: Boolean = false, keep: Set<XMLPrefsSave> = emptySet()): ApplyResult {
        val skipped = ArrayList<String>()
        val changes = changesForParts(folder, parts, explicit, own, resetting, skipped).filterKeys { it !in keep }
        val root = Tuils.getFolder()
        val art = File(folder, ASCII_FILE)
        val liveArt = File(root, ASCII_FILE)
        val staging = File.createTempFile(".settings-preset-", ".tmp", root)
        check(staging.delete() && staging.mkdir())
        try {
            val files = linkedMapOf<File, File?>()
            if (Part.LOOK in parts) {
                val frames = FrameManager.stagePortableState(folder, staging)
                    ?: if (explicit) FrameManager.stageDefaultState(staging) else null
                if (frames != null) files[File(root, "frames")] = frames
                when {
                    resetting -> {
                        val defaults = ohi.andre.consolelauncher.managers.status.AsciiAnimationManager.DEFAULT_ART
                        if (!liveArt.isFile || liveArt.length() != defaults.length.toLong() || liveArt.readText() != defaults) {
                            if (liveArt.isFile) {
                                // Keep custom art after the next preset action replaces the undo snapshot.
                                val backup = File.createTempFile("ascii-reset-", ".txt.bak", root)
                                try { liveArt.copyTo(backup, overwrite = true) }
                                catch (failure: Exception) { backup.delete(); throw failure }
                            }
                            files[liveArt] = File(staging, ASCII_FILE).apply { writeText(defaults) }
                        }
                    }
                    own && art.isFile -> files[liveArt] = art
                    own && File(folder, ASCII_ABSENT).isFile && liveArt.isFile -> files[liveArt] = null
                }
            }
            LauncherSettings.applyChangesWithFiles(null, changes, files)
            if (liveArt in files) ohi.andre.consolelauncher.LauncherActivity.previewIfRunning()
        } finally { staging.deleteRecursively() }
        // An ordinary preset only changes ASCII when it supplies art. Keep the old art beside it.
        if (!own && !resetting && Part.LOOK in parts && art.isFile && art.length() <= MAX_ASCII_BYTES) {
            if (liveArt.isFile && liveArt.readBytes().contentEquals(art.readBytes()).not())
                liveArt.copyTo(File(root, "$ASCII_FILE.bak"), overwrite = true)
            art.copyTo(liveArt, overwrite = true)
            ohi.andre.consolelauncher.LauncherActivity.previewIfRunning()
        }
        return ApplyResult(parts, skipped.distinct())
    }

    @Throws(Exception::class)
    fun exportPackage(name: kotlin.String): File {
        val cleanName = cleanPresetPackageName(name)
        val presetFolder: File = File(presetsDir, cleanName)
        require(presetFolder.isDirectory()) { "Preset not found" }

        val presetTheme = File(presetFolder, XMLPrefsManager.XMLPrefsRoot.THEME.path)
        val presetSuggestions = File(presetFolder, XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS.path)
        require(!(!presetTheme.isFile() || !presetSuggestions.isFile())) { "Preset is incomplete" }

        val out = packageFile(cleanName)
        val zip = ZipOutputStream(BufferedOutputStream(FileOutputStream(out, false)))
        try {
            addTextEntry(zip, MANIFEST_FILE, manifest())
            addTextEntry(zip, XMLPrefsManager.XMLPrefsRoot.THEME.path, sanitizeShareableXml(presetTheme, XMLPrefsRoot.THEME))
            addTextEntry(zip, XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS.path, sanitizeShareableXml(presetSuggestions, XMLPrefsRoot.SUGGESTIONS))
            val presetUi = File(presetFolder, XMLPrefsManager.XMLPrefsRoot.UI.path)
            if (presetUi.isFile) addTextEntry(zip, XMLPrefsManager.XMLPrefsRoot.UI.path, sanitizeShareableXml(presetUi, XMLPrefsRoot.UI))
            val presetBehavior = File(presetFolder, XMLPrefsManager.XMLPrefsRoot.BEHAVIOR.path)
            if (presetBehavior.isFile) addTextEntry(zip, XMLPrefsManager.XMLPrefsRoot.BEHAVIOR.path, sanitizeShareableXml(presetBehavior, XMLPrefsRoot.BEHAVIOR))
            // An image wallpaper travels with the package; live wallpaper settings stay with local presets.
            PresetWallpaper.image(cleanName).takeIf { it.isFile }?.let { image ->
                zip.putNextEntry(ZipEntry(WALLPAPER_ENTRY)); image.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        } finally {
            zip.close()
        }
        return out
    }

    @Throws(Exception::class)
    fun importPackage(name: kotlin.String) {
        val cleanName = cleanPresetPackageName(name)
        val packageFile = packageFile(cleanName)
        require(packageFile.isFile()) { "Preset package not found" }
        importPackageFile(cleanName, packageFile)
    }

    @Throws(Exception::class)
    fun exportPackage(context: Context, packageFile: File, uri: Uri) {
        require(packageFile.isFile()) { context.getString(R.string.manager_presetmanager_preset_package_not_found_7f90e) }

        val `in`: InputStream = BufferedInputStream(FileInputStream(packageFile))
        val destination = context.getContentResolver().openOutputStream(uri, "w")
        if (destination == null) {
            `in`.close()
            throw IllegalArgumentException(context.getString(R.string.manager_presetmanager_unable_to_open_export_destination_bd05d))
        }
        val out: OutputStream = BufferedOutputStream(destination)
        try {
            copyStream(`in`, out)
        } finally {
            `in`.close()
            out.close()
        }
    }

    @Throws(Exception::class)
    private fun importPackageFile(cleanName: kotlin.String, packageFile: File?) {
        val tempFolder: File = File(presetsDir, "." + cleanName + ".importing")
        if (tempFolder.exists()) {
            Tuils.delete(tempFolder)
        }
        check(tempFolder.mkdirs()) { "Unable to create import folder" }

        try {
            extractPackage(packageFile, tempFolder)
            validatePresetFolder(tempFolder)

            // A legacy package only fills a preset that does not exist yet; it never merges into a saved one.
            val presetFolder: File = File(presetsDir, cleanName)
            check(!presetFolder.exists()) { "Preset already exists" }
            check(presetFolder.mkdirs()) { "Unable to create preset folder" }

            copySanitizedXmlFiles(tempFolder, presetFolder, null)
            FrameManager.copyPortableState(tempFolder, presetFolder)
            File(tempFolder, WALLPAPER_ENTRY).takeIf { it.isFile }?.let { image ->
                PresetWallpaper.fit(image.readBytes())?.let { saveWallpaper(cleanName, it) }
            }
        } finally {
            Tuils.delete(tempFolder)
        }
    }

    @Throws(Exception::class)
    private fun copyStream(`in`: InputStream, out: OutputStream) {
        val buffer = ByteArray(4096)
        var read: Int
        var total = 0
        while ((`in`.read(buffer).also { read = it }) != -1) {
            total += read
            require(total <= MAX_ENTRY_BYTES * PRESET_XML_FILES.size + 64 * 1024) { "Preset package file too large" }
            out.write(buffer, 0, read)
        }
        out.flush()
    }

    internal fun shareableXml(root: XMLPrefsRoot): String =
        xml(root, shareableValues(root), ::own)

    internal fun shareableUiXml(): String = shareableXml(XMLPrefsRoot.UI)

    internal fun shareableBehaviorXml(): String = shareableXml(XMLPrefsRoot.BEHAVIOR)

    internal fun defaultShareableBehaviorLabels(): Set<String> =
        SHARED_BY_DEFAULT.mapNotNull { it.label() }.toSet()

    /** A setting a shared preset can carry, the part that carries it, and its value in the current setup or saved preset. */
    internal class Shareable(val part: Part, val setting: XMLPrefsSave, val value: String)

    /** Every setting sharing can carry, for its search. */
    internal fun shareableSettings(presetName: String?): List<Shareable> {
        val saved = presetName?.takeIf { it.isNotBlank() }?.let { name ->
            val folder = getSavedPresetFolder(name)
            listOf(XMLPrefsRoot.THEME to SHAREABLE_THEME, XMLPrefsRoot.SUGGESTIONS to SHAREABLE_SUGGESTIONS,
                XMLPrefsRoot.UI to SHAREABLE_UI, XMLPrefsRoot.BEHAVIOR to Behavior.entries.toTypedArray())
                .filter { File(folder, it.first.path).isFile }
                .flatMap { (root, settings) -> readAllowed(File(folder, root.path), root, settings) { _, _ -> true }.entries }
                .associate { it.key to it.value }
        }
        return Part.entries.flatMap { part -> settingsOf(part).mapNotNull { setting ->
            if (ohi.andre.consolelauncher.managers.settings.SettingsMap.retired(setting)) return@mapNotNull null
            val value = if (saved != null) saved[setting] ?: return@mapNotNull null else own(setting).orEmpty()
            Shareable(part, setting, value)
        } }
    }

    internal fun shareableBehaviorValues(presetName: String?): Map<Behavior, String> {
        if (presetName.isNullOrBlank()) {
            return Behavior.entries.associateWith { own(it).orEmpty() }
        }
        val file = File(getSavedPresetFolder(presetName), XMLPrefsRoot.BEHAVIOR.path)
        if (!file.isFile) return emptyMap()
        val known = Behavior.entries.associateBy { it.label() }
        val document = parseXml(file)
        val root = document.documentElement
        require(root?.nodeName == XMLPrefsRoot.BEHAVIOR.name) { "Invalid preset XML: ${file.name}" }
        XMLPrefsManager.migrateRootValues(document, root, XMLPrefsRoot.BEHAVIOR)
        val values = LinkedHashMap<Behavior, String>()
        for (index in 0 until root.childNodes.length) {
            val node = root.childNodes.item(index)
            val setting = known[XMLPrefsManager.canonicalSettingLabel(XMLPrefsRoot.BEHAVIOR, node.nodeName)]
                ?: continue
            val value = node.attributes?.getNamedItem(XMLPrefsManager.VALUE_ATTRIBUTE)?.nodeValue ?: continue
            require(values.put(setting, value) == null) { "Duplicate preset setting: ${setting.label()}" }
        }
        return values
    }

    internal fun shareableBehaviorXml(selectedLabels: Set<String>): String {
        val settings = selectedBehaviorSettings(selectedLabels)
        return xml(XMLPrefsRoot.BEHAVIOR, settings, ::own, ::isSelectedBehaviorValue)
    }

    internal fun sanitizeSelectedBehaviorXml(file: File, selectedLabels: Set<String>): String {
        val values = selectedBehaviorSettings(selectedLabels)
        return sanitizeXml(file, XMLPrefsRoot.BEHAVIOR, values, ::isSelectedBehaviorValue)
    }

    internal fun sanitizeShareableXml(file: File, root: XMLPrefsRoot): String {
        val values = shareableValues(root)
        return sanitizeXml(file, root, values, ::isShareableValue)
    }

    private fun sanitizeXml(
        file: File,
        root: XMLPrefsRoot,
        values: Array<out XMLPrefsSave>,
        validator: (XMLPrefsSave, String) -> Boolean
    ): String {
        val allowed = values.associateBy { it.label() }
        val parsed = LinkedHashMap<XMLPrefsSave, String>()
        val document = parseXml(file)
        require(document.documentElement?.nodeName == root.name) { "Invalid preset XML: ${file.name}" }
        XMLPrefsManager.migrateRootValues(document, document.documentElement, root)
        val children = document.documentElement.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
            val setting = allowed[XMLPrefsManager.canonicalSettingLabel(root, node.nodeName)] ?: continue
            val value = node.attributes?.getNamedItem(XMLPrefsManager.VALUE_ATTRIBUTE)?.nodeValue ?: continue
            if (!validator(setting, value)) continue
            require(parsed.put(setting, value) == null) { "Duplicate preset setting: ${setting.label()}" }
        }
        return xml(root, values, { parsed[it] }, validator, useCurrentMode = false)
    }

    internal fun readAllowed(
        file: File,
        rootType: XMLPrefsRoot,
        values: Array<out XMLPrefsSave>,
        validator: (XMLPrefsSave, String) -> Boolean = ::isShareableValue
    ): Map<XMLPrefsSave, String> {
        validateXmlRoot(file, rootType.name)
        val document = parseXml(file)
        val root = document.documentElement
        XMLPrefsManager.migrateRootValues(document, root, rootType)
        val result = LinkedHashMap<XMLPrefsSave, String>()
        val allowed = values.associateBy { it.label() }
        val children = root.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            val setting = allowed[node.nodeName] ?: continue
            val value = node.attributes?.getNamedItem(XMLPrefsManager.VALUE_ATTRIBUTE)?.nodeValue ?: continue
            if (!validator(setting, value)) continue
            result[setting] = value
        }
        return result
    }

    private fun shareableValues(root: XMLPrefsRoot): Array<out XMLPrefsSave> = when (root) {
        XMLPrefsRoot.THEME -> SHAREABLE_THEME
        XMLPrefsRoot.SUGGESTIONS -> SHAREABLE_SUGGESTIONS
        XMLPrefsRoot.UI -> SHAREABLE_UI
        XMLPrefsRoot.BEHAVIOR -> SHAREABLE_BEHAVIOR
        else -> throw IllegalArgumentException("Unsupported shareable configuration")
    }

    private fun isShareableValue(setting: XMLPrefsSave, value: String): Boolean {
        if (value.length > 128 && setting != Behavior.mono_layout) return false
        return when (setting.type()) {
            XMLPrefsSave.BOOLEAN -> value == "true" || value == "false"
            XMLPrefsSave.INTEGER -> if (StatusRowResolver.isStatusIndex(setting)) {
                DECIMAL_VALUE.matches(value)
            } else {
                value.toIntOrNull()?.let { it in -100_000..100_000 } == true
            }
            XMLPrefsSave.COLOR -> value.isEmpty() || COLOR_VALUE.matches(value)
            XMLPrefsSave.AUTO_COLOR -> value.equals("auto", true) || COLOR_VALUE.matches(value)
            XMLPrefsSave.TEXT -> when (setting) {
                Ui.input_prefix, Ui.input_root_prefix -> value == "%n" || SAFE_PROMPT_PREFIX.matches(value)

                Behavior.time_format_separator, Behavior.battery_progress_bar_symbol,
                Behavior.unlock_time_divider -> value == "%n" || SAFE_PUNCTUATION.matches(value)

                Ui.keyboard_visible_margin_override -> value.isEmpty() || FOUR_NUMBERS.matches(value)

                Ui.display_margin_top_section, Ui.display_margin_bottom_section,
                Ui.display_margin_landscape_mm, Ui.status_lines_margins,
                Ui.output_field_margins, Ui.input_field_margins, Ui.input_area_margins,
                Ui.toolbar_margins, Ui.suggestions_area_margin,
                Suggestions.suggestions_spaces -> FOUR_NUMBERS.matches(value)

                Ui.shadow_params -> THREE_NUMBERS.matches(value)
                Ui.dashed_border_stroke_width, Suggestions.suggestions_deadline ->
                    DECIMAL_VALUE.matches(value)

                Suggestions.noinput_suggestions_order, Suggestions.suggestions_order ->
                    SUGGESTION_ORDER.matches(value)

                Suggestions.hide_suggestions_when_empty -> value in setOf("always", "true", "false")
                Behavior.launcher_mode -> value in LauncherMode.values
                Behavior.mono_preset -> value in ohi.andre.consolelauncher.managers.settings.MonoMode.PRESETS
                Behavior.mono_layout -> SAFE_MONO_LAYOUT.matches(value)
                Behavior.mono_layout_style, Behavior.ascii_effect, Behavior.ascii_effect_speed -> SAFE_WORD.matches(value)
                Behavior.output_tray_mode -> value in setOf("native", "auto", "toggled")
                Behavior.output_header_mode -> value in setOf("normal", "arrows", "none")
                Behavior.weather_temperature_measure -> value in setOf("metric", "imperial", "standard")
                else -> false
            }
            else -> false
        }
    }

    private fun isSelectedBehaviorValue(setting: XMLPrefsSave, value: String): Boolean {
        if (setting !is Behavior || value.length > 4096) return false
        return when (setting.type()) {
            XMLPrefsSave.BOOLEAN -> value == "true" || value == "false"
            XMLPrefsSave.INTEGER -> value.toIntOrNull() != null
            XMLPrefsSave.COLOR -> value.isEmpty() || COLOR_VALUE.matches(value)
            XMLPrefsSave.AUTO_COLOR -> value.equals("auto", true) || COLOR_VALUE.matches(value)
            XMLPrefsSave.TEXT -> true
            else -> false
        }
    }

    private fun selectedBehaviorSettings(labels: Set<String>): Array<Behavior> {
        val known = Behavior.entries.associateBy { it.label() }
        val normalized = labels.flatMap { label ->
            if (label == "time_format") listOf("status_time_format", "output_time_format")
            else listOf(XMLPrefsManager.canonicalSettingLabel(XMLPrefsRoot.BEHAVIOR, label))
        }.toSet()
        require(normalized.all { it in known }) { "Unknown behavior setting selected" }
        return Behavior.entries.filter { it.label() in normalized }.toTypedArray()
    }

    fun applyBuiltIn(name: kotlin.String?): Boolean {
        val cleanName =
            if (name == null) null else name.trim { it <= ' ' }.lowercase(Locale.getDefault())
        if (!isBuiltInPreset(cleanName)) {
            return false
        }

        val colors: MutableMap<Theme, kotlin.String> = HashMap()
        val suggestionColors: MutableMap<Suggestions, kotlin.String> = HashMap()

        val isTransparent: Boolean = LauncherSettings.own(Ui.system_wallpaper).toBoolean()
        // The settings screens work their colours out from background_color, so it is always set, solid; over a
        // wallpaper the home also gets the same colour as a veil.
        fun background(hex: kotlin.String) {
            colors[Theme.background_color] = "#FF$hex"
            if (isTransparent) colors[Theme.wallpaper_overlay_color] = "#B3$hex"
            // Settings panels and dialogs take their background from the terminal header; set the window and
            // header too, or they are see-through. A preset that sets its own (cyberpunk) overrides these below.
            colors[Theme.terminal_window_background_color] = "#CC$hex"
            colors[Theme.terminal_header_background_color] = "#E6$hex"
        }

        when (cleanName) {
            "blue" -> {
                background("001221")
                colors.put(Theme.input_text_color, "#00BFFF")
                colors.put(Theme.output_text_color, "#E0FFFF")
                colors.put(Theme.device_text_color, "#1E90FF")
                colors.put(Theme.enter_icon_color, "#00BFFF")
                colors.put(Theme.toolbar_icon_color, "#00BFFF")
                colors.put(Theme.time_text_color, "#87CEFA")

                suggestionColors.put(Suggestions.apps_background_color, "#0000FF")
                suggestionColors.put(Suggestions.alias_background_color, "#4169E1")
                suggestionColors.put(Suggestions.cmd_background_color, "#00BFFF")
                suggestionColors.put(Suggestions.file_background_color, "#87CEFA")
                suggestionColors.put(Suggestions.song_background_color, "#1E90FF")
            }

            "red" -> {
                background("210000")
                colors.put(Theme.input_text_color, "#FF4500")
                colors.put(Theme.output_text_color, "#FFEBEE")
                colors.put(Theme.device_text_color, "#B71C1C")
                colors.put(Theme.enter_icon_color, "#FF0000")
                colors.put(Theme.toolbar_icon_color, "#FF5252")
                colors.put(Theme.time_text_color, "#FF8A80")

                suggestionColors.put(Suggestions.apps_background_color, "#FF0000")
                suggestionColors.put(Suggestions.alias_background_color, "#DC143C")
                suggestionColors.put(Suggestions.cmd_background_color, "#FF4500")
                suggestionColors.put(Suggestions.file_background_color, "#FA8072")
                suggestionColors.put(Suggestions.song_background_color, "#B22222")
            }

            "green" -> {
                background("001B00")
                colors.put(Theme.input_text_color, "#00FF41")
                colors.put(Theme.output_text_color, "#D5F5E3")
                colors.put(Theme.device_text_color, "#2ECC71")
                colors.put(Theme.enter_icon_color, "#00FF41")
                colors.put(Theme.toolbar_icon_color, "#27AE60")
                colors.put(Theme.time_text_color, "#A9DFBF")

                suggestionColors.put(Suggestions.apps_background_color, "#00FF00")
                suggestionColors.put(Suggestions.alias_background_color, "#32CD32")
                suggestionColors.put(Suggestions.cmd_background_color, "#00FF41")
                suggestionColors.put(Suggestions.file_background_color, "#90EE90")
                suggestionColors.put(Suggestions.song_background_color, "#228B22")
            }

            "pink" -> {
                background("1A0010")
                colors.put(Theme.input_text_color, "#FF69B4")
                colors.put(Theme.output_text_color, "#FCE4EC")
                colors.put(Theme.device_text_color, "#AD1457")
                colors.put(Theme.enter_icon_color, "#FF1493")
                colors.put(Theme.toolbar_icon_color, "#F06292")
                colors.put(Theme.time_text_color, "#F8BBD0")

                suggestionColors.put(Suggestions.apps_background_color, "#FF69B4")
                suggestionColors.put(Suggestions.alias_background_color, "#FF1493")
                suggestionColors.put(Suggestions.cmd_background_color, "#FFB6C1")
                suggestionColors.put(Suggestions.file_background_color, "#FFC0CB")
                suggestionColors.put(Suggestions.song_background_color, "#C71585")
            }

            "bw" -> {
                background("000000")
                colors.put(Theme.input_text_color, "#FFFFFF")
                colors.put(Theme.output_text_color, "#CCCCCC")
                colors.put(Theme.device_text_color, "#AAAAAA")
                colors.put(Theme.enter_icon_color, "#FFFFFF")
                colors.put(Theme.toolbar_icon_color, "#FFFFFF")
                colors.put(Theme.time_text_color, "#FFFFFF")

                suggestionColors.put(Suggestions.apps_background_color, "#FFFFFF")
                suggestionColors.put(Suggestions.alias_background_color, "#EEEEEE")
                suggestionColors.put(Suggestions.cmd_background_color, "#DDDDDD")
                suggestionColors.put(Suggestions.file_background_color, "#CCCCCC")
                suggestionColors.put(Suggestions.song_background_color, "#BBBBBB")

                suggestionColors.put(Suggestions.apps_text_color, "#000000")
                suggestionColors.put(Suggestions.alias_text_color, "#000000")
                suggestionColors.put(Suggestions.cmd_text_color, "#000000")
                suggestionColors.put(Suggestions.file_text_color, "#000000")
                suggestionColors.put(Suggestions.song_text_color, "#000000")
            }

            "cyberpunk" -> {
                background("0D0615")
                colors.put(Theme.input_text_color, "#FCEE09")
                colors.put(Theme.output_text_color, "#00F0FF")
                colors.put(Theme.device_text_color, "#FF003C")
                colors.put(Theme.enter_icon_color, "#FCEE09")
                colors.put(Theme.toolbar_icon_color, "#39FF14")
                colors.put(Theme.time_text_color, "#00F0FF")
                colors.put(Theme.terminal_border_color, "#E6F2F2F2")
                colors.put(Theme.terminal_header_border_color, "#E6F2F2F2")
                colors.put(Theme.terminal_window_background_color, "#CC070711")
                colors.put(Theme.terminal_header_background_color, "#E6070711")
                colors.put(Theme.module_button_background_color, "#66070711")
                colors.put(Theme.module_text_color, "#F2F2F2")

                suggestionColors.put(Suggestions.apps_background_color, "#FF003C")
                suggestionColors.put(Suggestions.alias_background_color, "#FCEE09")
                suggestionColors.put(Suggestions.cmd_background_color, "#00F0FF")
                suggestionColors.put(Suggestions.file_background_color, "#39FF14")
                suggestionColors.put(Suggestions.song_background_color, "#BC00FF")

                suggestionColors.put(Suggestions.alias_text_color, "#000000")
            }

            else -> return false
        }

        colors.put(Theme.toolbar_background_color, "#00000000")
        // A built-in preset is a whole colour scheme: every colour it does not set goes back to the default, so no
        // colour from an earlier preset is left behind.
        LauncherSettings.applyChanges(null, buildMap<XMLPrefsSave, String?> {
            (Theme.entries + Suggestions.entries.filter { it.type() == XMLPrefsSave.COLOR }).forEach { put(it, it.defaultValue().orEmpty()) }
            putAll(colors); putAll(suggestionColors); put(Ui.auto_color_pick, "false")
        })
        return true
    }

    private fun cleanName(name: kotlin.String): kotlin.String {
        requireNotNull(name) { "Preset name is required" }
        val cleanName = name.trim { it <= ' ' }
        require(
            !(cleanName.length == 0 || cleanName.contains("/") || cleanName.contains("\\") || cleanName.contains(
                ".."
            ) || cleanName.contains('\n') || cleanName.contains('\r'))
        ) { "Invalid preset name" }
        return cleanName
    }

    private fun cleanPresetPackageName(name: kotlin.String): kotlin.String {
        var cleanName = cleanName(name)
        if (cleanName.lowercase(Locale.getDefault()).endsWith(PRESET_PACKAGE_SUFFIX)) {
            cleanName = cleanName.substring(0, cleanName.length - PRESET_PACKAGE_SUFFIX.length)
        }
        require(cleanName.length != 0) { "Invalid preset name" }
        return cleanName
    }

    private fun packageFile(cleanName: kotlin.String?): File {
        return File(presetsDir, cleanName + PRESET_PACKAGE_SUFFIX)
    }

    @Throws(Exception::class)
    private fun addTextEntry(zip: ZipOutputStream, name: kotlin.String?, text: kotlin.String) {
        val entry = ZipEntry(name).apply { time = 0L }
        zip.putNextEntry(entry)
        zip.write(text.toByteArray(charset("UTF-8")))
        zip.closeEntry()
    }

    private fun manifest(): kotlin.String {
        return ("{\n"
                + "  \"type\": \"retui-preset\",\n"
                + "  \"schema\": 2,\n"
                + "  \"privacy\": \"pi-safe\",\n"
                + "  \"appVersion\": \"" + jsonEscape(BuildConfig.VERSION_NAME) + "\"\n"
                + "}\n")
    }

    private fun jsonEscape(value: kotlin.String?): kotlin.String {
        if (value == null) return ""
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
    }

    @Throws(Exception::class)
    private fun extractPackage(packageFile: File?, tempFolder: File?) {
        val required: MutableSet<kotlin.String> = HashSet<kotlin.String>()
        Collections.addAll<kotlin.String?>(required, *REQUIRED_PRESET_XML_FILES)
        val seen: MutableSet<kotlin.String> = HashSet<kotlin.String>()
        var hasManifest = false

        val zip = ZipInputStream(BufferedInputStream(FileInputStream(packageFile)))
        val buffer = ByteArray(4096)
        try {
            var entry: ZipEntry?
            while ((zip.getNextEntry().also { entry = it }) != null) {
                if (entry!!.isDirectory()) {
                    continue
                }

                val name = entry.getName()
                val allowedFrame = FrameManager.isPortableEntry(name)
                require(allowedFrame || !(name.contains("/") || name.contains("\\") || name.contains(".."))) { "Unsafe preset package" }
                require(seen.add(name)) { "Preset package contains duplicate entries" }

                val allowedXml = PRESET_XML_FILES.contains(name)
                val wallpaper = name == WALLPAPER_ENTRY
                require(!(!allowedXml && !allowedFrame && !wallpaper && MANIFEST_FILE != name)) { "Unsupported preset package file: " + name }

                val out = File(tempFolder, name)
                val parent = out.parentFile
                check(!(parent != null && !parent.exists() && !parent.mkdirs())) { "Unable to create preset folder" }
                val stream = FileOutputStream(out, false)
                var total = 0
                try {
                    var read: Int
                    while ((zip.read(buffer).also { read = it }) != -1) {
                        total += read
                        val limit = if (allowedFrame && name.endsWith(".retui-frame")) FrameManager.MAX_BUNDLE_BYTES
                            else if (wallpaper) MAX_WALLPAPER_BYTES else MAX_ENTRY_BYTES
                        require(total <= limit) { "Preset package file too large: " + name }
                        stream.write(buffer, 0, read)
                    }
                } finally {
                    stream.close()
                }

                if (MANIFEST_FILE == name) {
                    hasManifest = true
                } else if (required.contains(name)) {
                    required.remove(name)
                }
            }
        } finally {
            zip.close()
        }

        require(!(!hasManifest || !required.isEmpty())) { "Preset package is incomplete" }
    }

    @Throws(Exception::class)
    internal fun validatePresetFolder(folder: File?) {
        validateXmlRoot(
            File(folder, XMLPrefsManager.XMLPrefsRoot.THEME.path),
            XMLPrefsManager.XMLPrefsRoot.THEME.name
        )
        validateXmlRoot(
            File(folder, XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS.path),
            XMLPrefsManager.XMLPrefsRoot.SUGGESTIONS.name
        )
        val ui = File(folder, XMLPrefsManager.XMLPrefsRoot.UI.path)
        if (ui.isFile) validateXmlRoot(ui, XMLPrefsManager.XMLPrefsRoot.UI.name)
        val behavior = File(folder, XMLPrefsManager.XMLPrefsRoot.BEHAVIOR.path)
        if (behavior.isFile) validateXmlRoot(behavior, XMLPrefsManager.XMLPrefsRoot.BEHAVIOR.name)
        FrameManager.validatePortableState(folder!!)
    }

    @Throws(Exception::class)
    private fun validateXmlRoot(file: File, expectedRoot: kotlin.String) {
        require(!(!file.isFile() || file.length() > MAX_ENTRY_BYTES)) { "Preset package is incomplete" }
        val doc = parseXml(file)
        require(doc.documentElement?.nodeName == expectedRoot) { "Invalid preset XML: " + file.getName() }
    }

    private fun parseXml(file: File): Document {
        require(file.isFile && file.length() <= MAX_ENTRY_BYTES) { "Preset package is incomplete" }
        val xml = file.readText(Charsets.UTF_8)
        require(!xml.contains("<!DOCTYPE", ignoreCase = true)) { "Preset XML cannot contain a DOCTYPE" }
        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        return builder.parse(InputSource(StringReader(xml)))
    }

    private fun copySanitizedXmlFiles(
        source: File,
        destination: File,
        behaviorLabels: Set<String>?
    ) {
        for (root in arrayOf(XMLPrefsRoot.THEME, XMLPrefsRoot.SUGGESTIONS, XMLPrefsRoot.UI, XMLPrefsRoot.BEHAVIOR)) {
            val sourceFile = File(source, root.path)
            if (!sourceFile.isFile) continue
            val destinationFile = File(destination, root.path)
            if (destinationFile.exists()) Tuils.insertOld(destinationFile)
            writeText(
                destinationFile,
                if (root == XMLPrefsRoot.BEHAVIOR && behaviorLabels != null) {
                    sanitizeSelectedBehaviorXml(sourceFile, behaviorLabels)
                } else {
                    sanitizeShareableXml(sourceFile, root)
                }
            )
        }
    }

    private fun containsIgnoreCase(
        list: MutableList<kotlin.String>,
        value: kotlin.String?
    ): Boolean {
        if (value == null) {
            return false
        }
        for (entry in list) {
            if (entry.equals(value, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    @Throws(Exception::class)
    private fun writeXml(
        file: File?,
        root: XMLPrefsRoot,
        values: Array<out XMLPrefsSave>,
        validator: (XMLPrefsSave, String) -> Boolean = ::isShareableValue
    ) {
        writeText(requireNotNull(file), xml(root, values, ::own, validator))
    }

    private fun writeText(file: File, text: String) {
        FileOutputStream(file, false).use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
    }

    private fun xml(
        root: XMLPrefsRoot,
        values: Array<out XMLPrefsSave>,
        valueFor: (XMLPrefsSave) -> String?,
        validator: (XMLPrefsSave, String) -> Boolean = ::isShareableValue,
        useCurrentMode: Boolean = true
    ): String {
        val xml: StringBuilder = StringBuilder(XMLPrefsManager.XML_DEFAULT)
        xml.append("<").append(root.name).append(">\n")
        for (setting in values) {
            val value = if (useCurrentMode && setting == Behavior.launcher_mode) LauncherMode.current() else valueFor(setting) ?: continue
            if (!validator(setting, value)) continue
            xml.append("\t<")
                .append(setting.label())
                .append(" value=\"")
                .append(xmlEscape(value))
                .append("\" />\n")
        }
        xml.append("</").append(root.name).append(">\n")
        return xml.toString()
    }

    private fun xmlEscape(value: String?): String = value.orEmpty()
        .replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
}
