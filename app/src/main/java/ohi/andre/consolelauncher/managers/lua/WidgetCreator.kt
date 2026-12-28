package ohi.andre.consolelauncher.managers.lua

import ohi.andre.consolelauncher.managers.modules.ModuleLibrary
import org.json.JSONArray
import org.json.JSONObject

/**
 * The widget creator's designs: layers on one pixel canvas, written out as an ordinary Lua widget so every host shows
 * it as it shows any other. The design rides along in a comment at the script's end, with a check of the script after
 * it; a script that no longer matches its check was changed as code, and stays code.
 */
internal object WidgetCreator {
    private const val OPEN = "--[==[widget-creator"
    private const val CLOSE = "]==]"
    private const val MADE = "-- Made with the widget creator: widget creator "
    private const val CHECK = "-- Creator check: "
    private val NAME = Regex("^--\\s*name\\s*=")

    /** What a layer is: text, rect, circle, bar, ring, picture or line. */
    val TYPES = listOf("text", "rect", "circle", "bar", "ring", "picture", "line")
    val SIZES = listOf(2 to 2, 4 to 2, 4 to 4)
    val INKS = listOf("fg", "dim", "accent", "bg")

    /** A value a layer shows. [text] is Lua for words, [share] Lua for 0..1; [needs] the helper it calls. */
    class Value(val key: String, val text: String?, val share: String?, val needs: String = "")

    val VALUES = listOf(
        Value("time.hm", "two(t.hour) .. \":\" .. two(t.min)", "(t.hour * 3600 + t.min * 60 + t.sec) / 86400"),
        Value("time.hm12", "h12(t)", null),
        Value("time.hms", "two(t.hour) .. \":\" .. two(t.min) .. \":\" .. two(t.sec)", "t.sec / 60"),
        Value("date.short", "DAYS[t.wday] .. \" \" .. two(t.day) .. \" \" .. MONTHS[t.month]", null),
        Value("date.day", "WEEKDAYS[t.wday]", null),
        Value("date.dm", "two(t.day) .. \" \" .. MONTHS[t.month]", null),
        Value("date.year", "tostring(t.year)", "(t.yday - 1) / 365"),
        Value("battery.pct", "(bat().percent or 0) .. \"%\"", "(bat().percent or 0) / 100", "battery"),
        Value("battery.state", "(bat().charging and \"CHARGING\" or \"\")", null, "battery"),
        Value("notifications.count", "tostring(#notes())", null, "notes"),
        Value("notifications.last", "((notes()[1] or {}).title or \"\")", null, "notes"),
        Value("music.title", "(song().title or \"-\")", null, "music"),
        Value("music.artist", "(song().artist or \"\")", null, "music"),
        Value("music.line", "(song().title and (song().title .. \" - \" .. (song().artist or \"\")) or \"-\")",
            "((song().duration or 0) > 0 and song().position / song().duration or 0)", "music"),
        Value("weather.temp", "(wx().t and (math.floor(wx().t + 0.5) .. \"°\") or \"--\")", null, "weather"),
        Value("weather.sky", "sky(wx().code)", null, "weather"),
    )

    fun value(key: String?): Value? = VALUES.firstOrNull { it.key == key }

    // ---- designs ----

    /** Dots per cell, as the Picture widget: 128 on a 2x2's side, 256 (the canvas cap) on a 4-cell side. */
    const val DOTS = 64

    fun newDesign(name: String) = JSONObject().put("v", 2).put("name", name).put("cols", 4).put("rows", 2).put("pill", true).put("layers", JSONArray())

    /** Whether the widget wears its name pill on Terminal home; designs from before the switch stay bare. */
    fun pill(design: JSONObject) = design.optBoolean("pill", false)

    /** A design from before version 2 still writes its 32-dot script, so it is known as the creator's own. */
    private fun dots(design: JSONObject) = if (design.optInt("v", 1) >= 2) DOTS else 32
    /** Where a span [old] long from [start] begins once it is [new] long, keeping its centre; kept within [room] when it fits. */
    fun recentre(start: Int, old: Int, new: Int, room: Int): Int =
        (start + (old - new) / 2).let { if (new <= room) it.coerceIn(0, room - new) else it }

    /** Where a span [size] long begins to sit beside the one from [at], [span] long: [after] it or before it, [gap] away. */
    fun beside(at: Int, span: Int, size: Int, after: Boolean, gap: Int = 4): Int = if (after) at + span + gap else at - gap - size

    fun width(design: JSONObject) = design.optInt("cols", 4).coerceIn(1, 4) * dots(design)
    fun height(design: JSONObject) = design.optInt("rows", 2).coerceIn(1, 4) * dots(design)

