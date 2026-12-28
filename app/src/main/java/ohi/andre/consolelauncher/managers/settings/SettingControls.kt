package ohi.andre.consolelauncher.managers.settings

import ohi.andre.consolelauncher.managers.xml.classes.XMLPrefsSave
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Ui

/**
 * How the settings page edits each setting: the control is worked out from the setting's type, with a short list
 * of exceptions (choices that would otherwise be a text box, and format strings that get the format editor).
 */
object SettingControls {
    enum class Kind { TOGGLE, COLOUR, NUMBER, CHOICE, FORMAT, CLOCK, TEXT, APP }

    /** Settings that only take one of a few words. */
    val CHOICES: Map<String, List<String>> by lazy {
        buildMap {
            put("output_tray_mode", listOf("native", "toggled"))
            put("output_header_mode", listOf("normal", "arrows", "none"))
            put("mono_layout_style", listOf("pages", "scroll"))
            put("dot_blink", listOf("blink", "steady", "breathe"))
            put("dot_hint", listOf("auto", "on", "off"))
            put("launcher_mode", LauncherMode.values)
            put("mono_preset", MonoMode.PRESETS.toList())
            put("orientation", listOf("0", "1", "2"))
            put("weather_temperature_measure", listOf("metric", "imperial", "standard"))
            put("calculator_digit_grouping", ohi.andre.consolelauncher.calculator.CalculatorSession.GROUPINGS)
            put("ascii_effect", ohi.andre.consolelauncher.tuils.asciifx.AsciiEffects.NAMES)
            put("terminal_pill_style", listOf("arrow", "bracket", "breadcrumb", "custom"))
            put("ascii_effect_speed", ohi.andre.consolelauncher.tuils.asciifx.AsciiEffects.SPEEDS)
            // The toolbar's two shortcut buttons draw one of a fixed set of icons.
            ohi.andre.consolelauncher.managers.ToolbarShortcutManager.icons().map { it.key }.let { icons ->
                put("shortcut_button_1_icon", icons); put("shortcut_button_2_icon", icons)
            }
            // Status line alignment: left, centre, right.
            SettingsMap.all.mapNotNull { it.label() }.filter { it.endsWith("_status_alignment") }.forEach { put(it, listOf("-1", "0", "1")) }
        }.filterValues { it.isNotEmpty() }
    }

    /** How a choice reads on its button, where the stored word isn't the clearest name. */
    fun choiceName(setting: String, value: String): String = when {
        setting.endsWith("_status_alignment") -> mapOf("-1" to "left", "0" to "centre", "1" to "right")[value]
        setting == "orientation" -> mapOf("0" to "landscape", "1" to "portrait", "2" to "auto")[value]
        setting == "weather_temperature_measure" -> mapOf("metric" to "°C", "imperial" to "°F", "standard" to "K")[value]
        else -> null
    } ?: value

    fun kindOf(setting: XMLPrefsSave): Kind {
        val name = setting.label().orEmpty()
        if (name in CHOICES) return Kind.CHOICE
        if (setting === Behavior.status_time_format) return Kind.CLOCK
        if (name in FormatTokens.byName) return Kind.FORMAT
        return when (setting.type()) {
            XMLPrefsSave.BOOLEAN -> Kind.TOGGLE
            XMLPrefsSave.COLOR, XMLPrefsSave.AUTO_COLOR -> Kind.COLOUR
            XMLPrefsSave.INTEGER -> Kind.NUMBER
            XMLPrefsSave.APP -> Kind.APP
            else -> Kind.TEXT
        }
    }

    /** A sensible range for number steppers: sizes are small, the rest open-ended. */
    fun rangeOf(setting: XMLPrefsSave): IntRange {
        val name = setting.label().orEmpty()
        return when {
            name.endsWith("_size") || name.endsWith("_text_size") -> 4..60
            name.endsWith("_index") -> 0..20
            name.endsWith("_radius") -> 0..40
            name.startsWith("mono_padding_") -> 0..64
            name.endsWith("_columns") || name.endsWith("_rows") -> 1..12
            else -> 0..Int.MAX_VALUE
        }
    }

    /** Settings that are baked into the home screen when it is built, so a change has to rebuild it. */
    fun rebuilds(setting: XMLPrefsSave): Boolean =
        setting is Ui && setting.label().orEmpty().endsWith("_size") || kindOf(setting).let { it == Kind.FORMAT || it == Kind.CLOCK } ||
            setting === Behavior.output_tray_mode
}

/**
 * The placeholders each format setting understands, with what they stand for and a sample value for previews.
 * The format editor shows them as chips; pros can still type the raw string.
 */
object FormatTokens {
    class Token(val code: String, val meaning: String, val sample: String)

    private fun t(code: String, meaning: String, sample: String) = Token(code, meaning, sample)

