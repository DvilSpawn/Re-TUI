package ohi.andre.consolelauncher.managers.lua

import ohi.andre.consolelauncher.R
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.text.TextUtils
import android.util.Log
import ohi.andre.consolelauncher.BuildConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Arrays
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min
import android.content.ClipData
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ResolveInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import ohi.andre.consolelauncher.managers.lua.vm.LuaError
import ohi.andre.consolelauncher.managers.lua.vm.LuaTable
import ohi.andre.consolelauncher.managers.lua.vm.LuaValue
import ohi.andre.consolelauncher.managers.lua.vm.LuaVm
import ohi.andre.consolelauncher.managers.lua.vm.VarArgFunction
import ohi.andre.consolelauncher.managers.lua.vm.Varargs
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayList
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.Map
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import ohi.andre.consolelauncher.managers.time.ClockManager
import ohi.andre.consolelauncher.managers.time.PomodoroManager
import ohi.andre.consolelauncher.managers.settings.AppearanceSettings
import ohi.andre.consolelauncher.tuils.Tuils

class LuaWidgetEngine(
    context: Context,
    id: String?,
    script: String?,
    private val version: Long,
    private val updateListener: UpdateListener?,
    private val preview: Boolean = false,
    private val emptyPreviewData: Boolean = false,
    /** Where replies (network, Termux) run the script; the main thread unless the host runs widgets elsewhere. */
    callbackLooper: Looper? = null
) {
    private val id: String
    private val script: String
    private val context: Context
    private val mainHandler: Handler = Handler(Looper.getMainLooper())
    /** This engine's own handler on [callbackLooper], so dropping its messages never drops another widget's. */
    private val workHandler: Handler = if (callbackLooper == null) mainHandler else Handler(callbackLooper)
    private val approvedPermissions: MutableSet<String?>

    private var vm: LuaVm? = null
    private var prefsTable: LuaTable? = null
    private var loaded = false
    private var lastAlarmAt: Long = 0
    private var tickCount: Long = 0
    private var tickIntervalMs = -1L
    private var executionDeadlineMs: Long = 0
    private var executionStage: String? = ""
    private var failedStage: String? = null
    @Volatile private var disposed = false
    private var lastResult = RenderResult()
    private var hostCols = 0
    private var hostRows = 0
    private val httpHeaders: MutableMap<String?, String?> = LinkedHashMap<String?, String?>()
    private val debugLines = ArrayList<String?>()

    init {
        this.context = context.applicationContext
        this.id = LuaWidgetManager.normalizeId(id)
        this.script = if (script == null) "" else script
        this.approvedPermissions = HashSet<String?>(LuaWidgetManager.approvedPermissions(this.id))
    }

    fun version(): Long {
        return version
    }

    @JvmOverloads
    fun render(forceAlarm: Boolean = false): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val runResume = hasFunction("on_resume")
                val runAlarm = hasFunction("on_alarm") && shouldRunAlarm(forceAlarm)
                if (runResume || runAlarm) {
                    newResult()
                    if (runResume) {
                        callIfPresent("on_resume")
                    }
                    if (runAlarm) {
                        lastAlarmAt = System.currentTimeMillis()
                        callIfPresent("on_alarm")
                    }
                }
                persistPrefs()
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun open(): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                if (!callIfPresent("on_open") && !callIfPresent("on_resume")) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_open_handler_in_3a579, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun click(index: Int): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                if (!callIfPresent("on_click", LuaValue.valueOf(index))) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_click_handler_in_1f666, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun input(value: String?): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                val payload: LuaValue? = LuaValue.valueOf(if (value == null) "" else value)
                if (!callIfPresent("on_input", payload) && !callIfPresent(
                        "on_submit",
                        payload
                    ) && !callIfPresent("on_command", payload)
                ) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_input_handler_in_e32dd, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun action(value: String?): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                val payload: LuaValue? = LuaValue.valueOf(if (value == null) "" else value)
                if (!callIfPresent("on_action", payload) && !callIfPresent(
                        "on_command",
                        payload
                    ) && !callIfPresent("on_submit", payload)
                ) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_action_handler_in_3b3e5, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    /** A tap or drag on a canvas, in its cells: calls on_touch(x, y, kind) with kind tap, drag or release. */
    fun touch(x: Int, y: Int, kind: String): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val shown = lastResult.layoutJson
                val result = newResult()
                if (!callIfPresent("on_touch", LuaValue.valueOf(x), LuaValue.valueOf(y), LuaValue.valueOf(kind))) {
                    result.layoutJson = shown
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    /** The tile this widget sits on, in grid cells, for ui.size(); 0 when it is not on a tile. */
    fun setHostSize(cols: Int, rows: Int, cellAspect: Float = 1f, lines: Int = 0, chars: Int = 0) {
        hostCols = cols; hostRows = rows; hostAspect = cellAspect; hostLines = lines; hostChars = chars
    }
    /** How many lines of text, and characters on a line, the tile holds in the host's font (0 when not known yet). */
    @Volatile private var hostLines = 0
    @Volatile private var hostChars = 0
    /** A cell's height over its width: 1 on Terminal's square grid, taller on Mono's. */
    @Volatile private var hostAspect = 1f

    /** This tile's own choices (a clock's face), read by ui:option; the script's option_ header lines give defaults. */
    @Volatile private var hostOptions: kotlin.collections.Map<String, String> = emptyMap()
    fun setHostOptions(options: kotlin.collections.Map<String, String>) { hostOptions = options }

    fun close(): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                callIfPresent("on_close")
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun dispose() {
        disposed = true
        termuxReceiver?.let { runCatching { androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(context.applicationContext).unregisterReceiver(it) } }
        termuxReceiver = null
        mainHandler.removeCallbacksAndMessages(null)
        workHandler.removeCallbacksAndMessages(null)
        synchronized(this) {
            vm?.close()
            vm = null
            prefsTable = null
            loaded = false
            httpHeaders.clear()
            debugLines.clear()
        }
    }

    fun dialog(index: Int): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                if (!callIfPresent("on_dialog_action", LuaValue.valueOf(index))) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_dialog_action_handler_in_f25f4, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun config(): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                if (!callIfPresent("on_config")) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_config_handler_in_07f9f, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun submitConfig(action: String?, values: JSONObject?): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                val payload = if (values == null) JSONObject() else values
                if (!callIfPresent(
                        "on_config_submit",
                        LuaValue.valueOf(if (action == null) "" else action),
                        Companion.jsonToLua(payload)
                    )
                ) {
                    result.body = context.getString(R.string.lua_runtime_luawidgetengine_no_on_config_submit_handler_in_7cbe2, id)
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun setExpanded(expanded: Boolean): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                this.isExpandableState = true
                this.isExpandedState = expanded
                persistPrefs()
                return render(false)
            } catch (e: Throwable) {
                lastResult = errorResult(e)
                return lastResult.copy()
            }
        }
    }

    fun toggleExpanded(): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                this.isExpandableState = true
                this.isExpandedState = !this.isExpandedState
                persistPrefs()
                return render(false)
            } catch (e: Throwable) {
                lastResult = errorResult(e)
                return lastResult.copy()
            }
        }
    }

    fun tick(): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                tickCount += 1
                if (!callIfPresent("on_tick", LuaValue.valueOf(tickCount.toDouble()))) {
                    tickIntervalMs = -1L
                    result.tickIntervalMs = -1L
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    fun suggest(query: String?): RenderResult {
        synchronized(this) {
            try {
                ensureLoaded()
                val result = newResult()
                if (!callIfPresent(
                        "on_suggest",
                        LuaValue.valueOf(if (query == null) "" else query)
                    )
                ) {
                    callIfPresent("on_query", LuaValue.valueOf(if (query == null) "" else query))
                }
                persistPrefs()
                lastResult = result
            } catch (e: Throwable) {
                lastResult = errorResult(e)
            }
            return lastResult.copy()
        }
    }

    private fun ensureLoaded() {
        if (loaded) {
            return
        }

        LuaWidgetManager.requireCompatible(script)
        this.vm?.close()
        val globals = LuaVm { checkTimeout() }
        this.vm = globals
        globals.setGlobal("prefs", loadPrefs())
        val prefsTable = globals.globalTable("prefs")
        this.prefsTable = prefsTable
        prefsTable.set(
            "show_dialog",
            UiFunction(UiAction { args: Varargs -> lastResult.body = prefsSummary() })
        )
        globals.setGlobal("os", safeOsTable())
        globals.setGlobal("ui", buildUiTable())
        globals.setGlobal("suggest", buildSuggestTable())
        globals.setGlobal("files", buildFilesTable())
        globals.setGlobal("json", buildJsonTable())
        globals.setGlobal("http", buildHttpTable())
        globals.setGlobal("system", buildSystemTable())
        globals.setGlobal("termux", buildTermuxTable())
        globals.setGlobal("calendar", buildCalendarTable())
        globals.setGlobal("music", buildMusicTable())
        globals.setGlobal("notifications", buildNotificationsTable())
        globals.setGlobal("launcher", buildLauncherTable())
        globals.setGlobal("apps", buildAppsTable())
        globals.setGlobal("intents", buildIntentsTable())
        globals.setGlobal("shortcuts", buildShortcutsTable())
        globals.setGlobal("reminders", buildRemindersTable())
        globals.setGlobal("aio", buildAioTable())
        globals.setGlobal("debug", buildDebugTable())
        globals.setGlobal("date", buildDateTable())
        globals.setGlobal("fmt", buildFmtTable())
        globals.setGlobal("clock", buildClockTable())
        globals.setGlobal("strings", buildStringsTable())
        globals.setGlobal("colors", buildColorsTable())
        globals.run(API_PRELUDE, "retui")
        runGuarded("load", Runnable { globals.run(script, id) })
        loaded = true

        val result = newResult()
        callIfPresent("on_load")
        persistPrefs()
        lastResult = result
    }

    private fun hasFunction(name: String?): Boolean {
        if (name == null) return false
        return vm?.isFunction(name) ?: false
    }

    private fun shouldRunAlarm(forceAlarm: Boolean): Boolean {
        val now = System.currentTimeMillis()
        return forceAlarm || lastAlarmAt <= 0L || now - lastAlarmAt >= ALARM_INTERVAL_MS
    }

    private fun newResult(): RenderResult {
        val result = RenderResult()
        result.expandable = this.isExpandableState
        result.expanded = this.isExpandedState
        result.tickIntervalMs = tickIntervalMs
        lastResult = result
        return result
    }

    private fun callIfPresent(name: String?, vararg args: LuaValue?): Boolean {
        val vm = vm ?: return false
        if (name == null || !vm.isFunction(name)) {
            return false
        }
        runGuarded(name, Runnable { vm.call(name, args) })
        return true
    }

    private fun runGuarded(stage: String?, runnable: Runnable) {
        val previousDeadline = executionDeadlineMs
        val previousStage = executionStage
        executionDeadlineMs = System.currentTimeMillis() + EXECUTION_TIMEOUT_MS
        executionStage = if (stage == null) "lua" else stage
        try {
            runnable.run()
        } catch (error: Throwable) {
            failedStage = executionStage
            throw error
        } finally {
            executionDeadlineMs = previousDeadline
            executionStage = previousStage
        }
    }

    private fun checkTimeout() {
        if (executionDeadlineMs <= 0L) {
            return
        }
        if (System.currentTimeMillis() > executionDeadlineMs) {
            throw LuaError(context.getString(R.string.lua_runtime_luawidgetengine_lua_runtime_timeout_in_9cd2d, (if (TextUtils.isEmpty(executionStage)) "script" else executionStage)))
        }
    }

    private fun buildUiTable(): LuaTable {
        val ui: LuaTable = LuaTable()
        ui.set(
            "set_title",
            UiFunction(UiAction { args: Varargs -> lastResult.title = stringArg(args) })
        )
        ui.set(
            "title",
            UiFunction(UiAction { args: Varargs -> lastResult.title = stringArg(args) })
        )
        ui.set(
            "default_title",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    LuaWidgetManager.getName(id)
                )
            })
        )
        ui.set(
            "get_default_title",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    LuaWidgetManager.getName(id)
                )
            })
        )
        ui.set(
            "show_text",
            UiFunction(UiAction { args: Varargs -> lastResult.body = stringArg(args) })
        )
        ui.set("clear", UiFunction(UiAction { args: Varargs ->
            lastResult.body = ""
            lastResult.layoutJson = ""
            lastResult.buttons.clear()
            lastResult.commands.clear()
            lastResult.valueActions.clear()
            lastResult.suggestions.clear()
            lastResult.dialogOpen = false
            lastResult.dialogTitle = ""
            lastResult.dialogItems.clear()
            lastResult.dialogSelected = -1
            lastResult.progress = -1.0
        }))
        // The tile's size in grid cells, and a canvas size of 32 cells to a cell's width (as tall as the cell really is).
        ui.set("size", ValueFunction(ValueAction { _: Varargs ->
            val size = LuaTable()
            val cols = if (hostCols > 0) hostCols else 2
            val rows = if (hostRows > 0) hostRows else 2
            size.set("cols", cols); size.set("rows", rows); size.set("w", cols * 32); size.set("h", Math.round(rows * 32 * hostAspect))
            if (hostLines > 0) { size.set("lines", hostLines); size.set("chars", hostChars) }
            size
        }))
        // True in the add pane's preview: a widget that reads the network or Termux draws its sample there instead.
        ui.set("preview", ValueFunction(ValueAction { _: Varargs -> LuaValue.valueOf(preview) }))
        ui.set("option", ValueFunction(ValueAction { args: Varargs ->
            val key = stringAt(args, 1, "")
            val value = hostOptions[key] ?: LuaWidgetManager.options(script).firstOrNull { it.key == key }?.default
            if (value == null) LuaValue.NIL else LuaValue.valueOf(value)
        }))
        ui.set("render", UiFunction(UiAction { args: Varargs -> this.setLayout(args) }))
        ui.set("layout", UiFunction(UiAction { args: Varargs -> this.setLayout(args) }))
        ui.set(
            "text",
            UiFunction(UiAction { args: Varargs ->
                lastResult.body = appendLine(lastResult.body, stringArg(args))
            })
        )
        ui.set(
            "body",
            UiFunction(UiAction { args: Varargs ->
                lastResult.body = appendLine(lastResult.body, stringArg(args))
            })
        )
        ui.set(
            "add_line",
            UiFunction(UiAction { args: Varargs ->
                lastResult.body = appendLine(lastResult.body, stringArg(args))
            })
        )
        ui.set("show_lines", UiFunction(UiAction { args: Varargs ->
            lastResult.body = tableLines(
                tableArg(args)
            )
        }))
        ui.set(
            "lines",
            UiFunction(UiAction { args: Varargs -> lastResult.body = tableLines(tableArg(args)) })
        )
        ui.set("show_table", UiFunction(UiAction { args: Varargs ->
            lastResult.body = tableRows(
                tableArg(args)
            )
        }))
        ui.set("show_kv", UiFunction(UiAction { args: Varargs ->
            lastResult.body = tableKeyValues(
                tableArg(args)
            )
        }))
        ui.set("kv", UiFunction(UiAction { args: Varargs ->
            lastResult.body = tableKeyValues(
                tableArg(args)
            )
        }))
        ui.set("show_buttons", UiFunction(UiAction { args: Varargs ->
            lastResult.buttons = tableStrings(
                tableArg(args)
            )
        }))
        ui.set("buttons", UiFunction(UiAction { args: Varargs ->
            lastResult.buttons = tableStrings(
                tableArg(args)
            )
        }))
        ui.set("add_button", UiFunction(UiAction { args: Varargs ->
            val label: String = stringArg(args)
            if (!TextUtils.isEmpty(label)) {
                lastResult.buttons.add(label)
            }
        }))
        ui.set("button", UiFunction(UiAction { args: Varargs -> this.addButton(args) }))
        ui.set("show_action", UiFunction(UiAction { args: Varargs -> this.addValueAction(args) }))
        ui.set("action", UiFunction(UiAction { args: Varargs -> this.addValueAction(args) }))
        ui.set("action_button", UiFunction(UiAction { args: Varargs -> this.addValueAction(args) }))
        ui.set("add_action", UiFunction(UiAction { args: Varargs -> this.addValueAction(args) }))
        ui.set("suggest_action", UiFunction(UiAction { args: Varargs -> this.addSuggestionAction(args) }))
        ui.set("suggest_command", UiFunction(UiAction { args: Varargs ->
            addSuggestionCommand(stringAt(args, 1, ""), stringAt(args, 2, ""))
        }))
        ui.set("suggest_module", UiFunction(UiAction { args: Varargs -> this.addSuggestionModule(args) }))
        ui.set("suggest_text", UiFunction(UiAction { args: Varargs -> this.addSuggestionText(args) }))
        ui.set("show_command", UiFunction(UiAction { args: Varargs ->
            val label: String = stringAt(args, 1, "")
            val command: String = stringAt(args, 2, "")
            if (!TextUtils.isEmpty(label) && !TextUtils.isEmpty(command)) {
                lastResult.commands.add(RenderAction(label, command))
            }
        }))
        ui.set("command", UiFunction(UiAction { args: Varargs ->
            val label: String = stringAt(args, 1, "")
            val command: String = stringAt(args, 2, "")
            if (!TextUtils.isEmpty(label) && !TextUtils.isEmpty(command)) {
                lastResult.commands.add(RenderAction(label, command))
            }
        }))
        ui.set("command_button", UiFunction(UiAction { args: Varargs ->
            addCommandButton(stringAt(args, 1, ""), stringAt(args, 2, ""))
        }))
        ui.set("show_module", UiFunction(UiAction { args: Varargs ->
            val module: String = stringAt(args, 1, "")
            val label: String = stringAt(args, 2, module)
            if (!TextUtils.isEmpty(module)) {
                lastResult.commands.add(RenderAction(label, "module -show " + module))
            }
        }))
        ui.set("module_button", UiFunction(UiAction { args: Varargs ->
            val label: String = stringAt(args, 1, "")
            val module: String = stringAt(args, 2, label)
            addCommandButton(label, "module -show " + module)
        }))
        ui.set("show_app", UiFunction(UiAction { args: Varargs -> this.addAppButton(args) }))
        ui.set("app_button", UiFunction(UiAction { args: Varargs -> this.addAppButton(args) }))
        ui.set("show_intent", UiFunction(UiAction { args: Varargs -> this.addIntentButton(args) }))
        ui.set("intent_button", UiFunction(UiAction { args: Varargs -> this.addIntentButton(args) }))
        ui.set("show_shortcut", UiFunction(UiAction { args: Varargs -> this.addShortcutButton(args) }))
        ui.set("shortcut_button", UiFunction(UiAction { args: Varargs -> this.addShortcutButton(args) }))
        ui.set("show_config", UiFunction(UiAction { args: Varargs ->
            val value: LuaValue = tableArg(args)
            if (!value.istable()) {
                lastResult.configJson = ""
                lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_config_schema_ce5a7))
                return@UiAction
            }
            try {
                val jsonValue: Any? = luaToJson(value)
                if (jsonValue is JSONObject) {
                    lastResult.configJson = jsonValue.toString()
                } else {
                    lastResult.configJson = ""
                    lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_config_schema_ce5a7))
                }
            } catch (e: Exception) {
                lastResult.configJson = ""
                lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_config_schema_5adb8, e.message))
            }
        }))
        ui.set("config", UiFunction(UiAction { args: Varargs ->
            val value: LuaValue = tableArg(args)
            if (!value.istable()) {
                lastResult.configJson = ""
                lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_config_schema_ce5a7))
                return@UiAction
            }
            try {
                val jsonValue: Any? = luaToJson(value)
                if (jsonValue is JSONObject) {
                    lastResult.configJson = jsonValue.toString()
                } else {
                    lastResult.configJson = ""
                    lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_config_schema_ce5a7))
                }
            } catch (e: Exception) {
                lastResult.configJson = ""
                lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_config_schema_5adb8, e.message))
            }
        }))
        ui.set("show_progress_bar", UiFunction(UiAction { args: Varargs ->
            val label: String = stringAt(args, 1, context.getString(R.string.lua_runtime_luawidgetengine_progress_1b902))
            val current: Double = numberAt(args, 2, 0.0)
            val max: Double = numberAt(args, 3, 100.0)
            val width = numberAt(args, 4, DEFAULT_PROGRESS_BAR_WIDTH.toDouble()).toInt()
            lastResult.body =
                appendLine(lastResult.body, formatProgressLine(label, current, max, width))
        }))
        ui.set("set_progress", UiFunction(UiAction { args: Varargs ->
            val pct = max(0.0, min(100.0, numberAt(args, 1, 0.0)))
            lastResult.progress = pct
        }))
        ui.set(
            "set_tick_interval",
            UiFunction(UiAction { args: Varargs -> setTickInterval(numberAt(args, 1, 1.0)) })
        )
        ui.set(
            "set_tick",
            UiFunction(UiAction { args: Varargs -> setTickInterval(numberAt(args, 1, 1.0)) })
        )
        ui.set("disable_tick", UiFunction(UiAction { args: Varargs -> setTickInterval(0.0) }))
        ui.set("show_toast", UiFunction(UiAction { args: Varargs ->
            val text: String = stringArg(args)
            showToast(text)
            lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_toast_5bf86, text))
        }))
        ui.set(
            "is_folded",
            ValueFunction(ValueAction { args: Varargs -> if (this.isFoldedState) LuaValue.TRUE else LuaValue.FALSE })
        )
        ui.set(
            "is_expanded",
            ValueFunction(ValueAction { args: Varargs -> if (this.isExpandedState) LuaValue.TRUE else LuaValue.FALSE })
        )
        ui.set("set_expandable", UiFunction(UiAction { args: Varargs ->
            this.isExpandableState = booleanAt(args, 1, true)
        }))
        ui.set("expand", UiFunction(UiAction { args: Varargs -> this.isExpandedState = true }))
        ui.set("collapse", UiFunction(UiAction { args: Varargs -> this.isExpandedState = false }))
        ui.set("toggle", UiFunction(UiAction { args: Varargs ->
            this.isExpandedState = !this.isExpandedState
        }))
        ui.set(
            "show_radio_dialog",
            UiFunction(UiAction { args: Varargs -> this.showChoiceDialog(args) })
        )
        ui.set(
            "show_list_dialog",
            UiFunction(UiAction { args: Varargs -> this.showChoiceDialog(args) })
        )
        return ui
    }

    private fun buildSuggestTable(): LuaTable {
        val suggest: LuaTable = LuaTable()
        suggest.set("command", UiFunction(UiAction { args: Varargs ->
            val label: String = stringAt(args, 1, "")
            val command: String = stringAt(args, 2, "")
            addSuggestionCommand(label, command)
        }))
        suggest.set("module", UiFunction(UiAction { args: Varargs ->
            addSuggestionModule(args)
        }))
        suggest.set("text", UiFunction(UiAction { args: Varargs ->
            addSuggestionText(args)
        }))
        return suggest
    }

    private fun buildFilesTable(): LuaTable {
        val files: LuaTable = LuaTable()
        files.set("read", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("local-files")
            val file = dataFile(stringAt(args, 1, ""))
            if (file == null || !file.isFile()) {
                return@ValueAction LuaValue.NIL
            }
            ensureReadableFile(file)
            try {
                FileInputStream(file).use { `in` ->
                    return@ValueAction LuaValue.valueOf(Tuils.convertStreamToString(`in`))
                }
            } catch (e: Exception) {
                return@ValueAction LuaValue.NIL
            }
        }))
        files.set("write", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("local-files")
            val file = dataFile(stringAt(args, 1, ""))
            if (file == null) {
                return@ValueAction LuaValue.FALSE
            }
            try {
                val bytes = stringAt(args, 2, "").toByteArray(StandardCharsets.UTF_8)
                ensureFileWriteAllowed(file, bytes.size.toLong(), false)
                val parent = file.getParentFile()
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                FileOutputStream(file, false).use { out ->
                    out.write(bytes)
                }
                return@ValueAction LuaValue.TRUE
            } catch (e: Exception) {
                return@ValueAction LuaValue.FALSE
            }
        }))
        files.set("append", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("local-files")
            val file = dataFile(stringAt(args, 1, ""))
            if (file == null) {
                return@ValueAction LuaValue.FALSE
            }
            try {
                val bytes = stringAt(args, 2, "").toByteArray(StandardCharsets.UTF_8)
                ensureFileWriteAllowed(file, bytes.size.toLong(), true)
                val parent = file.getParentFile()
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                FileOutputStream(file, true).use { out ->
                    out.write(bytes)
                }
                return@ValueAction LuaValue.TRUE
            } catch (e: Exception) {
                return@ValueAction LuaValue.FALSE
            }
        }))
        files.set("exists", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("local-files")
            val file = dataFile(stringAt(args, 1, ""))
            if (file != null && file.exists()) LuaValue.TRUE else LuaValue.FALSE
        }))
        files.set("list", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("local-files")
            val dir = File(LuaWidgetManager.widgetDir(id), "files")
            val table: LuaTable = LuaTable()
            val filesInDir = dir.listFiles()
            if (filesInDir == null) {
                return@ValueAction table
            }
            Arrays.sort<File?>(
                filesInDir,
                Comparator { a: File?, b: File? ->
                    a!!.getName().compareTo(b!!.getName(), ignoreCase = true)
                })
            var index = 1
            for (file in filesInDir) {
                if (file.isFile()) {
                    table.set(index++, LuaValue.valueOf(file.getName()))
                }
            }
            table
        }))
        files.set("delete", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("local-files")
            val file = dataFile(stringAt(args, 1, ""))
            if (file != null && (!file.exists() || file.delete())) LuaValue.TRUE else LuaValue.FALSE
        }))
        return files
    }

    private fun buildJsonTable(): LuaTable {
        val json: LuaTable = LuaTable()
        json.set("decode", ValueFunction(ValueAction { args: Varargs ->
            val value = stringArg(args).trim { it <= ' ' }
            if (value.length == 0) {
                return@ValueAction LuaValue.NIL
            }
            try {
                if (value.startsWith("[")) {
                    return@ValueAction Companion.jsonToLua(JSONArray(value))
                }
                return@ValueAction Companion.jsonToLua(JSONObject(value))
            } catch (e: Exception) {
                return@ValueAction LuaValue.NIL
            }
        }))
        json.set("encode", ValueFunction(ValueAction { args: Varargs ->
            try {
                val `object`: Any? = luaToJson(args.arg(rawIndex(args, 1)))
                if (`object` == null || `object` === JSONObject.NULL) {
                    return@ValueAction LuaValue.valueOf("null")
                }
                if (`object` is String) {
                    return@ValueAction LuaValue.valueOf(JSONObject.quote(`object`))
                }
                return@ValueAction LuaValue.valueOf(`object`.toString())
            } catch (e: Exception) {
                return@ValueAction LuaValue.NIL
            }
        }))
        return json
    }

    private fun buildHttpTable(): LuaTable {
        val http: LuaTable = LuaTable()
        http.set("set_headers", UiFunction(UiAction { args: Varargs ->
            httpHeaders.clear()
            val table: LuaValue = tableArg(args)
            if (table.istable()) {
                val length: Int = table.length()
                for (i in 1..length) {
                    val header: String = table.get(i).tojstring()
                    val split = header.indexOf(':')
                    if (split > 0) {
                        httpHeaders.put(
                            header.substring(0, split).trim { it <= ' ' },
                            header.substring(split + 1).trim { it <= ' ' })
                    }
                }
            }
        }))
        http.set("get", UiFunction(UiAction { args: Varargs ->
            requirePermission("network")
            enqueueHttp("GET", stringAt(args, 1, ""), null, null, stringAt(args, 2, ""))
        }))
        http.set("delete", UiFunction(UiAction { args: Varargs ->
            requirePermission("network")
            enqueueHttp("DELETE", stringAt(args, 1, ""), null, null, stringAt(args, 2, ""))
        }))
        http.set("post", UiFunction(UiAction { args: Varargs ->
            requirePermission("network")
            enqueueHttp(
                "POST",
                stringAt(args, 1, ""),
                stringAt(args, 2, ""),
                stringAt(args, 3, ""),
                stringAt(args, 4, "")
            )
        }))
        http.set("put", UiFunction(UiAction { args: Varargs ->
            requirePermission("network")
            enqueueHttp(
                "PUT",
                stringAt(args, 1, ""),
                stringAt(args, 2, ""),
                stringAt(args, 3, ""),
                stringAt(args, 4, "")
            )
        }))
        return http
    }

    private fun buildSystemTable(): LuaTable {
        val system: LuaTable = LuaTable()
        system.set("open_browser", UiFunction(UiAction { args: Varargs ->
            openUrl(stringArg(args))
        }))
        system.set("open_url", UiFunction(UiAction { args: Varargs ->
            openUrl(stringArg(args))
        }))
        system.set("to_clipboard", UiFunction(UiAction { args: Varargs ->
            requirePermission("clipboard")
            copyToClipboard(stringArg(args))
        }))
        system.set("copy_to_clipboard", UiFunction(UiAction { args: Varargs ->
            requirePermission("clipboard")
            copyToClipboard(stringArg(args))
        }))
        system.set("clipboard", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("clipboard")
            LuaValue.valueOf(readClipboard())
        }))
        system.set("vibrate", UiFunction(UiAction { args: Varargs ->
            requirePermission("vibrate")
            vibrate(numberAt(args, 1, 80.0).toLong())
        }))
        system.set(
            "lang",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    Locale.getDefault().getLanguage()
                )
            })
        )
        system.set(
            "tz",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    TimeZone.getDefault().getID()
                )
            })
        )
        system.set("tz_offset", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
            )
        }))
        system.set("battery_info", ValueFunction(ValueAction { args: Varargs -> batteryInfo() }))
        system.set("network_state", ValueFunction(ValueAction { args: Varargs -> networkState() }))
        system.set("memory", ValueFunction(ValueAction { _: Varargs -> memoryInfo() }))
        system.set("storage", ValueFunction(ValueAction { _: Varargs -> storageInfo() }))
        // Everything a system widget shows, in one call: each crossing into Lua costs, so a face reads it all at once.
        system.set("zone_time", ValueFunction(ValueAction { args: Varargs -> zoneTime(stringAt(args, 1, "")) }))
        // The place the weather setting resolved (no GPS of its own): {lat, lon, place, units}, or nil before the
        // launcher has found one.
        system.set("location", ValueFunction(ValueAction { _: Varargs ->
            requirePermission("location")
            val at = ohi.andre.consolelauncher.managers.status.WeatherManager.cachedLocation(context) ?: return@ValueAction LuaValue.NIL
            LuaTable().apply {
                set("lat", LuaValue.valueOf(at.first)); set("lon", LuaValue.valueOf(at.second))
                set("place", LuaValue.valueOf(ohi.andre.consolelauncher.managers.status.WeatherManager.placeName(context).orEmpty()))
                set("units", LuaValue.valueOf(ohi.andre.consolelauncher.managers.settings.LauncherSettings
                    .get(ohi.andre.consolelauncher.managers.xml.options.Behavior.weather_temperature_measure)?.trim().orEmpty().ifEmpty { "metric" }))
            }
        }))
        system.set("snapshot", ValueFunction(ValueAction { _: Varargs ->
            val snapshot = LuaTable()
            snapshot.set("battery", batteryInfo())
            snapshot.set("memory", memoryInfo())
            snapshot.set("storage", storageInfo())
            snapshot.set("network", networkState())
            snapshot.set("time", LuaValue.valueOf(System.currentTimeMillis() / 1000.0))
            snapshot.set("uptime", LuaValue.valueOf((android.os.SystemClock.elapsedRealtime() / 1000L).toInt()))
            snapshot
        }))
        system.set(
            "app_version",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(BuildConfig.VERSION_NAME) })
        )
        system.set(
            "app_version_code",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(BuildConfig.VERSION_CODE) })
        )
        system.set(
            "widget_id",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(id) })
        )
        system.set(
            "widget_name",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    LuaWidgetManager.getName(id)
                )
            })
        )
        return system
    }

    private fun buildLauncherTable(): LuaTable {
        val launcher = LuaTable()
        launcher.set("state", ValueFunction(ValueAction { args: Varargs ->
            val state = LuaTable()
            state.set("widget_id", LuaValue.valueOf(id))
            state.set("widget_name", LuaValue.valueOf(LuaWidgetManager.getName(id)))
            state.set("app_version", LuaValue.valueOf(BuildConfig.VERSION_NAME))
            state.set("app_version_code", LuaValue.valueOf(BuildConfig.VERSION_CODE))
            state.set("language", LuaValue.valueOf(Locale.getDefault().getLanguage()))
            state.set("timezone", LuaValue.valueOf(TimeZone.getDefault().getID()))
            state.set("battery", batteryInfo())
            state.set("network", networkState())
            state
        }))
        launcher.set("vars", ValueFunction(ValueAction { args: Varargs ->
            val vars = LuaTable()
            vars.set("launcher", LuaValue.valueOf("state, vars, command_button, module_button"))
            vars.set("apps", LuaValue.valueOf("list, find, launch_command, button"))
            vars.set("intents", LuaValue.valueOf("view, activity, button"))
            vars.set("shortcuts", LuaValue.valueOf("use_command, button"))
            vars.set("ui", LuaValue.valueOf("render, button, command_button, module_button, app_button, intent_button, shortcut_button, suggest_action, suggest_command, suggest_module, suggest_text"))
            vars
        }))
        launcher.set("command_button", UiFunction(UiAction { args: Varargs ->
            addCommandButton(stringAt(args, 1, ""), stringAt(args, 2, ""))
        }))
        launcher.set("module_button", UiFunction(UiAction { args: Varargs ->
            val label = stringAt(args, 1, "")
            val module = stringAt(args, 2, label)
            addCommandButton(label, "module -show " + module)
        }))
        return launcher
    }

    private fun buildAppsTable(): LuaTable {
        val apps = LuaTable()
        apps.set("list", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("apps")
            val limit = max(0, numberAt(args, 1, 50.0).toInt())
            val table = LuaTable()
            val entries = launchableApps()
            val count = if (limit == 0) entries.size else min(limit, entries.size)
            for (i in 0..<count) {
                table.set(i + 1, appEntryTable(entries[i]))
            }
            table
        }))
        apps.set("find", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("apps")
            val app = resolveLaunchableApp(stringArg(args))
            if (app == null) LuaValue.NIL else appEntryTable(app)
        }))
        apps.set("launch_command", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("apps")
            val app = resolveLaunchableApp(stringArg(args))
            LuaValue.valueOf(app?.command() ?: "")
        }))
        apps.set("button", UiFunction(UiAction { args: Varargs -> this.addAppButton(args) }))
        // A launcher app group (the `group` command's), in the order its apps were added: a list the user picks.
        apps.set("group", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("apps")
            val table = LuaTable()
            launcherApps()?.groupInOrder(stringArg(args).trim())?.forEachIndexed { i, info ->
                table.set(i + 1, LuaTable().also {
                    it.set("id", LuaValue.valueOf(info.write()))
                    it.set("label", LuaValue.valueOf(info.publicLabel.orEmpty()))
                    it.set("name", LuaValue.valueOf(info.publicLabel.orEmpty()))
                    it.set("package", LuaValue.valueOf(info.componentName?.packageName.orEmpty()))
                })
            }
            table
        }))
        // Opens an app by its id (from apps.group), package, component or name, counted as a launch.
        apps.set("open", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("apps")
            val target = stringArg(args).trim()
            val am = launcherApps()
            val info = am?.let { launchInfoFor(it, target) }
            if (am == null || info == null) return@ValueAction LuaValue.FALSE
            mainHandler.post { am.open(context, info) }
            LuaValue.TRUE
        }))
        // apps.group_add / group_remove / group_move(group, app[, places]) change a group as the `group` command does.
        apps.set("group_add", ValueFunction(ValueAction { args: Varargs ->
            groupChange(args) { am, group, info -> if (Tuils.find(group, am.groups) == -1) am.createGroup(group); am.addAppToGroup(group, info) }
        }))
        apps.set("group_remove", ValueFunction(ValueAction { args: Varargs ->
            groupChange(args) { am, group, info -> am.removeAppFromGroup(group, info) }
        }))
        apps.set("group_move", ValueFunction(ValueAction { args: Varargs ->
            val delta = numberAt(args, 3, 0.0).toInt()
            groupChange(args) { am, group, info -> am.moveAppInGroup(group, info, delta) }
        }))
        return apps
    }

    private fun launcherApps(): ohi.andre.consolelauncher.managers.apps.AppsManager? =
        ohi.andre.consolelauncher.managers.apps.AppsManager.instance as? ohi.andre.consolelauncher.managers.apps.AppsManager

    /** The launcher's own record of an app, by its group id, or else by package, component or name. */
    private fun launchInfoFor(am: ohi.andre.consolelauncher.managers.apps.AppsManager, target: String) =
        am.findLaunchInfo(target) ?: resolveLaunchableApp(target)?.let { app ->
            runCatching { am.shownApps().firstOrNull { it.currentProfile && it.componentName == app.component } }.getOrNull()
        }

    private fun groupChange(
        args: Varargs,
        change: (ohi.andre.consolelauncher.managers.apps.AppsManager, String, ohi.andre.consolelauncher.managers.apps.AppsManager.LaunchInfo) -> Unit
    ): LuaValue {
        requirePermission("apps")
        val group = stringAt(args, 1, "").trim()
        val target = stringAt(args, 2, "").trim()
        val am = launcherApps()
        if (group.isEmpty() || group.contains(' ') || am == null) return LuaValue.FALSE
        val info = launchInfoFor(am, target) ?: return LuaValue.FALSE
        mainHandler.post { runCatching { change(am, group, info) } }
        return LuaValue.TRUE
    }

    private fun appEntryTable(app: AppEntry): LuaTable {
        val table = LuaTable()
        table.set("name", LuaValue.valueOf(app.label))
        table.set("label", LuaValue.valueOf(app.label))
        table.set("package", LuaValue.valueOf(app.packageName))
        table.set("class", LuaValue.valueOf(app.component.className))
        table.set("component", LuaValue.valueOf(app.component.flattenToString()))
        table.set("command", LuaValue.valueOf(app.command()))
        return table
    }

    private fun buildIntentsTable(): LuaTable {
        val intents = LuaTable()
        intents.set("view", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("intents", previewReadOnly = true)
            LuaValue.valueOf("intent -view " + quoteCommandArg(stringArg(args)))
        }))
        intents.set("activity", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("intents", previewReadOnly = true)
            LuaValue.valueOf("intent -activity -n " + quoteCommandArg(stringArg(args)))
        }))
        intents.set("command", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("intents", previewReadOnly = true)
            LuaValue.valueOf(commandFromIntentSpec(args.arg(rawIndex(args, 1))) ?: "")
        }))
        intents.set("button", UiFunction(UiAction { args: Varargs -> this.addIntentButton(args) }))
        return intents
    }

    private fun buildShortcutsTable(): LuaTable {
        val shortcuts = LuaTable()
        shortcuts.set("use_command", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("shortcuts", previewReadOnly = true)
            val shortcutId = stringAt(args, 1, "")
            val app = stringAt(args, 2, "")
            val command = StringBuilder("shortcut -use ")
                .append(quoteCommandArg(shortcutId))
            if (!TextUtils.isEmpty(app)) {
                command.append(' ').append(quoteCommandArg(app))
            }
            LuaValue.valueOf(command.toString())
        }))
        shortcuts.set("button", UiFunction(UiAction { args: Varargs -> this.addShortcutButton(args) }))
        return shortcuts
    }

    private fun buildRemindersTable(): LuaTable {
        val reminders: LuaTable = LuaTable()
        reminders.set("daily", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("notifications")
            val reminderId: String = stringAt(args, 1, "")
            val title: String = stringAt(args, 2, "")
            val time: String = stringAt(args, 3, "")
            val atMillis = LuaWidgetReminderManager.nextDailyMillis(time)
            if (context == null || TextUtils.isEmpty(reminderId) || atMillis <= 0L) {
                return@ValueAction LuaValue.FALSE
            }
            LuaWidgetReminderManager.schedule(context, id, reminderId, title, atMillis, "daily")
            LuaValue.TRUE
        }))
        reminders.set("once", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("notifications")
            val reminderId: String = stringAt(args, 1, "")
            val title: String = stringAt(args, 2, "")
            val dateTime: String = stringAt(args, 3, "")
            val atMillis = LuaWidgetReminderManager.parseLocalDateTimeMillis(dateTime)
            if (context == null || TextUtils.isEmpty(reminderId) || atMillis <= 0L) {
                return@ValueAction LuaValue.FALSE
            }
            LuaWidgetReminderManager.schedule(context, id, reminderId, title, atMillis, "once")
            LuaValue.TRUE
        }))
        reminders.set("schedule", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("notifications")
            val reminderId: String = stringAt(args, 1, "")
            val title: String = stringAt(args, 2, "")
            val atSeconds = numberAt(args, 3, 0.0)
            val repeat: String = stringAt(args, 4, "once")
            val atMillis = if (atSeconds > 100000000000.0) atSeconds.toLong() else (atSeconds * 1000.0).toLong()
            if (context == null || TextUtils.isEmpty(reminderId) || atMillis <= 0L) {
                return@ValueAction LuaValue.FALSE
            }
            LuaWidgetReminderManager.schedule(context, id, reminderId, title, atMillis, repeat)
            LuaValue.TRUE
        }))
        reminders.set("cancel", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("notifications")
            if (context == null) {
                return@ValueAction LuaValue.FALSE
            }
            LuaWidgetReminderManager.cancel(context, id, stringAt(args, 1, ""))
            LuaValue.TRUE
        }))
        reminders.set("cancel_prefix", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("notifications")
            if (context == null) {
                return@ValueAction LuaValue.FALSE
            }
            LuaWidgetReminderManager.cancelPrefix(context, id, stringAt(args, 1, ""))
            LuaValue.TRUE
        }))
        reminders.set("list", ValueFunction(ValueAction { args: Varargs ->
            if (context == null) {
                return@ValueAction LuaTable()
            }
            Companion.jsonToLua(LuaWidgetReminderManager.list(context, id))
        }))
        return reminders
    }

    private fun buildAioTable(): LuaTable {
        val aio: LuaTable = LuaTable()
        aio.set("self_name", ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(id) }))
        aio.set(
            "widget_name",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    LuaWidgetManager.getName(id)
                )
            })
        )
        aio.set(
            "retui_version",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(BuildConfig.VERSION_NAME) })
        )
        aio.set("show_toast", UiFunction(UiAction { args: Varargs ->
            showToast(stringArg(args))
        }))
        aio.set("colors", ValueFunction(ValueAction { args: Varargs ->
            val colors: LuaTable = LuaTable()
            colors.set("primary_text", hex(AppearanceSettings.moduleNameTextColor()))
            colors.set(
                "secondary_text", hex(
                    Color.argb(
                        190,
                        Color.red(AppearanceSettings.moduleNameTextColor()),
                        Color.green(AppearanceSettings.moduleNameTextColor()),
                        Color.blue(AppearanceSettings.moduleNameTextColor())
                    )
                )
            )
            colors.set("button", hex(AppearanceSettings.moduleButtonBackgroundColor()))
            colors.set("button_text", hex(AppearanceSettings.moduleNameTextColor()))
            colors.set("progress", hex(AppearanceSettings.moduleNameTextColor()))
            colors.set("accent", hex(AppearanceSettings.moduleButtonBorderColor()))
            colors
        }))
        return aio
    }

    private fun buildDebugTable(): LuaTable {
        val debug: LuaTable = LuaTable()
        debug.set("log", UiFunction(UiAction { args: Varargs ->
            val text: String = stringArg(args)
            Log.d("ReTUI-Lua", id + ": " + text)
            debugLines.add(text)
            if (debugLines.size > 50) {
                debugLines.removeAt(0)
            }
            lastResult.debug = ArrayList<String?>(debugLines)
        }))
        debug.set("toast", UiFunction(UiAction { args: Varargs -> showToast(stringArg(args)) }))
        debug.set("show", UiFunction(UiAction { args: Varargs ->
            if (debugLines.isEmpty()) {
                lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_no_debug_lines_3d01e))
            } else {
                lastResult.body = appendLine(lastResult.body, TextUtils.join("\n", debugLines))
            }
        }))
        debug.set("clear", UiFunction(UiAction { args: Varargs ->
            debugLines.clear()
            lastResult.debug.clear()
        }))
        return debug
    }

    private fun buildDateTable(): LuaTable {
        val date: LuaTable = LuaTable()
        date.set(
            "now",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    System.currentTimeMillis().toDouble()
                )
            })
        )
        date.set(
            "seconds",
            ValueFunction(ValueAction { args: Varargs ->
                val table = args.arg1()
                LuaValue.valueOf(if (table.istable()) osTimeOf(table) else (System.currentTimeMillis() / 1000L).toDouble())
            })
        )
        date.set("format", ValueFunction(ValueAction { args: Varargs ->
            osDateValue(
                stringAt(args, 1, "%Y-%m-%d %H:%M:%S"),
                numberAt(args, 2, System.currentTimeMillis() / 1000.0)
            )
        }))
        date.set("parts", ValueFunction(ValueAction { args: Varargs ->
            val calendar = Calendar.getInstance()
            val table: LuaTable = LuaTable()
            table.set("year", LuaValue.valueOf(calendar.get(Calendar.YEAR)))
            table.set("month", LuaValue.valueOf(calendar.get(Calendar.MONTH) + 1))
            table.set("day", LuaValue.valueOf(calendar.get(Calendar.DAY_OF_MONTH)))
            table.set("hour", LuaValue.valueOf(calendar.get(Calendar.HOUR_OF_DAY)))
            table.set("minute", LuaValue.valueOf(calendar.get(Calendar.MINUTE)))
            table.set("second", LuaValue.valueOf(calendar.get(Calendar.SECOND)))
            table.set("weekday", LuaValue.valueOf(calendar.get(Calendar.DAY_OF_WEEK)))
            table
        }))
        return date
    }

    private fun buildFmtTable(): LuaTable {
        val fmt: LuaTable = LuaTable()
        fmt.set(
            "upper",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(stringArg(args).uppercase()) })
        )
        fmt.set(
            "lower",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(stringArg(args).lowercase()) })
        )
        fmt.set("title", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                titleCase(
                    stringArg(args)
                )
            )
        }))
        fmt.set("percent", ValueFunction(ValueAction { args: Varargs ->
            val value: Double = numberAt(args, 1, 0.0)
            val max = max(1.0, numberAt(args, 2, 100.0))
            LuaValue.valueOf(Math.round((value * 100.0) / max).toString() + "%")
        }))
        fmt.set("progress_bar", ValueFunction(ValueAction { args: Varargs ->
            val value: Double = numberAt(args, 1, 0.0)
            val max: Double = numberAt(args, 2, 100.0)
            val width = numberAt(args, 3, DEFAULT_PROGRESS_BAR_WIDTH.toDouble()).toInt()
            LuaValue.valueOf(formatProgressBar(value, max, width))
        }))
        fmt.set("bytes", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                formatBytes(
                    numberAt(args, 1, 0.0)
                )
            )
        }))
        fmt.set("round", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                Math.round(
                    numberAt(args, 1, 0.0)
                ).toDouble()
            )
        }))
        fmt.set("fixed", ValueFunction(ValueAction { args: Varargs ->
            val value: Double = numberAt(args, 1, 0.0)
            val places = max(0, min(6, numberAt(args, 2, 1.0).toInt()))
            LuaValue.valueOf(String.format(Locale.US, "%." + places + "f", value))
        }))
        fmt.set("pad_left", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                pad(
                    stringAt(args, 1, ""), numberAt(args, 2, 0.0).toInt(), true
                )
            )
        }))
        fmt.set("pad_right", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                pad(
                    stringAt(args, 1, ""), numberAt(args, 2, 0.0).toInt(), false
                )
            )
        }))
        return fmt
    }

    private fun buildClockTable(): LuaTable {
        val clock: LuaTable = LuaTable()
        clock.set("timer", ValueFunction(ValueAction { args: Varargs -> timerState() }))
        clock.set("stopwatch", ValueFunction(ValueAction { args: Varargs -> stopwatchState() }))
        clock.set("pomodoro", ValueFunction(ValueAction { args: Varargs -> pomodoroState() }))
        clock.set("format_duration", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                ClockManager.formatDuration(
                    numberAt(args, 1, 0.0).toLong()
                )
            )
        }))
        clock.set("parse_duration", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                ClockManager.parseDurationMillis(
                    stringAt(args, 1, "")
                ).toDouble()
            )
        }))
        return clock
    }

    private fun buildStringsTable(): LuaTable {
        val strings: LuaTable = LuaTable()
        strings.set("localize", ValueFunction(ValueAction { args: Varargs ->
            val first = rawIndex(args, 1)
            val key = args.arg(first).tojstring()
            val resource = when (key) {
                "lua_builtin_pomodoro_break" -> R.string.lua_builtin_pomodoro_break
                "lua_builtin_pomodoro_focus" -> R.string.lua_builtin_pomodoro_focus
                "lua_builtin_04e9462c0ff0" -> R.string.lua_builtin_04e9462c0ff0
                "lua_builtin_0aa811285aa0" -> R.string.lua_builtin_0aa811285aa0
                "lua_builtin_0c483d574e48" -> R.string.lua_builtin_0c483d574e48
                "lua_builtin_0eebb3417b5c" -> R.string.lua_builtin_0eebb3417b5c
                "lua_builtin_116ebc4830ab" -> R.string.lua_builtin_116ebc4830ab
                "lua_builtin_123a7f2fcc9a" -> R.string.lua_builtin_123a7f2fcc9a
                "lua_builtin_158f91934e68" -> R.string.lua_builtin_158f91934e68
                "lua_builtin_16b6ffdf1340" -> R.string.lua_builtin_16b6ffdf1340
                "lua_builtin_1b480158e1f3" -> R.string.lua_builtin_1b480158e1f3
                "lua_builtin_1df39aa58ad4" -> R.string.lua_builtin_1df39aa58ad4
                "lua_builtin_232f662d82ef" -> R.string.lua_builtin_232f662d82ef
                "lua_builtin_292b0901993f" -> R.string.lua_builtin_292b0901993f
                "lua_builtin_2a86ca29df01" -> R.string.lua_builtin_2a86ca29df01
                "lua_builtin_2eedfba70ea0" -> R.string.lua_builtin_2eedfba70ea0
                "lua_builtin_30ee2b094f6a" -> R.string.lua_builtin_30ee2b094f6a
                "lua_builtin_3babbd03dec4" -> R.string.lua_builtin_3babbd03dec4
                "lua_builtin_3d7f56ffea75" -> R.string.lua_builtin_3d7f56ffea75
                "lua_builtin_44c57abd888a" -> R.string.lua_builtin_44c57abd888a
                "lua_builtin_44d6538e2c52" -> R.string.lua_builtin_44d6538e2c52
                "lua_builtin_48a3661d8464" -> R.string.lua_builtin_48a3661d8464
                "lua_builtin_4c7a8d14589c" -> R.string.lua_builtin_4c7a8d14589c
                "lua_builtin_539b31b6587e" -> R.string.lua_builtin_539b31b6587e
                "lua_builtin_549877f1bb31" -> R.string.lua_builtin_549877f1bb31
                "lua_builtin_5586cf3db2af" -> R.string.lua_builtin_5586cf3db2af
                "lua_builtin_55b12130ff65" -> R.string.lua_builtin_55b12130ff65
                "lua_builtin_56e3badc4e6c" -> R.string.lua_builtin_56e3badc4e6c
                "lua_builtin_5e03c82554bb" -> R.string.lua_builtin_5e03c82554bb
                "lua_builtin_6a091eb355cc" -> R.string.lua_builtin_6a091eb355cc
                "lua_builtin_719ea396ad92" -> R.string.lua_builtin_719ea396ad92
                "lua_builtin_792c48c79564" -> R.string.lua_builtin_792c48c79564
                "lua_builtin_7995059422d9" -> R.string.lua_builtin_7995059422d9
                "lua_builtin_8362faf545e2" -> R.string.lua_builtin_8362faf545e2
                "lua_builtin_8c1c89354410" -> R.string.lua_builtin_8c1c89354410
                "lua_builtin_95992c12d846" -> R.string.lua_builtin_95992c12d846
                "lua_builtin_9869e506c38f" -> R.string.lua_builtin_9869e506c38f
                "lua_builtin_9c13915092a7" -> R.string.lua_builtin_9c13915092a7
                "lua_builtin_9c3d5197daac" -> R.string.lua_builtin_9c3d5197daac
                "lua_builtin_9d9cec22f36f" -> R.string.lua_builtin_9d9cec22f36f
                "lua_builtin_9e253470c876" -> R.string.lua_builtin_9e253470c876
                "lua_builtin_ac4735e1d1d9" -> R.string.lua_builtin_ac4735e1d1d9
                "lua_builtin_af74f7c5362a" -> R.string.lua_builtin_af74f7c5362a
                "lua_builtin_b04ba49f8486" -> R.string.lua_builtin_b04ba49f8486
                "lua_builtin_b061094464b9" -> R.string.lua_builtin_b061094464b9
                "lua_builtin_b52af31ecd75" -> R.string.lua_builtin_b52af31ecd75
                "lua_builtin_bcc61965f271" -> R.string.lua_builtin_bcc61965f271
                "lua_builtin_bd604d99e75e" -> R.string.lua_builtin_bd604d99e75e
                "lua_builtin_c44623f31dda" -> R.string.lua_builtin_c44623f31dda
                "lua_builtin_c5c27a7c4ac7" -> R.string.lua_builtin_c5c27a7c4ac7
                "lua_builtin_c6f9a6dcc58b" -> R.string.lua_builtin_c6f9a6dcc58b
                "lua_builtin_c7f73bb54d92" -> R.string.lua_builtin_c7f73bb54d92
                "lua_builtin_df5493c10c23" -> R.string.lua_builtin_df5493c10c23
                "lua_builtin_e9e0d8e560ea" -> R.string.lua_builtin_e9e0d8e560ea
                "lua_builtin_edf830938e9f" -> R.string.lua_builtin_edf830938e9f
                "lua_builtin_eee5eb604781" -> R.string.lua_builtin_eee5eb604781
                "lua_builtin_ef56d82ad7ac" -> R.string.lua_builtin_ef56d82ad7ac
                "lua_builtin_f168b719cf9f" -> R.string.lua_builtin_f168b719cf9f
                "lua_builtin_f624afb9f371" -> R.string.lua_builtin_f624afb9f371
                "lua_builtin_f6fdbe48dc54" -> R.string.lua_builtin_f6fdbe48dc54
                else -> return@ValueAction LuaValue.valueOf(key)
            }
            val values = (first + 1..args.narg()).map { args.arg(it).tojstring() }.toTypedArray()
            LuaValue.valueOf(if (values.isEmpty()) context.getString(resource) else context.getString(resource, *values))
        }))
        strings.set(
            "trim",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(stringArg(args).trim { it <= ' ' }) })
        )
        strings.set("contains", ValueFunction(ValueAction { args: Varargs ->
            if (stringAt(args, 1, "").contains(
                    stringAt(args, 2, "")
                )
            ) LuaValue.TRUE else LuaValue.FALSE
        }))
        strings.set("starts_with", ValueFunction(ValueAction { args: Varargs ->
            if (stringAt(args, 1, "").startsWith(
                    stringAt(args, 2, "")
                )
            ) LuaValue.TRUE else LuaValue.FALSE
        }))
        strings.set("ends_with", ValueFunction(ValueAction { args: Varargs ->
            if (stringAt(args, 1, "").endsWith(
                    stringAt(args, 2, "")
                )
            ) LuaValue.TRUE else LuaValue.FALSE
        }))
        strings.set("replace", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                stringAt(args, 1, "").replace(stringAt(args, 2, ""), stringAt(args, 3, ""))
            )
        }))
        strings.set("split", ValueFunction(ValueAction { args: Varargs ->
            val text: String = stringAt(args, 1, "")
            val delimiter: String = stringAt(args, 2, ",")
            val table: LuaTable = LuaTable()
            val parts: Array<String?> =
                text.split(Pattern.quote(delimiter).toRegex()).toTypedArray()
            for (i in parts.indices) {
                table.set(i + 1, LuaValue.valueOf(parts[i]))
            }
            table
        }))
        strings.set("join", ValueFunction(ValueAction { args: Varargs ->
            LuaValue.valueOf(
                TextUtils.join(
                    stringAt(args, 2, ","), tableStrings(tableArg(args))
                )
            )
        }))
        return strings
    }

    private fun buildColorsTable(): LuaTable {
        return colorsTable()
    }

    private fun timerState(): LuaTable {
        val table: LuaTable = LuaTable()
        if (context == null) {
            table.set("running", LuaValue.FALSE)
            table.set("remaining_ms", LuaValue.ZERO)
            table.set("total_ms", LuaValue.ZERO)
            table.set("elapsed_ms", LuaValue.ZERO)
            return table
        }
        val clockManager: ClockManager = ClockManager.getInstance(context)
        val remaining: Long = clockManager.timerRemainingMillis
        val total: Long = clockManager.timerTotalMillis
        table.set("running", if (clockManager.isTimerRunning) LuaValue.TRUE else LuaValue.FALSE)
        table.set("remaining_ms", LuaValue.valueOf(remaining.toDouble()))
        table.set("total_ms", LuaValue.valueOf(total.toDouble()))
        table.set("elapsed_ms", LuaValue.valueOf(max(0L, total - remaining).toDouble()))
        return table
    }

    private fun stopwatchState(): LuaTable {
        val table: LuaTable = LuaTable()
        if (context == null) {
            table.set("running", LuaValue.FALSE)
            table.set("elapsed_ms", LuaValue.ZERO)
            return table
        }
        val clockManager: ClockManager = ClockManager.getInstance(context)
        table.set("running", if (clockManager.isStopwatchRunning) LuaValue.TRUE else LuaValue.FALSE)
        table.set("elapsed_ms", LuaValue.valueOf(clockManager.stopwatchElapsedMillis.toDouble()))
        return table
    }

    private fun pomodoroState(): LuaTable {
        val table: LuaTable = LuaTable()
        if (context == null) {
            table.set("running", LuaValue.FALSE)
            table.set("remaining_ms", LuaValue.ZERO)
            table.set("total_ms", LuaValue.ZERO)
            table.set("elapsed_ms", LuaValue.ZERO)
            table.set("task", "")
            table.set("type", "idle")
            table.set("cycle", LuaValue.ZERO)
            return table
        }
        val pomodoro: PomodoroManager = PomodoroManager.getInstance(context)
        val remaining: Long = pomodoro.remainingMillis
        val total: Long = pomodoro.totalDuration
        val type = pomodoro.currentType.name.lowercase()
        table.set("running", if (pomodoro.isRunning) LuaValue.TRUE else LuaValue.FALSE)
        table.set("remaining_ms", LuaValue.valueOf(remaining.toDouble()))
        table.set("total_ms", LuaValue.valueOf(total.toDouble()))
        table.set("elapsed_ms", LuaValue.valueOf(max(0L, total - remaining).toDouble()))
        table.set(
            "task",
            LuaValue.valueOf(if (pomodoro.taskName == null) "" else pomodoro.taskName)
        )
        table.set("type", LuaValue.valueOf(type))
        table.set("cycle", LuaValue.valueOf(pomodoro.completedFocuses))
        return table
    }

    private fun safeOsTable(): LuaTable {
        val safe: LuaTable = LuaTable()
        safe.set(
            "clock",
            ValueFunction(ValueAction { args: Varargs -> LuaValue.valueOf(System.nanoTime() / 1000000000.0) })
        )
        safe.set(
            "time",
            ValueFunction(ValueAction { args: Varargs ->
                val table = args.arg1()
                LuaValue.valueOf(if (table.istable()) osTimeOf(table) else (System.currentTimeMillis() / 1000L).toDouble())
            })
        )
        safe.set(
            "difftime",
            ValueFunction(ValueAction { args: Varargs ->
                LuaValue.valueOf(
                    numberAt(
                        args,
                        1,
                        0.0
                    ) - numberAt(args, 2, 0.0)
                )
            })
        )
        safe.set("date", ValueFunction(ValueAction { args: Varargs ->
            osDateValue(
                stringAt(args, 1, "%Y-%m-%d %H:%M:%S"),
                numberAt(args, 2, System.currentTimeMillis() / 1000.0)
            )
        }))
        return safe
    }

    private fun enqueueHttp(
        method: String?,
        url: String?,
        body: String?,
        mediaType: String?,
        callbackId: String?
    ) {
        if (TextUtils.isEmpty(url)) {
            handleNetworkError(callbackId, "empty url")
            return
        }
        try {
            // Some public APIs (Wikimedia's among them) refuse a bare client name, so widgets say who they are.
            val builder = Request.Builder().url(url!!).header("User-Agent", WIDGET_USER_AGENT)
            for (header in httpHeaders.entries) {
                builder.header(header.key!!, header.value!!)
            }
            if ("POST" == method || "PUT" == method) {
                val type: MediaType? =
                    if (TextUtils.isEmpty(mediaType)) TEXT_MEDIA_TYPE else mediaType!!.toMediaTypeOrNull()
                val requestBody: RequestBody = RequestBody.create(
                    if (type == null) TEXT_MEDIA_TYPE else type,
                    if (body == null) "" else body
                )
                if ("POST" == method) {
                    builder.post(requestBody)
                } else {
                    builder.put(requestBody)
                }
            } else if ("DELETE" == method) {
                builder.delete()
            } else {
                builder.get()
            }
            HTTP_CLIENT.newCall(builder.build()).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    handleNetworkError(callbackId, e.message)
                }

                @Throws(IOException::class)
                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.body.use { responseBody ->
                            val text =
                                if (responseBody == null) "" else readLimitedResponse(responseBody)
                            handleNetworkResult(callbackId, text, response.code, response.headers)
                        }
                    } catch (e: IOException) {
                        handleNetworkError(callbackId, e.message)
                    }
                }
            })
        } catch (e: Exception) {
            handleNetworkError(callbackId, e.message)
        }
    }

    /**
     * calendar.allowed() · calendar.events(days) → {id, title, location, begin, ["end"], all_day} sorted by start, times in
     * epoch seconds (an all-day event starts at local midnight of its day) · calendar.reminders() → upcoming launcher
     * reminders {title, at} · calendar.open(id) opens an event in the calendar app.
     */
    private fun buildCalendarTable(): LuaTable {
        val calendar = LuaTable()
        val allowed = { ohi.andre.consolelauncher.managers.modules.UpcomingEventsManager.hasCalendarPermission(context) }
        calendar.set("allowed", ValueFunction(ValueAction { _: Varargs -> LuaValue.valueOf(preview || allowed()) }))
        calendar.set("allow", ValueFunction(ValueAction { _: Varargs ->
            if (preview) return@ValueAction LuaValue.FALSE
            requirePermission("calendar")
            LuaValue.valueOf(runCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess)
        }))
        calendar.set("events", ValueFunction(ValueAction { args: Varargs ->
            if (preview) return@ValueAction PreviewSamples.events(context)
            requirePermission("calendar")
            val days = numberAt(args, 1, 7.0).toInt().coerceIn(1, 62)
            val out = LuaTable()
            if (!allowed()) return@ValueAction out
            val now = System.currentTimeMillis()
            val dayStart = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val builder = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon()
            android.content.ContentUris.appendId(builder, dayStart - 86_400_000L)
            android.content.ContentUris.appendId(builder, now + days * 86_400_000L)
            runCatching {
                context.contentResolver.query(builder.build(), arrayOf(
                    android.provider.CalendarContract.Instances.EVENT_ID, android.provider.CalendarContract.Instances.TITLE,
                    android.provider.CalendarContract.Instances.EVENT_LOCATION, android.provider.CalendarContract.Instances.BEGIN,
                    android.provider.CalendarContract.Instances.END, android.provider.CalendarContract.Instances.ALL_DAY),
                    null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                    var n = 0
                    while (c.moveToNext() && n < 60) {
                        val allDay = c.getInt(5) == 1
                        var begin = c.getLong(3); var end = c.getLong(4)
                        if (allDay) { begin = utcDayToLocal(begin); end = utcDayToLocal(end) }
                        if (end <= now && !(allDay && end > dayStart)) continue
                        val e = LuaTable()
                        e.set("id", LuaValue.valueOf(c.getLong(0).toDouble()))
                        e.set("title", LuaValue.valueOf(c.getString(1).orEmpty()))
                        e.set("location", LuaValue.valueOf(c.getString(2).orEmpty()))
                        e.set("begin", LuaValue.valueOf(begin / 1000.0))
                        e.set("end", LuaValue.valueOf(end / 1000.0))
                        e.set("all_day", LuaValue.valueOf(allDay))
                        out.set(++n, e)
                    }
                }
            }
            out
        }))
        calendar.set("reminders", ValueFunction(ValueAction { _: Varargs ->
            if (preview) return@ValueAction PreviewSamples.reminders(context)
            requirePermission("calendar")
            val out = LuaTable()
            runCatching { ohi.andre.consolelauncher.managers.modules.ReminderManager.list(context) }.getOrDefault(mutableListOf())
                .filter { it.atMillis >= System.currentTimeMillis() }.sortedBy { it.atMillis }.take(20)
                .forEachIndexed { k, r -> out.set(k + 1, LuaTable().also { it.set("title", LuaValue.valueOf(r.title.orEmpty())); it.set("at", LuaValue.valueOf(r.atMillis / 1000.0)) }) }
            out
        }))
        calendar.set("open", ValueFunction(ValueAction { args: Varargs ->
            if (preview) return@ValueAction LuaValue.FALSE
            requirePermission("calendar")
            val id = numberAt(args, 1, -1.0).toLong()
            val uri = if (id >= 0) android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, id)
                else android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()
            LuaValue.valueOf(runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess)
        }))
        return calendar
    }

    /** All-day events are stored at UTC midnight; this is the same calendar day at local midnight. */
    private fun utcDayToLocal(utcMillis: Long): Long {
        val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
        return java.util.Calendar.getInstance().apply {
            clear(); set(utc.get(java.util.Calendar.YEAR), utc.get(java.util.Calendar.MONTH), utc.get(java.util.Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    /**
     * music.now() → {title, artist, app, position, duration (seconds), playing} or nil when nothing holds a session (or
     * there is no notification access) · music.send("toggle"|"next"|"previous") · music.open() opens the player.
     */
    private fun buildMusicTable(): LuaTable {
        val music = LuaTable()
        val control = ohi.andre.consolelauncher.managers.music.ExternalMusicControl
        music.set("now", ValueFunction(ValueAction { _: Varargs ->
            if (preview) return@ValueAction PreviewSamples.track(context)
            requirePermission("media")
            val now = runCatching { control.nowPlaying(context) }.getOrNull() ?: return@ValueAction LuaValue.NIL
            if (now.title.isNullOrBlank()) return@ValueAction LuaValue.NIL
            LuaTable().also {
                it.set("title", LuaValue.valueOf(now.title))
                it.set("artist", LuaValue.valueOf(now.artist.orEmpty()))
                it.set("app", LuaValue.valueOf(appLabel(now.pkg)))
                it.set("position", LuaValue.valueOf((now.position / 1000L).toInt()))
                it.set("duration", LuaValue.valueOf((now.duration / 1000L).toInt()))
                it.set("playing", LuaValue.valueOf(now.playing))
            }
        }))
        music.set("send", ValueFunction(ValueAction { args: Varargs ->
            if (preview) return@ValueAction LuaValue.FALSE
            requirePermission("media")
            val action = when (stringAt(args, 1, "")) {
                "next" -> ohi.andre.consolelauncher.managers.music.ExternalMusicControl.Action.NEXT
                "previous", "prev" -> ohi.andre.consolelauncher.managers.music.ExternalMusicControl.Action.PREVIOUS
                else -> ohi.andre.consolelauncher.managers.music.ExternalMusicControl.Action.PLAY_PAUSE
            }
            runCatching { control.send(context, action) }
            LuaValue.TRUE
        }))
        music.set("allowed", ValueFunction(ValueAction { _: Varargs -> LuaValue.valueOf(preview || listenerAllowed()) }))
        music.set("allow", ValueFunction(ValueAction { _: Varargs -> if (preview) LuaValue.FALSE else { requirePermission("media"); openListenerSettings() } }))
        music.set("open", ValueFunction(ValueAction { _: Varargs ->
            if (preview) return@ValueAction LuaValue.FALSE
            requirePermission("media")
            LuaValue.valueOf(runCatching { control.open(context) }.getOrDefault(false))
        }))
        return music
    }

    /** Notification access, which both the notification list and the music sessions depend on. */
    private fun listenerAllowed() = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    private fun openListenerSettings() = LuaValue.valueOf(runCatching {
        context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess)

    private fun appLabel(pkg: String?): String = if (pkg.isNullOrBlank()) "" else runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /**
     * notifications.list() → newest first {key, app, title, text, time (epoch s)}; empty without notification access ·
     * notifications.open(key) · notifications.clear(key).
     */
    private fun buildNotificationsTable(): LuaTable {
        val table = LuaTable()
        val feed = { ohi.andre.consolelauncher.managers.notifications.NotificationService.feed.filter { !it.groupSummary }.sortedByDescending { it.time } }
        table.set("list", ValueFunction(ValueAction { _: Varargs ->
            if (preview) return@ValueAction PreviewSamples.notifications(context)
            requirePermission("notifications-read")
            val out = LuaTable()
            feed().forEachIndexed { k, n ->
                out.set(k + 1, LuaTable().also {
                    it.set("key", LuaValue.valueOf(n.key.orEmpty()))
                    it.set("app", LuaValue.valueOf((n.appName ?: n.pkg).orEmpty()))
                    it.set("title", LuaValue.valueOf(n.title.orEmpty()))
                    it.set("text", LuaValue.valueOf((n.body?.takeIf { b -> b.isNotBlank() } ?: n.text).orEmpty().replace('\n', ' ')))
                    it.set("time", LuaValue.valueOf(n.time / 1000.0))
                })
            }
            out
        }))
        table.set("allowed", ValueFunction(ValueAction { _: Varargs -> LuaValue.valueOf(preview || listenerAllowed()) }))
        table.set("allow", ValueFunction(ValueAction { _: Varargs -> if (preview) LuaValue.FALSE else { requirePermission("notifications-read"); openListenerSettings() } }))
        table.set("open", ValueFunction(ValueAction { args: Varargs ->
            if (preview) return@ValueAction LuaValue.FALSE
            requirePermission("notifications-read")
            val key = stringAt(args, 1, "")
            val n = feed().firstOrNull { it.key == key } ?: return@ValueAction LuaValue.FALSE
            LuaValue.valueOf(runCatching { ohi.andre.consolelauncher.tuils.Tuils.sendPendingIntent(context, n.pendingIntent) }.isSuccess)
        }))
        table.set("clear", ValueFunction(ValueAction { args: Varargs ->
            if (preview) return@ValueAction LuaValue.FALSE
            requirePermission("notifications-read")
            ohi.andre.consolelauncher.managers.notifications.NotificationService.requestDismiss(context, stringAt(args, 1, ""))
            LuaValue.TRUE
        }))
        return table
    }

    /** Tells this engine's Termux results apart from other engines' (two tiles may run the same widget). */
    private val termuxToken = java.util.UUID.randomUUID().toString().substring(0, 8)
    private var termuxReceiver: android.content.BroadcastReceiver? = null

    /**
     * termux.run(command, callback_id) runs a shell line in Termux in the background; the answer arrives as
     * on_termux_result_<id>(stdout, stderr, code, hint) (or on_termux_result). hint names the package to install when
     * the command is missing. termux.status() says whether Termux is there and lets the launcher run commands.
     */
    private fun buildTermuxTable(): LuaTable {
        val termux = LuaTable()
        termux.set("status", ValueFunction(ValueAction { _: Varargs ->
            val status = ohi.andre.consolelauncher.managers.termux.TermuxBridgeManager.status(context)
            LuaTable().also {
                it.set("installed", LuaValue.valueOf(status.termuxInstalled))
                it.set("allowed", LuaValue.valueOf(status.runCommandGranted))
            }
        }))
        // termux.open(command) opens a Termux session in the launcher's workspace running the line, for things to read.
        termux.set("open", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("termux")
            val command = stringArg(args).trim()
            if (command.isEmpty()) return@ValueAction LuaValue.FALSE
            mainHandler.post { ohi.andre.consolelauncher.managers.termux.TermuxWorkspaceActivity.open(context, command) }
            LuaValue.TRUE
        }))
        termux.set("run", ValueFunction(ValueAction { args: Varargs ->
            requirePermission("termux")
            val command = stringArg(args)
            val callbackId = stringAt(args, 2, "")
            runInTermux(command, callbackId)
            LuaValue.TRUE
        }))
        return termux
    }

    private fun runInTermux(command: String?, callbackId: String?) {
        val bridge = ohi.andre.consolelauncher.managers.termux.TermuxBridgeManager
        val status = bridge.status(context)
        val problem = when {
            command.isNullOrBlank() -> "empty command"
            !status.termuxInstalled -> "Termux is not installed"
            !status.runCommandGranted -> {
                bridge.requestRunCommandPermissionIfPossible(context)
                "allow Re:TUI to run Termux commands (Android settings > Re:TUI > permissions)"
            }
            else -> null
        }
        if (problem != null) { handleTermuxResult(callbackId, "", problem, -1); return }
        if (termuxReceiver == null) {
            termuxReceiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val path = intent.getStringExtra(ohi.andre.consolelauncher.UIManager.EXTRA_TERMUX_RESULT_PATH) ?: return
                    val prefix = "$TERMUX_RESULT_PREFIX$termuxToken:"
                    if (!path.startsWith(prefix)) return
                    val error = intent.getStringExtra(ohi.andre.consolelauncher.UIManager.EXTRA_TERMUX_RESULT_ERROR)
                    handleTermuxResult(path.removePrefix(prefix),
                        intent.getStringExtra(ohi.andre.consolelauncher.UIManager.EXTRA_TERMUX_RESULT_STDOUT).orEmpty(),
                        listOfNotNull(intent.getStringExtra(ohi.andre.consolelauncher.UIManager.EXTRA_TERMUX_RESULT_STDERR), error).filter { it.isNotBlank() }.joinToString("\n"),
                        intent.getIntExtra(ohi.andre.consolelauncher.UIManager.EXTRA_TERMUX_RESULT_EXIT_CODE, -1))
                }
            }.also {
                androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(context.applicationContext)
                    .registerReceiver(it, IntentFilter(ohi.andre.consolelauncher.UIManager.ACTION_TERMUX_RESULT))
            }
        }
        runCatching {
            bridge.startRunCommand(context, bridge.TERMUX_SH, null,
                bridge.createResultPendingIntent(context, "$TERMUX_RESULT_PREFIX$termuxToken:${callbackId.orEmpty()}", null),
                arrayOf("-c", command, "retui"))
        }.onFailure { handleTermuxResult(callbackId, "", it.message ?: "could not reach Termux", -1) }
    }

    private fun handleTermuxResult(callbackId: String?, stdout: String, stderr: String, code: Int) {
        if (disposed) return
        val hint = if (code == 127) missingPackageHint(stderr) else ""
        workHandler.post(Runnable {
            if (disposed) return@Runnable
            val result: RenderResult?
            synchronized(this@LuaWidgetEngine) {
                try {
                    ensureLoaded()
                    val before = lastResult
                    newResult()
                    val values = arrayOf<LuaValue>(LuaValue.valueOf(stdout), LuaValue.valueOf(stderr), LuaValue.valueOf(code), LuaValue.valueOf(hint))
                    val callback = callbackName("on_termux_result", callbackId)
                    if (!callIfPresent(callback, *values) && "on_termux_result" != callback) callIfPresent("on_termux_result", *values)
                    persistPrefs()
                    // A reply that draws nothing (a failed fetch it ignores) leaves the last drawing up.
                    if (lastResult.layoutJson.isNullOrEmpty() && lastResult.body.isNullOrEmpty() && lastResult.error.isNullOrEmpty())
                        lastResult = before.copy().also { it.tickIntervalMs = tickIntervalMs }
                } catch (e: Throwable) {
                    lastResult = errorResult(e)
                }
                result = lastResult.copy()
            }
            notifyUpdate(result!!)
        })
    }

    private fun handleNetworkResult(
        callbackId: String?,
        body: String,
        code: Int,
        headers: Headers?
    ) {
        if (disposed) return
        workHandler.post(Runnable {
            if (disposed) return@Runnable
            val result: RenderResult?
            synchronized(this@LuaWidgetEngine) {
                try {
                    ensureLoaded()
                    val before = lastResult
                    newResult()
                    val callback: String? = callbackName("on_network_result", callbackId)
                    val headerTable: LuaTable = headersToLua(headers)
                    if (!callIfPresent(
                            callback,
                            LuaValue.valueOf(body),
                            LuaValue.valueOf(code),
                            headerTable
                        )
                        && "on_network_result" != callback
                    ) {
                        callIfPresent(
                            "on_network_result",
                            LuaValue.valueOf(body),
                            LuaValue.valueOf(code),
                            headerTable
                        )
                    }
                    persistPrefs()
                    // A reply that draws nothing (a failed fetch it ignores) leaves the last drawing up.
                    if (lastResult.layoutJson.isNullOrEmpty() && lastResult.body.isNullOrEmpty() && lastResult.error.isNullOrEmpty())
                        lastResult = before.copy().also { it.tickIntervalMs = tickIntervalMs }
                } catch (e: Throwable) {
                    lastResult = errorResult(e)
                }
                result = lastResult.copy()
            }
            notifyUpdate(result!!)
        })
    }

    private fun handleNetworkError(callbackId: String?, error: String?) {
        if (disposed) return
        workHandler.post(Runnable {
            if (disposed) return@Runnable
            val result: RenderResult?
            synchronized(this@LuaWidgetEngine) {
                try {
                    ensureLoaded()
                    val before = lastResult
                    newResult()
                    val callback: String? = callbackName("on_network_error", callbackId)
                    if (!callIfPresent(
                            callback,
                            LuaValue.valueOf(if (error == null) context.getString(R.string.lua_runtime_luawidgetengine_network_error_7eb7b) else error)
                        )
                        && "on_network_error" != callback
                    ) {
                        callIfPresent(
                            "on_network_error",
                            LuaValue.valueOf(if (error == null) context.getString(R.string.lua_runtime_luawidgetengine_network_error_7eb7b) else error)
                        )
                    }
                    if (TextUtils.isEmpty(lastResult.body) && lastResult.buttons.isEmpty()) {
                        lastResult.body =
                            context.getString(R.string.lua_runtime_luawidgetengine_network_error_116eb, (if (error == null) "unknown" else error))
                    }
                    persistPrefs()
                    // A reply that draws nothing (a failed fetch it ignores) leaves the last drawing up.
                    if (lastResult.layoutJson.isNullOrEmpty() && lastResult.body.isNullOrEmpty() && lastResult.error.isNullOrEmpty())
                        lastResult = before.copy().also { it.tickIntervalMs = tickIntervalMs }
                } catch (e: Throwable) {
                    lastResult = errorResult(e)
                }
                result = lastResult.copy()
            }
            notifyUpdate(result!!)
        })
    }

    private fun notifyUpdate(result: RenderResult) {
        if (updateListener != null) {
            updateListener.onUpdate(id, result.copy())
        }
    }

    private fun requirePermission(permission: String?, previewReadOnly: Boolean = false) {
        if (preview && !previewReadOnly && permission != "active-tick") {
            throw LuaError("Preview blocked $permission access. Open the approved module to use this capability.")
        }
        // A preview's ticks never fire, so asking for one is harmless even before approval.
        if (preview && permission == "active-tick") return
        val normalized = if (permission == null) "" else permission.trim { it <= ' ' }.lowercase()
        if (!approvedPermissions.contains(normalized)) {
            throw LuaError(
                (context.getString(R.string.lua_runtime_luawidgetengine_permission_required_add_permissions_and_ru_aaa0a, normalized, normalized, id))
            )
        }
    }

    private fun addValueAction(args: Varargs) {
        val label: String = stringAt(args, 1, "")
        val value: String = stringAt(args, 2, label)
        if (!TextUtils.isEmpty(label)) {
            lastResult.valueActions.add(RenderValueAction(label, value))
        }
    }

    private fun addSuggestionAction(args: Varargs) {
        val label: String = stringAt(args, 1, "")
        val value: String = stringAt(args, 2, label)
        if (!TextUtils.isEmpty(label)) {
            addSuggestionCommand(label, "module -action " + id + " " + quoteCommandArg(value))
        }
    }

    private fun addSuggestionModule(args: Varargs) {
        val module: String = stringAt(args, 1, "")
        val label: String = stringAt(args, 2, module)
        if (!TextUtils.isEmpty(module)) {
            addSuggestionCommand(label, "module -show " + module)
        }
    }

    private fun addSuggestionText(args: Varargs) {
        val text: String = stringArg(args)
        if (!TextUtils.isEmpty(text)) {
            addSuggestionCommand(text, text)
        }
    }

    private fun addSuggestionCommand(label: String?, command: String?) {
        if (!TextUtils.isEmpty(label) && !TextUtils.isEmpty(command)) {
            lastResult.suggestions.add(RenderAction(label, command))
        }
    }

    private fun setLayout(args: Varargs) {
        val value: LuaValue = args.arg(rawIndex(args, 1))
        if (!value.istable()) {
            lastResult.layoutJson = ""
            lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_layout_schema_7cc62))
            return
        }
        try {
            val jsonValue: Any? = luaToJson(value)
            lastResult.layoutJson = if (jsonValue is JSONObject || jsonValue is JSONArray) {
                jsonValue.toString()
            } else {
                ""
            }
        } catch (e: Exception) {
            lastResult.layoutJson = ""
            lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_layout_schema_02f61, e.message))
        }
    }

    private fun addButton(args: Varargs) {
        val label: String = stringAt(args, 1, "")
        if (TextUtils.isEmpty(label)) {
            return
        }
        val action = args.arg(rawIndex(args, 2))
        if (action.isnil()) {
            lastResult.buttons.add(label)
            return
        }
        val command = commandFromAction(action)
        if (!TextUtils.isEmpty(command)) {
            addCommandButton(label, command)
        } else {
            lastResult.buttons.add(label)
        }
    }

    private fun addCommandButton(label: String?, command: String?) {
        if (!TextUtils.isEmpty(label) && !TextUtils.isEmpty(command)) {
            lastResult.commands.add(RenderAction(label, command))
        }
    }

    private fun addAppButton(args: Varargs) {
        requirePermission("apps")
        val label = stringAt(args, 1, "")
        val target = stringAt(args, 2, label)
        val app = resolveLaunchableApp(target)
        if (app == null) {
            lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_app_not_found_ebb50, target))
            return
        }
        addCommandButton(if (TextUtils.isEmpty(label)) app.label else label, app.command())
    }

    private fun addIntentButton(args: Varargs) {
        requirePermission("intents")
        val label = stringAt(args, 1, "")
        val action = args.arg(rawIndex(args, 2))
        val command = commandFromIntentSpec(action)
        if (TextUtils.isEmpty(command)) {
            lastResult.body = appendLine(lastResult.body, context.getString(R.string.lua_runtime_luawidgetengine_invalid_intent_button_f9f82, label))
            return
        }
        addCommandButton(label, command)
    }

    private fun addShortcutButton(args: Varargs) {
        requirePermission("shortcuts")
        val label = stringAt(args, 1, "")
        val shortcutId = stringAt(args, 2, "")
        val app = stringAt(args, 3, "")
        if (TextUtils.isEmpty(label) || TextUtils.isEmpty(shortcutId)) {
            return
        }
        val command = StringBuilder("shortcut -use ")
            .append(quoteCommandArg(shortcutId))
        if (!TextUtils.isEmpty(app)) {
            command.append(' ').append(quoteCommandArg(app))
        }
        addCommandButton(label, command.toString())
    }

    private fun commandFromAction(action: LuaValue): String? {
        if (action.isstring()) {
            return action.tojstring()
        }
        if (!action.istable()) {
            return ""
        }
        val type = action.get("type").optjstring("").trim { it <= ' ' }.lowercase()
        if ("command" == type) {
            return action.get("value").optjstring(action.get("command").optjstring(""))
        }
        if ("module" == type) {
            val module = action.get("value").optjstring(action.get("module").optjstring(""))
            return if (TextUtils.isEmpty(module)) "" else "module -show " + module
        }
        if ("app" == type) {
            requirePermission("apps")
            val target = action.get("value").optjstring(action.get("package").optjstring(""))
            val app = resolveLaunchableApp(target)
            return app?.command() ?: ""
        }
        if ("intent" == type) {
            requirePermission("intents")
            return commandFromIntentSpec(action)
        }
        if ("shortcut" == type) {
            requirePermission("shortcuts")
            val shortcutId = action.get("value").optjstring(action.get("id").optjstring(""))
            val app = action.get("app").optjstring("")
            if (TextUtils.isEmpty(shortcutId)) {
                return ""
            }
            val command = StringBuilder("shortcut -use ")
                .append(quoteCommandArg(shortcutId))
            if (!TextUtils.isEmpty(app)) {
                command.append(' ').append(quoteCommandArg(app))
            }
            return command.toString()
        }
        return action.get("command").optjstring("")
    }

    private fun commandFromIntentSpec(spec: LuaValue): String? {
        if (spec.isstring()) {
            return "intent -view " + quoteCommandArg(spec.tojstring())
        }
        if (!spec.istable()) {
            return ""
        }

        val uri = firstString(spec, "uri", "intent_uri")
        if (!TextUtils.isEmpty(uri)) {
            return "intent -uri " + quoteCommandArg(uri)
        }

        val view = firstString(spec, "view", "url", "data")
        val mode = firstString(spec, "mode", "type").lowercase()
        val action = firstString(spec, "action")
        val component = firstString(spec, "component", "name")
        val pkg = firstString(spec, "package", "pkg")
        val mime = firstString(spec, "mime", "mime_type")
        if (TextUtils.isEmpty(view)
            && TextUtils.isEmpty(action)
            && TextUtils.isEmpty(component)
            && TextUtils.isEmpty(pkg)
            && TextUtils.isEmpty(mime)
        ) {
            return ""
        }

        if (("view" == mode || TextUtils.isEmpty(mode))
            && !TextUtils.isEmpty(view)
            && TextUtils.isEmpty(action)
            && TextUtils.isEmpty(component)
            && TextUtils.isEmpty(pkg)
            && TextUtils.isEmpty(mime)
        ) {
            return "intent -view " + quoteCommandArg(view)
        }

        val command = StringBuilder("intent -activity")
        if (!TextUtils.isEmpty(action)) {
            command.append(" -a ").append(quoteCommandArg(action))
        }
        if (!TextUtils.isEmpty(view)) {
            command.append(" -d ").append(quoteCommandArg(view))
        }
        if (!TextUtils.isEmpty(mime)) {
            command.append(" -t ").append(quoteCommandArg(mime))
        }
        if (!TextUtils.isEmpty(pkg)) {
            command.append(" -p ").append(quoteCommandArg(pkg))
        }
        if (!TextUtils.isEmpty(component)) {
            command.append(" -n ").append(quoteCommandArg(component))
        }
        return command.toString()
    }

    private fun firstString(table: LuaValue, vararg names: String): String {
        for (name in names) {
            val value = table.get(name)
            if (!value.isnil()) {
                val text = value.optjstring("")
                if (!TextUtils.isEmpty(text)) {
                    return text
                }
            }
        }
        return ""
    }

    private fun quoteCommandArg(value: String?): String {
        var safe = if (value == null) "" else value
        safe = safe.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", " ")
            .replace("\n", " ")
        return "\"" + safe + "\""
    }

    private fun resolveLaunchableApp(target: String?): AppEntry? {
        val query = if (target == null) "" else target.trim { it <= ' ' }
        if (TextUtils.isEmpty(query) || context == null) {
            return null
        }
        val apps = launchableApps()
        val lower = query.lowercase(Locale.getDefault())
        var partial: AppEntry? = null
        for (app in apps) {
            if (TextUtils.equals(app.packageName, query)
                || TextUtils.equals(app.component.flattenToString(), query)
                || TextUtils.equals(app.label, query)
                || TextUtils.equals(app.label.lowercase(Locale.getDefault()), lower)
            ) {
                return app
            }
            if (partial == null
                && (app.label.lowercase(Locale.getDefault()).contains(lower)
                        || app.packageName.lowercase(Locale.getDefault()).contains(lower))
            ) {
                partial = app
            }
        }
        return partial
    }

    private fun launchableApps(): MutableList<AppEntry> {
        val out = ArrayList<AppEntry>()
        val c = context ?: return out
        val intent = Intent(Intent.ACTION_MAIN)
        intent.addCategory(Intent.CATEGORY_LAUNCHER)
        val results: MutableList<ResolveInfo> = try {
            c.packageManager.queryIntentActivities(intent, 0)
        } catch (e: Exception) {
            ArrayList()
        }
        for (info in results) {
            val activity = info.activityInfo ?: continue
            val label = info.loadLabel(c.packageManager)?.toString() ?: activity.name
            out.add(AppEntry(label, activity.packageName, ComponentName(activity.packageName, activity.name)))
        }
        out.sortWith(Comparator { a, b ->
            a.label.compareTo(b.label, ignoreCase = true)
        })
        return out
    }

    private class AppEntry(
        val label: String,
        val packageName: String,
        val component: ComponentName
    ) {
        fun command(): String {
            return "intent -activity -n \"" + component.flattenToString().replace("\"", "") + "\""
        }
    }

    private fun showChoiceDialog(args: Varargs) {
        var title: String? = stringAt(args, 1, context.getString(R.string.lua_runtime_luawidgetengine_choose_78b7c))
        var items: LuaValue = args.arg(rawIndex(args, 2))
        var selected = numberAt(args, 3, -1.0).toInt()
        if (items.isnil() && args.arg(rawIndex(args, 1)).istable()) {
            val table: LuaValue = args.arg(rawIndex(args, 1))
            title = if (table.get("title").isnil()) title else table.get("title").tojstring()
            items = table.get("items")
            if (items.isnil()) {
                items = table
            }
            if (table.get("selected").isnumber()) {
                selected = table.get("selected").toint()
            }
        }
        val values: MutableList<String?> = tableStrings(items)
        lastResult.dialogOpen = true
        lastResult.dialogTitle = title
        lastResult.dialogItems = values
        lastResult.dialogSelected = selected
        if (!TextUtils.isEmpty(title)) {
            lastResult.body = appendLine(lastResult.body, title)
        }
    }

    private fun errorResult(e: Throwable): RenderResult {
        val message: String? = errorMessage(e)
        val stage = if (LuaWidgetManager.compatibilityError(script) != null) "compatibility"
            else failedStage ?: executionStage?.takeIf { it.isNotEmpty() } ?: "script"
        failedStage = null
        val result = if (preview) lastResult.copy().apply { error = message; errorStage = stage }
            else RenderResult.error(message, stage)
        if (!preview) LuaWidgetManager.saveLastError(id, stage, message)
        return result
    }

    private fun loadPrefs(): LuaTable {
        if (preview && emptyPreviewData) return LuaTable()
        val file = prefsFile()
        if (!file.isFile()) {
            return LuaTable()
        }
        try {
            FileInputStream(file).use { `in` ->
                val text: String = Tuils.convertStreamToString(`in`) ?: "{}"
                return Companion.jsonToLua(JSONObject(text))
            }
        } catch (e: Exception) {
            return LuaTable()
        }
    }

    private fun persistPrefs() {
        if (preview) return
        if (prefsTable == null) {
            return
        }
        try {
            val table = prefsTable ?: return
            val `object`: JSONObject = luaTableToJsonObject(table)
            val file = prefsFile()
            val parent = file.getParentFile()
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            FileOutputStream(file, false).use { out ->
                out.write(`object`.toString(2).toByteArray(StandardCharsets.UTF_8))
                out.write('\n'.code)
            }
        } catch (ignored: Exception) {
        }
    }

    private fun prefsFile(): File {
        return File(LuaWidgetManager.widgetDir(id), "prefs.json")
    }

    private var isExpandableState: Boolean
        get() {
            val table = prefsTable ?: return false
            return table.get(PREF_EXPANDABLE).toboolean()
        }
        private set(expandable) {
            val table = prefsTable ?: return
            table.set(
                PREF_EXPANDABLE,
                if (expandable) LuaValue.TRUE else LuaValue.FALSE
            )
            if (!expandable) {
                table.set(PREF_EXPANDED, LuaValue.TRUE)
            } else if (table.get(PREF_EXPANDED).isnil()) {
                table.set(PREF_EXPANDED, LuaValue.TRUE)
            }
            lastResult.expandable = expandable
            lastResult.expanded = this.isExpandedState
        }

    private var isExpandedState: Boolean
        get() {
            if (!this.isExpandableState) {
                return true
            }
            val value: LuaValue =
                prefsTable?.get(PREF_EXPANDED) ?: LuaValue.NIL
            return value.isnil() || value.toboolean()
        }
        private set(expanded) {
            val table = prefsTable ?: return
            table.set(
                PREF_EXPANDED,
                if (expanded) LuaValue.TRUE else LuaValue.FALSE
            )
            lastResult.expanded = expanded
        }

    private val isFoldedState: Boolean
        get() = this.isExpandableState && !this.isExpandedState

    private fun setTickInterval(seconds: Double) {
        if (seconds <= 0.0) {
            tickIntervalMs = -1L
        } else {
            requirePermission("active-tick")
            tickIntervalMs = max(1000L, min(60000L, Math.round(seconds * 1000.0)))
        }
        lastResult.tickIntervalMs = tickIntervalMs
    }

    private fun prefsSummary(): String? {
        val table = prefsTable ?: return context.getString(R.string.lua_runtime_luawidgetengine_no_editable_prefs_yet_45ad6)
        val lines = ArrayList<String?>()
        var key: LuaValue = LuaValue.NIL
        while (true) {
            val next: Varargs = table.next(key)
            key = next.arg1()
            if (key.isnil()) {
                break
            }
            if (!key.isstring()) {
                continue
            }
            val name: String = key.tojstring()
            if (name.startsWith("_") || "show_dialog" == name) {
                continue
            }
            val value: LuaValue = next.arg(2)
            if (value.isstring() || value.isnumber() || value.isboolean()) {
                lines.add(name + " = " + value.tojstring())
            }
        }
        return if (lines.isEmpty()) context.getString(R.string.lua_runtime_luawidgetengine_no_editable_prefs_yet_45ad6) else TextUtils.join("\n", lines)
    }

    private fun dataFile(name: String?): File? {
        val safe: String = safeFileName(name)
        if (TextUtils.isEmpty(safe)) {
            return null
        }
        return File(File(LuaWidgetManager.widgetDir(id), "files"), safe)
    }

    private fun ensureReadableFile(file: File) {
        if (file.length() > MAX_WIDGET_FILE_BYTES) {
            throw LuaError(context.getString(R.string.lua_runtime_luawidgetengine_widget_local_file_is_too_large_b3776, file.getName()))
        }
    }

    private fun ensureFileWriteAllowed(file: File, incomingBytes: Long, append: Boolean) {
        val existing = if (file.isFile()) file.length() else 0L
        val nextSize = if (append) existing + incomingBytes else incomingBytes
        if (nextSize > MAX_WIDGET_FILE_BYTES) {
            throw LuaError(context.getString(R.string.lua_runtime_luawidgetengine_widget_local_file_limit_exceeded_5830f, file.getName()))
        }
        val total = widgetFilesSize() - existing + nextSize
        if (total > MAX_WIDGET_FILES_TOTAL_BYTES) {
            throw LuaError(context.getString(R.string.lua_runtime_luawidgetengine_widget_local_storage_limit_exceeded_523f9))
        }
    }

    private fun widgetFilesSize(): Long {
        val dir = File(LuaWidgetManager.widgetDir(id), "files")
        val files = dir.listFiles()
        if (files == null) {
            return 0L
        }
        var total = 0L
        for (file in files) {
            if (file.isFile()) {
                total += file.length()
            }
        }
        return total
    }

    private fun headersToLua(headers: Headers?): LuaTable {
        val table: LuaTable = LuaTable()
        if (headers == null) {
            return table
        }
        for (name in headers.names()) {
            table.set(
                name.lowercase(), if (headers.values(name).isEmpty())
                    ""
                else
                    TextUtils.join(", ", headers.values(name))
            )
        }
        return table
    }

    private fun showToast(text: String?) {
        if (preview) { debugLines.add("Preview toast: " + text); return }
        if (context == null || TextUtils.isEmpty(text)) {
            return
        }
        // Scripts may run off the main thread; a toast belongs on it.
        mainHandler.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }

    private fun openUrl(url: String?) {
        requirePermission("intents")
        if (context == null || TextUtils.isEmpty(url)) {
            return
        }
        try {
            val intent: Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            showToast(context.getString(R.string.lua_runtime_luawidgetengine_cannot_open_url_fce7a))
        }
    }

    private fun copyToClipboard(text: String?) {
        if (context == null) {
            return
        }
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager?
        if (manager != null) {
            manager.setPrimaryClip(
                ClipData.newPlainText(
                    context.getString(R.string.lua_runtime_luawidgetengine_re_tui_widget_29fbe),
                    if (text == null) "" else text
                )
            )
        }
    }

    private fun readClipboard(): String {
        if (context == null) {
            return ""
        }
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager?
        if (manager == null || !manager.hasPrimaryClip() || manager.getPrimaryClip() == null || manager.getPrimaryClip()!!
                .getItemCount() == 0
        ) {
            return ""
        }
        val text = manager.getPrimaryClip()!!.getItemAt(0).coerceToText(context)
        return if (text == null) "" else text.toString()
    }

    private fun vibrate(millis: Long) {
        if (context == null || millis <= 0) {
            return
        }
        val vibrator: Vibrator? = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?
        if (vibrator == null) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(
                    millis,
                    VibrationEffect.DEFAULT_AMPLITUDE
                )
            )
        } else {
            vibrator.vibrate(millis)
        }
    }

    private fun batteryInfo(): LuaTable {
        val table: LuaTable = LuaTable()
        if (context == null) {
            return table
        }
        val battery: Intent? =
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (battery == null) {
            return table
        }
        val level: Int = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale: Int = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status: Int = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged: Int = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        table.set("level", LuaValue.valueOf(level))
        table.set("scale", LuaValue.valueOf(scale))
        table.set(
            "percent",
            LuaValue.valueOf(if (scale <= 0) level else Math.round((level * 100f) / scale))
        )
        table.set(
            "charging", if (status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL
            ) LuaValue.TRUE else LuaValue.FALSE
        )
        table.set("plugged", LuaValue.valueOf(plugged))
        table.set("temp", LuaValue.valueOf(battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0))
        table.set("volt", LuaValue.valueOf(battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0))
        return table
    }

    /** RAM in bytes (total, available, used) and the used share as a whole percent. */
    private fun memoryInfo(): LuaTable {
        val table = LuaTable()
        val manager = context?.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return table
        val info = android.app.ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        return usage(table, info.totalMem, info.availMem).also { it.set("low", LuaValue.valueOf(info.lowMemory)) }
    }

    /** The phone's own storage (the data partition) in bytes, as [memoryInfo] does RAM. */
    /** The wall clock in timezone [id] ("Europe/Paris"); valid is false (and the time is the phone's) for an unknown id. */
    private fun zoneTime(id: String): LuaTable {
        val valid = id.isNotBlank() && java.util.TimeZone.getAvailableIDs().contains(id)
        val zone = if (valid) java.util.TimeZone.getTimeZone(id) else java.util.TimeZone.getDefault()
        val now = java.util.Calendar.getInstance(zone)
        return LuaTable().also {
            it.set("valid", LuaValue.valueOf(valid))
            it.set("hour", LuaValue.valueOf(now.get(java.util.Calendar.HOUR_OF_DAY)))
            it.set("min", LuaValue.valueOf(now.get(java.util.Calendar.MINUTE)))
            it.set("sec", LuaValue.valueOf(now.get(java.util.Calendar.SECOND)))
            it.set("day", LuaValue.valueOf(now.get(java.util.Calendar.DAY_OF_MONTH)))
            it.set("month", LuaValue.valueOf(now.get(java.util.Calendar.MONTH) + 1))
            it.set("wday", LuaValue.valueOf(now.get(java.util.Calendar.DAY_OF_WEEK)))
            it.set("offset", LuaValue.valueOf(zone.getOffset(now.timeInMillis) / 60000))
        }
    }

    private fun storageInfo(): LuaTable {
        val table = LuaTable()
        val stat = runCatching { android.os.StatFs(android.os.Environment.getDataDirectory().path) }.getOrNull() ?: return table
        return usage(table, stat.totalBytes, stat.availableBytes)
    }

    private fun usage(table: LuaTable, total: Long, free: Long): LuaTable {
        table.set("total", LuaValue.valueOf(total.toDouble()))
        table.set("free", LuaValue.valueOf(free.toDouble()))
        table.set("used", LuaValue.valueOf((total - free).toDouble()))
        table.set("percent", LuaValue.valueOf(if (total <= 0L) 0 else Math.round((total - free) * 100.0 / total).toInt()))
        return table
    }

    private fun networkState(): LuaTable {
        val table: LuaTable = LuaTable()
        table.set("connected", LuaValue.FALSE)
        table.set("type", LuaValue.valueOf("none"))
        table.set("class", LuaValue.valueOf(""))
        table.set("ssid", LuaValue.valueOf(""))
        table.set("operator", LuaValue.valueOf(""))
        table.set("metered", LuaValue.FALSE)
        table.set("roaming", LuaValue.FALSE)
        if (context == null) {
            return table
        }
        val manager: ConnectivityManager? =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager?
        if (manager == null) {
            return table
        }
        try {
            val network: Network? = manager.getActiveNetwork()
            val capabilities: NetworkCapabilities? =
                if (network == null) null else manager.getNetworkCapabilities(network)
            if (capabilities == null) {
                return table
            }
            table.set("connected", LuaValue.TRUE)
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                table.set("type", LuaValue.valueOf("wifi"))
                table.set("class", LuaValue.valueOf("WiFi"))
            } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                table.set("type", LuaValue.valueOf("mobile"))
                table.set("class", LuaValue.valueOf(""))
            }
            table.set(
                "metered",
                if (manager.isActiveNetworkMetered()) LuaValue.TRUE else LuaValue.FALSE
            )
        } catch (ignored: Exception) {
        }
        return table
    }

    class RenderResult {
        var title: String? = ""
        var body: String? = ""
        var layoutJson: String? = ""
        var error: String? = ""
        var errorStage: String? = ""
        var progress: Double = -1.0
        var expandable: Boolean = false
        var expanded: Boolean = true
        var tickIntervalMs: Long = -1L
        var configJson: String? = ""
        var buttons: MutableList<String?> = ArrayList<String?>()
        var commands: MutableList<RenderAction?> = ArrayList<RenderAction?>()
        var valueActions: MutableList<RenderValueAction?> = ArrayList<RenderValueAction?>()
        var suggestions: MutableList<RenderAction?> = ArrayList<RenderAction?>()
        var dialogOpen: Boolean = false
        var dialogTitle: String? = ""
        var dialogItems: MutableList<String?> = ArrayList<String?>()
        var dialogSelected: Int = -1
        var debug: MutableList<String?> = ArrayList<String?>()

        fun copy(): RenderResult {
            val copy = RenderResult()
            copy.title = title
            copy.body = body
            copy.layoutJson = layoutJson
            copy.error = error
            copy.errorStage = errorStage
            copy.progress = progress
            copy.expandable = expandable
            copy.expanded = expanded
            copy.tickIntervalMs = tickIntervalMs
            copy.configJson = configJson
            copy.buttons = ArrayList<String?>(buttons)
            copy.commands = ArrayList<RenderAction?>(commands)
            copy.valueActions = ArrayList<RenderValueAction?>(valueActions)
            copy.suggestions = ArrayList<RenderAction?>(suggestions)
            copy.dialogOpen = dialogOpen
            copy.dialogTitle = dialogTitle
            copy.dialogItems = ArrayList<String?>(dialogItems)
            copy.dialogSelected = dialogSelected
            copy.debug = ArrayList<String?>(debug)
            return copy
        }

        companion object {
            @JvmOverloads
            fun error(message: String?, stage: String? = ""): RenderResult {
                val result = RenderResult()
                result.error = if (message == null) "unknown error" else message
                result.errorStage = if (stage == null) "" else stage
                return result
            }
        }
    }

    class RenderAction internal constructor(val label: String?, val command: String?, val type: String? = "command")

    class RenderValueAction internal constructor(val label: String?, val value: String?)

    private fun interface UiAction {
        fun run(args: Varargs)
    }

    private fun interface ValueAction {
        fun run(args: Varargs): LuaValue?
    }

    private class UiFunction(private val action: UiAction) : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs? {
            action.run(args)
            return LuaValue.NONE
        }
    }

    private class ValueFunction(private val action: ValueAction) : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs? {
            val result: LuaValue? = action.run(args)
            return if (result == null) LuaValue.NIL else result
        }
    }

    @Suppress("unused")
    protected fun finalize() {
        vm?.close()
    }

    fun interface UpdateListener {
        fun onUpdate(widgetId: String?, result: RenderResult)
    }

    companion object {
        /** Result path of a Lua widget's termux.run; the launcher leaves these to the engine that asked. */
        const val TERMUX_RESULT_PREFIX = "lua-run:"

        /** "pkg install <name>" for the command a shell said it could not find, or "" when it named none. */
        fun missingPackageHint(stderr: String): String {
            val name = Regex("""([A-Za-z0-9._+-]+): (?:command )?not found""").findAll(stderr).lastOrNull()?.groupValues?.get(1)
                ?: return ""
            return "pkg install $name"
        }

        private val ALARM_INTERVAL_MS = 30L * 60L * 1000L
        private const val EXECUTION_TIMEOUT_MS = 1500L
        private val MAX_HTTP_RESPONSE_BYTES = 256 * 1024
        private val MAX_WIDGET_FILE_BYTES = 256L * 1024L
        private val MAX_WIDGET_FILES_TOTAL_BYTES = 1024L * 1024L
        private const val DEFAULT_PROGRESS_BAR_WIDTH = 12
        private const val MAX_PROGRESS_BAR_WIDTH = 32
        private const val PROGRESS_EMPTY = "\u2591"
        private const val PROGRESS_LOW = "\u2592"
        private const val PROGRESS_HIGH = "\u2593"
        private const val PROGRESS_FULL = "\u2588"
        private val TEXT_MEDIA_TYPE: MediaType? = "text/plain; charset=utf-8".toMediaTypeOrNull()
        private val HTTP_CLIENT: OkHttpClient = OkHttpClient()
        internal const val WIDGET_USER_AGENT = "ReTUI-Launcher (Lua widget)"
        private const val PREF_EXPANDABLE = "_retui_expandable"
        private const val PREF_EXPANDED = "_retui_expanded"

        /** Runs after the API tables are installed: prefs helpers, require, and aliases. */
        private val API_PRELUDE = """
            local G, P = _G, prefs
            local type, tostring, tonumber, select, rawequal, error = type, tostring, tonumber, select, rawequal, error
            local function args(...)
              if rawequal((...), P) then return select(2, ...) end
              return ...
            end
            local function key(k) if k == nil then return "" end return tostring(k) end
            local function writable(k) return k ~= "" and k:sub(1, 1) ~= "_" end
            local function truthy(v)
              if type(v) == "boolean" then return v end
              local n = tonumber(v)
              if n ~= nil then return n ~= 0 end
              if type(v) == "string" then
                local t = v:match("^%s*(.-)%s*$"):lower()
                return t == "true" or t == "yes" or t == "1" or t == "on"
              end
              return nil
            end
            P.get = function(...)
              local k, fallback = args(...)
              local v = P[key(k)]
              if v == nil then return fallback end
              return v
            end
            P.set = function(...)
              local k, v = args(...)
              k = key(k)
              if not writable(k) then return false end
              P[k] = v
              return true
            end
            P.has = function(...) local k = args(...) return P[key(k)] ~= nil end
            P.unset = function(...)
              local k = args(...)
              k = key(k)
              if not writable(k) then return false end
              P[k] = nil
              return true
            end
            P.number = function(...)
              local k, fallback = args(...)
              local v = tonumber(P[key(k)])
              if v ~= nil then return v end
              return tonumber(fallback) or 0
            end
            P.bool = function(...)
              local k, fallback = args(...)
              local v = truthy(P[key(k)])
              if v ~= nil then return v end
              if fallback == nil then return false end
              local f = truthy(fallback)
              if f == nil then return false end
              return f
            end
            P.inc = function(...)
              local k, step = args(...)
              k = key(k)
              if not writable(k) then return nil end
              local value = (tonumber(P[k]) or 0) + (tonumber(step) or 1)
              P[k] = value
              return value
            end
            notify = reminders
            local modules = {}
            for _, name in ipairs({ "prefs", "json", "date", "fmt", "strings", "colors", "debug", "files", "http",
                "system", "ui", "suggest", "aio", "clock", "reminders", "notify", "launcher", "apps", "intents",
                "shortcuts" }) do
              modules[name] = true
            end
            require = function(name)
              if modules[name] then return G[name] end
              error("module not found: " .. tostring(name), 2)
            end
        """.trimIndent()

        @Throws(IOException::class)
        private fun readLimitedResponse(responseBody: ResponseBody): String {
            val declaredLength: Long = responseBody.contentLength()
            if (declaredLength > MAX_HTTP_RESPONSE_BYTES) {
                throw IOException("response too large: " + declaredLength + " bytes")
            }
            val out = ByteArrayOutputStream(
                max(
                    0,
                    min(declaredLength, MAX_HTTP_RESPONSE_BYTES.toLong())
                ).toInt()
            )
            val buffer = ByteArray(8192)
            var total = 0
            responseBody.byteStream().use { `in` ->
                var read: Int
                while ((`in`.read(buffer).also { read = it }) != -1) {
                    total += read
                    if (total > MAX_HTTP_RESPONSE_BYTES) {
                        throw IOException("response too large: " + total + " bytes")
                    }
                    out.write(buffer, 0, read)
                }
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }

        private fun stringArg(args: Varargs): String {
            return stringAt(args, 1, "")
        }

        private fun stringAt(args: Varargs, logicalIndex: Int, fallback: String): String {
            val rawIndex: Int = rawIndex(args, logicalIndex)
            val value: LuaValue = args.arg(rawIndex)
            return if (value.isnil()) fallback else value.tojstring()
        }

        private fun numberAt(args: Varargs, logicalIndex: Int, fallback: Double): Double {
            val rawIndex: Int = rawIndex(args, logicalIndex)
            val value: LuaValue = args.arg(rawIndex)
            return if (value.isnumber()) value.todouble() else fallback
        }

        private fun booleanAt(args: Varargs, logicalIndex: Int, fallback: Boolean): Boolean {
            val rawIndex: Int = rawIndex(args, logicalIndex)
            val value: LuaValue = args.arg(rawIndex)
            if (value.isnil()) {
                return fallback
            }
            if (value.isboolean()) {
                return value.toboolean()
            }
            if (value.isnumber()) {
                return value.todouble() != 0.0
            }
            if (value.isstring()) {
                val text = value.tojstring().trim { it <= ' ' }.lowercase()
                return "true" == text || "yes" == text || "1" == text || "on" == text
            }
            return fallback
        }

        private fun tableArg(args: Varargs): LuaValue {
            return args.arg(rawIndex(args, 1))
        }

        private fun rawIndex(args: Varargs, logicalIndex: Int): Int {
            if (args.narg() > logicalIndex && args.arg1().istable()) {
                return logicalIndex + 1
            }
            return logicalIndex
        }

        private fun tableLines(table: LuaValue): String? {
            val out = StringBuilder()
            if (!table.istable()) {
                return if (table.isnil()) "" else table.tojstring()
            }
            val length: Int = table.length()
            for (i in 1..length) {
                val value: String = table.get(i).tojstring()
                if (out.length > 0) out.append('\n')
                out.append(value)
            }
            return out.toString()
        }

        private fun tableStrings(table: LuaValue): MutableList<String?> {
            val values = ArrayList<String?>()
            if (!table.istable()) {
                if (!table.isnil()) values.add(table.tojstring())
                return values
            }
            val length: Int = table.length()
            for (i in 1..length) {
                val value: LuaValue = table.get(i)
                if (!value.isnil()) {
                    values.add(value.tojstring())
                }
            }
            return values
        }

        private fun tableRows(table: LuaValue): String? {
            if (!table.istable()) {
                return if (table.isnil()) "" else table.tojstring()
            }
            val out = StringBuilder()
            val length: Int = table.length()
            for (i in 1..length) {
                val row: LuaValue = table.get(i)
                if (out.length > 0) out.append('\n')
                if (row.istable()) {
                    val cells = ArrayList<String?>()
                    for (j in 1..row.length()) {
                        cells.add(row.get(j).tojstring())
                    }
                    out.append(TextUtils.join(" | ", cells))
                } else {
                    out.append(row.tojstring())
                }
            }
            return out.toString()
        }

        private fun tableKeyValues(table: LuaValue): String? {
            if (!table.istable()) {
                return if (table.isnil()) "" else table.tojstring()
            }
            val out = StringBuilder()
            var key: LuaValue = LuaValue.NIL
            while (true) {
                val next: Varargs = table.next(key)
                key = next.arg1()
                if (key.isnil()) {
                    break
                }
                if (!key.isstring()) {
                    continue
                }
                if (out.length > 0) out.append('\n')
                out.append(key.tojstring()).append(": ").append(next.arg(2).tojstring())
            }
            return out.toString()
        }

        /** os.date as Lua 5.2 has it: strftime conversions, "*t" for a table, a leading "!" for UTC. */
        /**
         * os.time{year, month, day, hour = 12, min = 0, sec = 0} in local time, as standard Lua: fields out of range roll
         * over (day 0 is the last day of the month before), like C's mktime.
         */
        internal fun osTimeOf(table: LuaValue): Double {
            fun field(name: String, fallback: Int): Int { val v = table.get(name); return if (v.isnil()) fallback else v.toint() }
            val cal = java.util.Calendar.getInstance()
            cal.isLenient = true
            cal.clear()
            cal.set(field("year", 1970), field("month", 1) - 1, field("day", 1), field("hour", 12), field("min", 0), field("sec", 0))
            return (cal.timeInMillis / 1000L).toDouble()
        }

        internal fun osDateValue(format: String, seconds: Double): LuaValue {
            var pattern = format
            val utc = pattern.startsWith("!")
            if (utc) pattern = pattern.substring(1)
            val cal = java.util.Calendar.getInstance(if (utc) java.util.TimeZone.getTimeZone("UTC") else java.util.TimeZone.getDefault())
            cal.timeInMillis = (seconds * 1000.0).toLong()
            if (pattern.startsWith("*t")) {
                val t = LuaTable()
                t.set("year", cal.get(java.util.Calendar.YEAR))
                t.set("month", cal.get(java.util.Calendar.MONTH) + 1)
                t.set("day", cal.get(java.util.Calendar.DAY_OF_MONTH))
                t.set("hour", cal.get(java.util.Calendar.HOUR_OF_DAY))
                t.set("min", cal.get(java.util.Calendar.MINUTE))
                t.set("sec", cal.get(java.util.Calendar.SECOND))
                t.set("wday", cal.get(java.util.Calendar.DAY_OF_WEEK))
                t.set("yday", cal.get(java.util.Calendar.DAY_OF_YEAR))
                t.set("isdst", LuaValue.valueOf(cal.timeZone.inDaylightTime(cal.time)))
                return t
            }
            return LuaValue.valueOf(strftime(pattern, cal))
        }

        internal fun strftime(pattern: String, cal: java.util.Calendar): String {
            val symbols = java.text.DateFormatSymbols.getInstance(Locale.getDefault())
            val out = StringBuilder()
            fun two(n: Int) = (if (n < 10) "0" else "") + n
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                if (c != '%' || i + 1 >= pattern.length) { out.append(c); i++; continue }
                val k = pattern[i + 1]
                i += 2
                val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
                when (k) {
                    'Y' -> out.append(cal.get(java.util.Calendar.YEAR))
                    'y' -> out.append(two(cal.get(java.util.Calendar.YEAR) % 100))
                    'm' -> out.append(two(cal.get(java.util.Calendar.MONTH) + 1))
                    'd' -> out.append(two(cal.get(java.util.Calendar.DAY_OF_MONTH)))
                    'e' -> out.append(cal.get(java.util.Calendar.DAY_OF_MONTH).toString().padStart(2, ' '))
                    'H' -> out.append(two(hour))
                    'I' -> out.append(two(if (hour % 12 == 0) 12 else hour % 12))
                    'M' -> out.append(two(cal.get(java.util.Calendar.MINUTE)))
                    'S' -> out.append(two(cal.get(java.util.Calendar.SECOND)))
                    'p' -> out.append(symbols.amPmStrings[if (hour < 12) 0 else 1])
                    'A' -> out.append(symbols.weekdays[cal.get(java.util.Calendar.DAY_OF_WEEK)])
                    'a' -> out.append(symbols.shortWeekdays[cal.get(java.util.Calendar.DAY_OF_WEEK)])
                    'B' -> out.append(symbols.months[cal.get(java.util.Calendar.MONTH)])
                    'b', 'h' -> out.append(symbols.shortMonths[cal.get(java.util.Calendar.MONTH)])
                    'j' -> out.append(cal.get(java.util.Calendar.DAY_OF_YEAR).toString().padStart(3, '0'))
                    'w' -> out.append(cal.get(java.util.Calendar.DAY_OF_WEEK) - 1)
                    'u' -> out.append((cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1)
                    'c' -> out.append(strftime("%a %b %e %H:%M:%S %Y", cal))
                    'x', 'D' -> out.append(strftime("%m/%d/%y", cal))
                    'X', 'T' -> out.append(strftime("%H:%M:%S", cal))
                    'F' -> out.append(strftime("%Y-%m-%d", cal))
                    'R' -> out.append(strftime("%H:%M", cal))
                    'Z' -> out.append(cal.timeZone.getDisplayName(cal.timeZone.inDaylightTime(cal.time), java.util.TimeZone.SHORT))
                    'z' -> {
                        val minutes = (cal.get(java.util.Calendar.ZONE_OFFSET) + cal.get(java.util.Calendar.DST_OFFSET)) / 60000
                        val abs = kotlin.math.abs(minutes)
                        out.append(if (minutes < 0) '-' else '+').append(two(abs / 60)).append(two(abs % 60))
                    }
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    '%' -> out.append('%')
                    // Lua 5.2 refuses unknown conversions rather than guessing.
                    else -> throw LuaError("bad argument #1 to 'date' (invalid conversion specifier '%$k')")
                }
            }
            return out.toString()
        }

        private fun titleCase(text: String): String {
            val out = StringBuilder()
            var nextUpper = true
            for (i in 0..<text.length) {
                val c = text.get(i)
                if (Character.isWhitespace(c) || c == '_' || c == '-') {
                    out.append(' ')
                    nextUpper = true
                } else if (nextUpper) {
                    out.append(c.uppercaseChar())
                    nextUpper = false
                } else {
                    out.append(c.lowercaseChar())
                }
            }
            return out.toString().trim { it <= ' ' }
        }

        private fun pad(text: String?, width: Int, left: Boolean): String {
            var text = text
            if (text == null) text = ""
            if (text.length >= width) return text
            val spaces = StringBuilder()
            for (i in text.length..<width) spaces.append(' ')
            return if (left) spaces.toString() + text else text + spaces
        }

        private fun formatProgressLine(
            label: String?,
            current: Double,
            max: Double,
            width: Int
        ): String {
            val prefix = if (TextUtils.isEmpty(label)) "" else label + ": "
            return prefix + formatProgressBar(current, max, width) + " " + progressPercent(
                current,
                max
            ) + "%"
        }

        private fun formatProgressBar(current: Double, max: Double, width: Int): String {
            val cells = max(1, min(MAX_PROGRESS_BAR_WIDTH, width))
            val fill: Double = progressRatio(current, max) * cells
            val out = StringBuilder(cells)
            for (i in 0..<cells) {
                val cellFill = fill - i
                if (cellFill >= 1.0) {
                    out.append(PROGRESS_FULL)
                } else if (cellFill >= 0.67) {
                    out.append(PROGRESS_HIGH)
                } else if (cellFill > 0.0) {
                    out.append(PROGRESS_LOW)
                } else {
                    out.append(PROGRESS_EMPTY)
                }
            }
            return out.toString()
        }

        private fun progressPercent(current: Double, max: Double): Int {
            return Math.round(progressRatio(current, max) * 100.0).toInt()
        }

        private fun progressRatio(current: Double, max: Double): Double {
            var current = current
            var max = max
            if (current.isNaN() || current.isInfinite()) {
                current = 0.0
            }
            if (max.isNaN() || max.isInfinite() || max <= 0.0) {
                max = 100.0
            }
            return max(0.0, min(1.0, current / max))
        }

        private fun formatBytes(value: kotlin.Double): String {
            var value = value
            val units = arrayOf<String?>("B", "KB", "MB", "GB", "TB")
            var unit = 0
            while (value >= 1024.0 && unit < units.size - 1) {
                value /= 1024.0
                unit++
            }
            return String.format(
                Locale.US,
                if (unit == 0) "%.0f %s" else "%.1f %s",
                value,
                units[unit]
            )
        }

        private fun appendLine(body: String?, line: String?): String {
            if (TextUtils.isEmpty(body)) {
                return if (line == null) "" else line
            }
            return body + "\n" + (if (line == null) "" else line)
        }

        private fun errorMessage(e: Throwable): String? {
            if (e is LuaError && e.message != null) {
                return e.message
            }
            return e.javaClass.getSimpleName() + (if (e.message == null) "" else ": " + e.message)
        }

        private fun safeFileName(value: String?): String {
            if (value == null) return ""
            val trimmed = value.trim { it <= ' ' }
            if (trimmed.length == 0 || trimmed.contains("/") || trimmed.contains("\\") || trimmed == "." || trimmed == "..") {
                return ""
            }
            return trimmed.replace("[^a-zA-Z0-9._ -]".toRegex(), "_")
        }

        private fun jsonToLua(`object`: JSONObject): LuaTable {
            val table: LuaTable = LuaTable()
            val names: JSONArray? = `object`.names()
            if (names == null) {
                return table
            }
            for (i in 0..<names.length()) {
                val key: String = names.optString(i, "")
                if (key.length > 0) {
                    table.set(key, jsonToLuaValue(`object`.opt(key)))
                }
            }
            return table
        }

        private fun jsonToLua(array: JSONArray): LuaTable {
            val table: LuaTable = LuaTable()
            for (i in 0..<array.length()) {
                table.set(i + 1, jsonToLuaValue(array.opt(i)))
            }
            return table
        }

        private fun jsonToLuaValue(value: Any?): LuaValue? {
            if (value == null || value === JSONObject.NULL) return LuaValue.NIL
            if (value is JSONObject) return Companion.jsonToLua(value as JSONObject)
            if (value is JSONArray) return Companion.jsonToLua(value as JSONArray)
            if (value is Boolean) return if (value) LuaValue.TRUE else LuaValue.FALSE
            if (value is Number) return LuaValue.valueOf(value.toDouble())
            return LuaValue.valueOf(value.toString())
        }

        @Throws(Exception::class)
        private fun luaToJson(value: LuaValue?): Any? {
            if (value == null || value.isnil()) return JSONObject.NULL
            if (value.isboolean()) return value.toboolean()
            if (value.isnumber()) return value.todouble()
            if (value.isstring()) return value.tojstring()
            if (value.istable()) {
                val table: LuaTable = value as LuaTable
                if (isArrayTable(table)) {
                    val array: JSONArray = JSONArray()
                    val length: Int = table.length()
                    for (i in 1..length) {
                        array.put(luaToJson(table.get(i)))
                    }
                    return array
                }
                return luaTableToJsonObject(table)
            }
            return value.tojstring()
        }

        @Throws(Exception::class)
        private fun luaTableToJsonObject(table: LuaTable): JSONObject {
            val `object`: JSONObject = JSONObject()
            var key: LuaValue = LuaValue.NIL
            while (true) {
                val next: Varargs = table.next(key)
                key = next.arg1()
                if (key.isnil()) {
                    break
                }
                val value: LuaValue = next.arg(2)
                if (key.isstring() && !value.isfunction() && !value.isuserdata() && !value.isthread()) {
                    `object`.put(key.tojstring(), luaToJson(value))
                }
            }
            return `object`
        }

        private fun isArrayTable(table: LuaTable): Boolean {
            val length: Int = table.length()
            if (length <= 0) {
                return false
            }
            var key: LuaValue = LuaValue.NIL
            while (true) {
                val next: Varargs = table.next(key)
                key = next.arg1()
                if (key.isnil()) {
                    return true
                }
                if (!key.isnumber() || key.toint() < 1 || key.toint() > length || key.todouble() != key.toint()
                        .toDouble()
                ) {
                    return false
                }
            }
        }

        private fun callbackName(base: String?, callbackId: String?): String? {
            if (TextUtils.isEmpty(callbackId)) {
                return base
            }
            return base + "_" + callbackId!!.trim { it <= ' ' }
                .replace("[^A-Za-z0-9_]".toRegex(), "_")
        }

        private fun hex(color: Int): String {
            return String.format(Locale.US, "#%06X", 0xFFFFFF and color)
        }

        private fun colorsTable(): LuaTable {
            val colors: LuaTable = LuaTable()
            colors.set("primary_text", hex(AppearanceSettings.moduleNameTextColor()))
            colors.set(
                "secondary_text", hex(
                    Color.argb(
                        190,
                        Color.red(AppearanceSettings.moduleNameTextColor()),
                        Color.green(AppearanceSettings.moduleNameTextColor()),
                        Color.blue(AppearanceSettings.moduleNameTextColor())
                    )
                )
            )
            colors.set("button", hex(AppearanceSettings.moduleButtonBackgroundColor()))
            colors.set("button_text", hex(AppearanceSettings.moduleNameTextColor()))
            colors.set("progress", hex(AppearanceSettings.moduleNameTextColor()))
            colors.set("accent", hex(AppearanceSettings.moduleButtonBorderColor()))
            return colors
        }
    }
}