    /** A design from before the finer grid (32 dots a cell) doubled once, so it looks the same and only gets finer. */
    fun upgrade(design: JSONObject): JSONObject {
        if (design.optInt("v", 1) >= 2) return design
        val layers = design.optJSONArray("layers") ?: JSONArray()
        for (i in 0 until layers.length()) {
            val l = layers.optJSONObject(i) ?: continue
            listOf("x", "y", "w", "h", "r", "thick", "size").forEach { key -> if (l.has(key)) l.put(key, l.optInt(key) * 2) }
        }
        return design.put("v", 2)
    }

    /** A new layer of [type], placed near the middle of the canvas. */
    fun newLayer(design: JSONObject, type: String, number: Int): JSONObject {
        val w = width(design); val h = height(design)
        val layer = JSONObject().put("type", type).put("name", "$type $number").put("ink", "fg")
        when (type) {
            "text" -> layer.put("x", 8).put("y", h / 2 - 6).put("size", 4).put("align", "left").put("value", "text").put("text", "HELLO")
            "rect" -> layer.put("x", w / 4).put("y", h / 4).put("w", w / 2).put("h", h / 2).put("fill", false).put("r", 6)
            "circle" -> layer.put("x", w / 2 - 20).put("y", h / 2 - 20).put("w", 40).put("fill", true)
            "bar" -> layer.put("x", 8).put("y", h - 20).put("w", w - 16).put("h", 8).put("value", "battery.pct").put("back", "dim")
            "ring" -> layer.put("x", w / 2 - 28).put("y", h / 2 - 28).put("w", 56).put("thick", 6).put("value", "battery.pct").put("back", "dim").put("ink", "accent")
            "picture" -> layer.put("x", 0).put("y", 0).put("w", w / 2).put("h", h).put("picture", "")
            "line" -> layer.put("x", 8).put("y", h / 2).put("w", w - 16).put("h", 2).put("ink", "dim")
        }
        return layer
    }

    // ---- names ----