    /** This phone's model, for the device name samples (null in unit tests). */
    private val MODEL: String = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "phone"
    private val NEWLINE = t("%n", "new line", "\n")

    val byName: Map<String, List<Token>> = mapOf(
        "battery_format" to listOf(t("%v", "charge level", "81"), t("%(+/)", "text when charging / not", ""), NEWLINE),
        "ram_format" to listOf(t("%avgb", "free, GB", "6.57"), t("%totgb", "total, GB", "14.86"), t("%avmb", "free, MB", "6727"),
            t("%totmb", "total, MB", "15216"), t("%av%", "free, percent", "44.22"), NEWLINE),
        "storage_format" to listOf(t("%iavgb", "free, GB", "237.59"), t("%itotgb", "total, GB", "460.98"), t("%iav%", "free, percent", "51.54"),
            t("%eavgb", "SD card free, GB", "0"), t("%etotgb", "SD card total, GB", "0"), NEWLINE),
        "network_info_format" to listOf(t("%wn", "WiFi name", "home"), t("%w1", "WiFi on/off", "on"), t("%d1", "mobile data on/off", "off"),
            t("%dt", "mobile network type", "5G"), t("%b1", "Bluetooth on/off", "on"), t("%ip4", "IPv4 address", "192.168.0.10"),
            t("%ip6", "IPv6 address", "fe80::1"),
            t("%ip6a", "IPv6 address, global", "2a00::1"), t("%ip6b", "IPv6 address, link-local", "fe80::1"),
            t("%rxrate", "download speed", "240 kB/s"), t("%txrate", "upload speed", "12 kB/s"), t("%(/)", "text when on WiFi / not", ""), NEWLINE),
        "unlock_counter_format" to listOf(t("%c", "unlocks today", "12"), t("%a10/", "progress bar, 10 wide", "██░░░░░░░░"),
            t("%i", "unlock number (in a %t(…) list)", "1"), t("%w", "unlock time (in a %t(…) list)", "09:41"), NEWLINE),
        "device_format" to listOf(t("%d", "device name", MODEL), t("%u", "user name", "user")),
        "weather_format" to listOf(t("%name", "place", "London"), t("%main", "conditions", "Clouds"), t("%description", "conditions, longer", "broken clouds"),
            t("%temp", "temperature", "11"), t("%temp_min", "low, next 24 h", "7"), t("%temp_max", "high, next 24 h", "13"),
            t("%rain", "rain, next hour", "0"), t("%humidity", "humidity", "81"), t("%speed", "wind", "4.1"), t("%deg", "wind direction", "220"),
            t("%pressure", "pressure", "1012"), t("%clouds", "cloud cover", "75")),
        "notes_header" to listOf(t("%c", "number of notes", "8"), t("%(/)", "text when there are notes / none", ""), NEWLINE),
        "notes_footer" to listOf(t("%(/)", "text when there are notes / none", ""), NEWLINE),
        "session_info_format" to listOf(t("%u", "user", "user"), t("%d", "device", MODEL), t("%p", "folder", "~")),
        "input_format" to listOf(t("%t", "time", "11:41"), t("%p", "folder", "~"), t("%i", "what you typed", "ls")),
        "output_format" to listOf(t("%o", "the output", "done")),
        "app_launch_format" to listOf(t("%a", "app name", "Camera")),
        "app_installed_format" to listOf(t("%a", "app name", "Camera")),
        "app_updated_format" to listOf(t("%a", "app name", "Camera")),
        "app_uninstalled_format" to listOf(t("%a", "app name", "Camera")),
        "notification_format" to listOf(t("%t", "time", "11:41"), t("%app", "app name", "Messages"), t("%pkg", "app package", "com.messages"),
            t("%title", "title", "Sam"), t("%text", "text", "See you at 6"), t("%bigText", "long text", "See you at 6, bring the map"),
            t("%subText", "sub text", "work"), t("%infoText", "info text", "2 new"), NEWLINE),
        "rss_default_format" to listOf(t("%title", "title", "Release notes"), t("%description", "summary", "What's new"), t("%link", "link", "https://…"), NEWLINE),
    )

    fun of(setting: XMLPrefsSave): List<Token> = byName[setting.label()].orEmpty()

    /** Settings whose fields take `%[length][colour]` in front, e.g. `%[100][teal]title`. */
    val MODIFIABLE = setOf("notification_format", "rss_default_format")

    /** Colours offered for a field; any colour name or #hex works when typed. */
    val COLOURS = listOf("teal", "white", "red", "green", "yellow", "blue", "magenta", "cyan", "gray")