    /** An id for a new widget called [name] that none has yet. A name without Latin letters or digits gives none, so "widget". */
    fun idFor(name: String, exists: (String) -> Boolean): String {
        val base = LuaWidgetManager.idFromName(name).ifEmpty { "widget" }
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "${base}_$it" }.first { !exists(it) }
    }

    /** [name], with a number after it when one of the [taken] names is the same. */
    fun nameFor(name: String, taken: Collection<String>): String =
        generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { free -> taken.none { it.equals(free, true) } }

    /** The id among [widgets], ids with the names they show, of the one called [name]: exactly, or else as an id reads it. */
    fun find(name: String, widgets: Map<String, String>): String? =
        widgets.entries.firstOrNull { it.value.equals(name, true) }?.key
            ?: LuaWidgetManager.idFromName(name).takeIf { it.isNotEmpty() }?.let { id -> widgets.entries.firstOrNull { LuaWidgetManager.idFromName(it.value) == id }?.key }

    // ---- the script ----

    /** The design a creator script carries, or null when the script has none. */
    fun designOf(script: String?): JSONObject? {
        val text = script ?: return null
        val start = text.lastIndexOf(OPEN).takeIf { it >= 0 } ?: return null
        val end = text.indexOf(CLOSE, start).takeIf { it > 0 } ?: return null
        return runCatching { JSONObject(text.substring(start + OPEN.length, end).trim()) }.getOrNull()
    }

    /**
     * True while [script] is as the creator wrote it, but for its name: the creator may open it again. The script's own
     * check says so, whatever this version would write for the same design. A script from before the check must be what
     * [write] gives for its design, so what that writes for a design it already knew has to stay as it is.
     */
    fun isCreatorScript(script: String?): Boolean {
        val design = designOf(script) ?: return false
        val said = script.orEmpty().lines().lastOrNull { it.startsWith(CHECK) }?.removePrefix(CHECK)
        return said == check(script.orEmpty()) || body(script.orEmpty()) == body(write(design, "", null))
    }

    internal fun check(script: String) = ModuleLibrary.hash(body(script)).take(16)

    /** [script] without its check and what a rename changes or leaves behind: the name at its head and the line with the id. */
    private fun body(script: String): String {
        val lines = script.lines()
        return lines.drop(if (NAME.containsMatchIn(lines.first())) 1 else 0).filterNot { it.startsWith(MADE) || it.startsWith(CHECK) }.joinToString("\n")
    }

    fun lua(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    private fun num(layer: JSONObject, key: String, default: Int = 0) = layer.optInt(key, default)
    private fun ink(raw: String) = if (raw.startsWith("#")) lua(raw) else lua(raw.ifEmpty { "fg" })

    /**
     * The Lua widget for [design]: what every host runs. [fixed], for the creator's preview only, puts a set reading in
     * place of a value: words for text, or a share as a number from 0 to 1; null keeps the value's own Lua.
     */
    fun generate(design: JSONObject, id: String, fixed: ((Value, Boolean) -> String?)? = null): String =
        // The comment's start or end typed as words must not count as one: written as JSON may write them, they read the same.
        write(design, id, fixed, design.toString().replace("]==", "\\u005d==").replace("[==", "\\u005b==")).let { it + CHECK + check(it) + "\n" }

    private fun write(design: JSONObject, id: String, fixed: ((Value, Boolean) -> String?)?, kept: String = design.toString()): String {
        val layers = design.optJSONArray("layers") ?: JSONArray()
        val list = (0 until layers.length()).mapNotNull { layers.optJSONObject(it) }
        val used = list.mapNotNull { if (it.optString("type") in setOf("text", "bar", "ring")) value(it.optString("value")) else null }
        val needs = used.map { it.needs }.toSet()
        val keys = used.map { it.key }.toSet()
        val body = StringBuilder()
        body.append("local W, H = ").append(width(design)).append(", ").append(height(design)).append('\n')
        body.append("local DAYS = {\"SUN\", \"MON\", \"TUE\", \"WED\", \"THU\", \"FRI\", \"SAT\"}\n")
        body.append("local WEEKDAYS = {\"SUNDAY\", \"MONDAY\", \"TUESDAY\", \"WEDNESDAY\", \"THURSDAY\", \"FRIDAY\", \"SATURDAY\"}\n")
        body.append("local MONTHS = {\"JAN\", \"FEB\", \"MAR\", \"APR\", \"MAY\", \"JUN\", \"JUL\", \"AUG\", \"SEP\", \"OCT\", \"NOV\", \"DEC\"}\n")
        body.append("local cache = {}\nlocal draw\n")
        body.append("local function two(n) return string.format(\"%02d\", n) end\n")
        body.append("local function h12(t) local h = t.hour % 12; if h == 0 then h = 12 end return h .. \":\" .. two(t.min) .. (t.hour < 12 and \" AM\" or \" PM\") end\n")
        if ("battery" in needs) body.append("local function bat() if not cache.bat then cache.bat = system:battery_info() or {} end return cache.bat end\n")
        if ("notes" in needs) body.append("local function notes() if not cache.notes then cache.notes = notifications:list() or {} end return cache.notes end\n")
        if ("music" in needs) body.append("local function song() if not cache.song then cache.song = music:now() or {} end return cache.song end\n")
        if ("weather" in needs) body.append(WEATHER)
        body.append("\nfunction draw()\n  cache = {}\n  local t = os.date(\"*t\")\n  local ops = {}\n")
        for (layer in list) body.append(op(layer, fixed))
        val tick = when {
            "time.hms" in keys -> 1
            needs.isEmpty() && keys.isEmpty() -> 0
            keys.all { it.startsWith("weather.") } -> 600
            else -> 5
        }
        if (tick > 0) body.append("  ui:set_tick(").append(tick).append(")\n")
        body.append("  ui:layout({type = \"canvas\", w = W, h = H, draw = ops})\nend\n\n")
        body.append("function on_load() draw() end\nfunction on_resume() draw() end\n")
        if (tick > 0) body.append("function on_tick() draw() end\n")
        val code = body.toString()
        val permissions = LuaWidgetManager.requiredPermissions(code + design.toString()).filterNotNull()
        val head = StringBuilder()
        head.append("-- name = ").append(lua(design.optString("name").ifBlank { id })).append('\n')
        head.append("-- type = \"module\"\n-- retui = \"1\"\n")
        head.append("-- size = \"").append(design.optInt("cols", 4)).append('x').append(design.optInt("rows", 2)).append("\"\n")
        if (!pill(design)) head.append("-- bare = \"true\"\n")
        if (permissions.isNotEmpty()) head.append("-- permissions = \"").append(permissions.joinToString(", ")).append("\"\n")
        head.append(MADE).append(id).append('\n')
        head.append("-- Saving changes to this script by hand makes it a code widget the creator no longer opens.\n\n")
        return head.toString() + code + "\n" + OPEN + "\n" + kept + "\n" + CLOSE + "\n"
    }

    private fun op(layer: JSONObject, fixed: ((Value, Boolean) -> String?)?): String {
        val x = num(layer, "x"); val y = num(layer, "y"); val w = num(layer, "w", 8).coerceAtLeast(1); val h = num(layer, "h", 8).coerceAtLeast(1)
        val ink = ink(layer.optString("ink", "fg"))
        val back = ink(layer.optString("back", "dim"))
        val v = value(layer.optString("value"))
        val share = v?.share?.let { own -> fixed?.invoke(v, true) ?: own } ?: "0"
        return "  " + when (layer.optString("type")) {
            "text" -> {
                val words = v?.text?.let { own -> fixed?.invoke(v, false)?.let(::lua) ?: own } ?: lua(layer.optString("text"))
                "ops[#ops + 1] = {\"text\", $x, $y, string.upper($words), $ink, size = ${num(layer, "size", 1).coerceIn(1, 16)}, align = ${lua(layer.optString("align", "left"))}}"
            }
            "rect" -> "ops[#ops + 1] = {\"${if (layer.optBoolean("fill")) "fill" else "rect"}\", $x, $y, $w, $h, $ink, r = ${num(layer, "r").coerceAtLeast(0)}" +
                (layer.optString("corners").takeIf { it == "top" || it == "bottom" }?.let { ", corners = ${lua(it)}" } ?: "") + "}"
            "circle" -> "ops[#ops + 1] = {\"circle\", ${x + w / 2}, ${y + w / 2}, ${w / 2}, $ink, fill = ${layer.optBoolean("fill")}}"
            "bar" -> "ops[#ops + 1] = {\"bar\", $x, $y, $w, $h, $share, $ink, $back}"
            "ring" -> "ops[#ops + 1] = {\"arc\", ${x + w / 2}, ${y + w / 2}, ${w / 2}, $share, $ink, $back, thick = ${num(layer, "thick", 2).coerceAtLeast(1)}}"
            "picture" -> layer.optString("picture").takeIf { LuaImages.localFile(it) != null }
                ?.let { "ops[#ops + 1] = {\"image\", ${lua(it)}, $x, $y, $w, $h}" } ?: "-- (no picture chosen)"
            "line" -> "ops[#ops + 1] = {\"line\", $x, $y, ${x + w - 1}, ${y + h - 1}, $ink}"
            else -> "-- (unknown layer)"
        } + "\n"
    }

    /** The weather for the launcher's location from open-meteo, asked at most every half hour and kept. */
    private val WEATHER = """
        local asking = false
        local SKY = {[0] = "CLEAR", [1] = "FAIR", [2] = "PART CLOUD", [3] = "CLOUDY", [45] = "FOG", [48] = "FOG"}
        local function sky(code)
          if code == nil then return "--" end
          if SKY[code] then return SKY[code] end
          if code >= 95 then return "STORM" elseif (code >= 71 and code <= 77) or code == 85 or code == 86 then return "SNOW" end
          return "RAIN"
        end
        local function wx()
          if ui:preview() then return {t = 18, code = 2} end
          if cache.wx then return cache.wx end
          local d = prefs.wx and json:decode(prefs.wx) or {}
          local age = os.time() - (tonumber(prefs.wx_at or "0") or 0)
          if age > 1800 and not asking then
            local at = system:location()
            if at then
              asking = true
              http:get("https://api.open-meteo.com/v1/forecast?latitude=" .. at.lat .. "&longitude=" .. at.lon ..
                "&current=temperature_2m,weather_code" .. (at.units == "imperial" and "&temperature_unit=fahrenheit" or ""), "wx")
            end
          end
          cache.wx = d
          return d
        end
        function on_network_result_wx(body, code)
          asking = false
          local f = code == 200 and json:decode(body)
          if f and f.current then
            prefs.wx = json:encode({t = f.current.temperature_2m, code = f.current.weather_code})
            prefs.wx_at = tostring(os.time())
            draw()
          end
        end
        function on_network_error_wx() asking = false end

    """.trimIndent() + "\n"
}

/**
 * A widget the creator was asked to put on home after saving it: held until the home it goes to ([TERMINAL], [MONO] or
 * the widget [PANE]) shows again and takes it. Only one waits; a newer request replaces it.
 */
object WidgetPlacement {
    const val TERMINAL = "terminal"
    const val MONO = "mono"
    const val PANE = "pane"
    @Volatile private var pending: Pair<String, String>? = null

    fun request(widgetId: String, place: String) { pending = widgetId to place }

    /** The widget waiting for [place], once: null when none waits there. */
    @Synchronized fun take(place: String): String? = pending?.takeIf { it.second == place }?.first?.also { pending = null }

    /** Whether a widget waits for [place], without taking it. */
    fun waiting(place: String): Boolean = pending?.second == place

    /** Where a creator opened by the command puts a new widget: the home of the mode in use. */
    fun forMode(mode: String?): String? = when (mode?.trim()?.lowercase(java.util.Locale.ROOT)) {
        "terminal" -> TERMINAL
        "mono" -> MONO
        "classic" -> PANE
        else -> null
    }

    /** The cells a creator widget asks for, from its "-- size" header; 2×2 when it names none. */
    fun size(script: String?): Pair<Int, Int> =
        Regex("""^-- size = "(\d)x(\d)"""", RegexOption.MULTILINE).find(script.orEmpty())?.destructured?.let { (c, r) -> c.toInt() to r.toInt() } ?: (2 to 2)
}