    /** `%(when/otherwise)`, a list of recent entries `%t(…)3`, and a progress bar `%a10/`. */
    // The same reading as the status lines: up to the first `/`, then up to the first `)`, so `%(notes (%c)/)` works.
    private val CONDITION_RX = Regex("""%\(([^/]*)/([^)]*)\)""")
    private val LIST_RX = Regex("""%t\(([^()]*)\)(\d*)""", RegexOption.IGNORE_CASE)
    private val BAR_RX = Regex("""%a(\d+)(.)""")
    private val MODIFIED_RX = Regex("""%(?:\[(\d+)\])?(?:\[([^\]]+)\])?(\{[a-zA-Z.: ]+\}|[a-zA-Z.:]+)""")

    /** Splits a format into literal text and placeholders, longest code first, so `%avgb` isn't read as `%av`. */
    fun split(format: String, tokens: List<Token>): List<String> {
        val codes = tokens.map { it.code }.filter { !it.startsWith("%(") }.sortedByDescending { it.length }
        val lists = tokens.any { it.code == "%i" } && tokens.any { it.code == "%w" }
        val bars = tokens.any { it.code.startsWith("%a") && it.code.length > 2 && it.code[2].isDigit() }
        val out = ArrayList<String>()
        val text = StringBuilder()
        var i = 0
        while (i < format.length) {
            val match = (if (lists) LIST_RX.matchAt(format, i)?.value else null)
                ?: CONDITION_RX.matchAt(format, i)?.value
                ?: (if (bars) BAR_RX.matchAt(format, i)?.value else null)
                ?: codes.firstOrNull { format.startsWith(it, i, ignoreCase = true) }
                ?: MODIFIED_RX.matchAt(format, i)?.takeIf { it.groupValues[1].isNotEmpty() || it.groupValues[2].isNotEmpty() }?.value
            if (match != null) {
                if (text.isNotEmpty()) { out += text.toString(); text.clear() }
                out += match
                i += match.length
            } else { text.append(format[i]); i++ }
        }
        if (text.isNotEmpty()) out += text.toString()
        return out
    }

    /** A piece of a format, read for the editor. */
    sealed class Piece(val raw: String) {
        class Text(raw: String) : Piece(raw)
        class Field(raw: String, val token: Token?, val field: String, val length: Int?, val colour: String?) : Piece(raw)
        class Condition(raw: String, val yes: String, val no: String) : Piece(raw)
        class Recent(raw: String, val item: String, val count: Int) : Piece(raw)
        class Bar(raw: String, val width: Int, val fill: Char) : Piece(raw)
    }

    fun read(piece: String, tokens: List<Token>): Piece {
        if (!piece.startsWith("%") || piece == "%" || piece == "%%") return Piece.Text(piece)
        LIST_RX.matchEntire(piece)?.let { return Piece.Recent(piece, it.groupValues[1], it.groupValues[2].toIntOrNull() ?: 1) }
        CONDITION_RX.matchEntire(piece)?.let { m -> return Piece.Condition(piece, m.groupValues[1], m.groupValues[2]) }
        BAR_RX.matchEntire(piece)?.takeIf { tokens.any { t -> t.code.startsWith("%a") } }?.let { return Piece.Bar(piece, it.groupValues[1].toInt(), it.groupValues[2][0]) }
        tokens.firstOrNull { it.code.equals(piece, ignoreCase = true) }?.let { return Piece.Field(piece, it, piece.drop(1), null, null) }
        MODIFIED_RX.matchEntire(piece)?.let { m ->
            val field = m.groupValues[3].removeSurrounding("{", "}")
            val token = tokens.firstOrNull { it.code.equals("%$field", ignoreCase = true) || it.code.equals("%{$field}", ignoreCase = true) }
            return Piece.Field(piece, token, field, m.groupValues[1].toIntOrNull(), m.groupValues[2].ifEmpty { null })
        }
        return Piece.Text(piece)
    }

    /** Writes a field back with its length and colour. */
    fun field(field: String, length: Int?, colour: String?): String {
        val name = if (field.any { it == ' ' }) "{$field}" else field
        return "%" + (length?.let { "[$it]" } ?: "") + (colour?.let { "[$it]" } ?: "") + name
    }

    /** What a condition tests, for its piece's label. */
    fun conditionMeaning(tokens: List<Token>): String =
        tokens.firstOrNull { it.code.startsWith("%(") }?.meaning?.substringBefore(" /")?.removePrefix("text ") ?: "if"

    /** What a format looks like with sample values: conditions take their first branch. */
    fun sample(format: String, tokens: List<Token>): String {
        var s = LIST_RX.replace(format) { m -> (1..(m.groupValues[2].toIntOrNull() ?: 1).coerceAtMost(3)).joinToString("\n") { n ->
            m.groupValues[1].replace("%i", n.toString()).replace("%w", "09:4$n") } }
        s = CONDITION_RX.replace(s) { it.groupValues[1] }
        s = BAR_RX.replace(s) { m -> val w = m.groupValues[1].toInt(); "█".repeat(w * 3 / 10) + "░".repeat(w - w * 3 / 10) }
        // Lengths and colours don't change the words: %[100][teal]title reads as %title.
        s = Regex("""%\[\d+\]""").replace(s, "%")
        s = Regex("""%\[[^\]]+\]""").replace(s, "%")
        for (token in tokens.filter { !it.code.startsWith("%(") }.sortedByDescending { it.code.length })
            s = s.replace(token.code, token.sample, ignoreCase = true)
        return s.replace("%%", "%")
    }
}

/**
 * Ready-made looks for a part, shown as cards: pick one, then tweak. Each card is a set of setting values; the
 * `style <part> <name>` command applies the same cards.
 */
object StyleCards {
    class Card(val name: String, val values: Map<String, String>)

    private fun card(name: String, vararg values: Pair<String, String>) = Card(name, values.toMap())

    val byPart: Map<String, List<Card>> = mapOf(
        "clock" to listOf(
            card("digital", "status_time_format" to "HH:mm"),
            card("seconds", "status_time_format" to "HH:mm:ss"),
            card("12-hour", "status_time_format" to "h:mm a"),
            card("day", "status_time_format" to "EEE d MMM · HH:mm"),
            card("full", "status_time_format" to "d MMM yyyy HH:mm:ss"),
            card("iso", "status_time_format" to "yyyy-MM-dd'T'HH:mm"),
            card("words", "status_time_format" to "d MMM yyyy {clock_words}")),
        "battery" to listOf(
            card("plain", "battery_format" to "%v%", "battery_progress_bar" to "false"),
            card("charging", "battery_format" to "%(Charging: /)%v%", "battery_progress_bar" to "false"),
            card("bar", "battery_format" to "%v%", "battery_progress_bar" to "true"),
            card("bolt", "battery_format" to "%(⚡/■)%v%", "battery_progress_bar" to "false"),
            card("words", "battery_format" to "battery %v percent%( and charging/)", "battery_progress_bar" to "false")),
        "memory" to listOf(
            card("full", "ram_format" to "Available RAM: %avgb GB of %totgb GB (%av%%)"),
            card("compact", "ram_format" to "mem %av%% free"),
            card("gb", "ram_format" to "ram %avgb/%totgb GB")),
        "storage" to listOf(
            card("full", "storage_format" to "Internal Storage: %iavgb GB / %itotgb GB (%iav%%)"),
            card("compact", "storage_format" to "disk %iav%% free"),
            card("gb", "storage_format" to "disk %iavgb GB free")),
        "network" to listOf(
            card("full", "network_info_format" to "%(WiFi - %wn/%[Mobile Data: %d3/No Internet access])"),
            card("switches", "network_info_format" to "wifi %w1 · data %d1 · bt %b1"),
            card("address", "network_info_format" to "%(%wn/offline) %ip4")),
        "device" to listOf(
            card("name: user", "device_format" to "%d: %u"),
            card("user@name", "device_format" to "%u@%d"),
            card("name", "device_format" to "%d")),
        "unlocks" to listOf(
            card("full", "unlock_counter_format" to "Unlocked %c times (%a10/)%n%t(Unlock n. %i --> %w)3"),
            card("count", "unlock_counter_format" to "Unlocked %c times"),
            card("bar", "unlock_counter_format" to "unlocks %c %a10/")),
        "weather" to listOf(
            card("short", "weather_format" to "Weather: %main, Temp: %temp"),
            card("compact", "weather_format" to "%main %temp°"),
            card("detail", "weather_format" to "%name: %description, %temp° (%temp_min–%temp_max)")),
        "notes" to listOf(
            card("framed", "notes_header" to "%( --- Notes : %c ---%n/No notes)", "notes_footer" to "%(%n --- ----- ---/)"),
            card("count", "notes_header" to "%(notes (%c)%n/)", "notes_footer" to ""),
            card("bare", "notes_header" to "", "notes_footer" to "")),
        "notifications" to listOf(
            card("default", "notification_format" to "[%t] %pkg: %[100][teal]title --- %text"),
            card("app", "notification_format" to "%app: %title — %text"),
            card("short", "notification_format" to "%t %app %[40]text"),
            card("two lines", "notification_format" to "%app · %t%n  %title: %text")),
    )

    fun of(part: String): List<Card> = byPart[part].orEmpty()

    fun find(part: String, name: String): Card? = of(part).firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** The card whose values all match the current settings, if any. */
    fun current(part: String, value: (String) -> String?): Card? = of(part).firstOrNull { card -> card.values.all { (k, v) -> value(k) == v } }

    internal val keys: Set<String> get() = byPart.values.flatten().flatMap { it.values.keys }.toSet()
}
