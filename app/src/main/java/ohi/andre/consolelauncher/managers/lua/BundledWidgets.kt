package ohi.andre.consolelauncher.managers.lua

import android.content.Context
import ohi.andre.consolelauncher.managers.modules.ModuleLibrary
import org.json.JSONObject

/**
 * Lua widgets shipped in the APK (assets/widgets): installed when first added, never overwritten silently. The installed
 * checksum is kept with the online module library's baseline, so "edited" and "update available" mean the same in both.
 */
object BundledWidgets {
    private const val DIR = "widgets"
    private const val INSTALLS = "retui_module_library_installs"

    /** [previous]: checksums of scripts earlier versions shipped for this widget, so an untouched copy is known as one. */
    data class Entry(val id: String, val name: String, val description: String, val script: String, val previous: Set<String> = emptySet()) {
        val sha256: String get() = ModuleLibrary.hash(script)
    }

    enum class State { NOT_INSTALLED, INSTALLED, EDITED, UPDATE, EDITED_UPDATE }

    fun entries(context: Context): List<Entry> = runCatching {
        val list = JSONObject(context.assets.open("$DIR/index.json").bufferedReader().use { it.readText() }).getJSONArray("widgets")
        (0 until list.length()).map { i ->
            val item = list.getJSONObject(i)
            val id = item.getString("id")
            val previous = item.optJSONArray("previous")
            Entry(id, item.getString("name"), item.getString("description"),
                context.assets.open("$DIR/$id.lua").bufferedReader().use { it.readText() },
                (0 until (previous?.length() ?: 0)).map { previous!!.getString(it) }.toSet())
        }
    }.getOrDefault(emptyList())

    fun state(context: Context, entry: Entry): State {
        if (!LuaWidgetManager.exists(entry.id)) return State.NOT_INSTALLED
        val current = ModuleLibrary.hash(LuaWidgetManager.readScript(entry.id).orEmpty())
        val baseline = context.getSharedPreferences(INSTALLS, Context.MODE_PRIVATE).getString(entry.id + ".hash", null) ?: current
        val edited = current != baseline
        val update = baseline != entry.sha256
        return when {
            edited && update -> State.EDITED_UPDATE
            update -> State.UPDATE
            edited -> State.EDITED
            else -> State.INSTALLED
        }
    }

    /**
     * Writes the shipped script (replacing any copy) and approves the permissions it declares: the row listed them
     * before the tap, and approval is bound to this exact script, so a later edit asks again.
     */
    fun install(context: Context, entry: Entry) {
        LuaWidgetManager.save(entry.id, entry.name, entry.script)
        context.getSharedPreferences(INSTALLS, Context.MODE_PRIVATE).edit()
            .putString(entry.id + ".hash", entry.sha256).apply()
        LuaWidgetManager.approve(entry.id)
        LuaWidgetManager.setEnabled(entry.id, true)
    }

    /**
     * Once after each install or update of the app: a copy still exactly as an earlier version shipped it moves to the
     * script shipped now, the same as tapping update. Edited copies and copies from the online library are left alone.
     */
    fun refreshUnedited(context: Context) {
        val prefs = context.getSharedPreferences(INSTALLS, Context.MODE_PRIVATE)
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        if (prefs.getLong(REFRESHED, -1L) == installed) return
        entries(context).forEach { entry ->
            if (prefs.contains(entry.id + ".version") || !LuaWidgetManager.exists(entry.id)) return@forEach
            val current = ModuleLibrary.hash(LuaWidgetManager.readScript(entry.id).orEmpty())
            if (!shouldRefresh(current, installedAs(prefs.getString(entry.id + ".hash", null), current, entry.previous), entry.sha256)) return@forEach
            val enabled = LuaWidgetManager.isEnabled(entry.id)
            runCatching { install(context, entry) }
            LuaWidgetManager.setEnabled(entry.id, enabled)
        }
        prefs.edit().putLong(REFRESHED, installed).apply()
    }

    /** The script a copy was installed as: the one recorded at install, or else an earlier shipped script it still matches. */
    internal fun installedAs(recorded: String?, current: String, previous: Set<String>): String? =
        recorded ?: current.takeIf { it in previous }

    /** Unedited (still the script it was installed as) and something newer ships. */
    internal fun shouldRefresh(current: String, installed: String?, shipped: String): Boolean =
        installed != null && current == installed && installed != shipped

    private const val REFRESHED = "bundled.refreshed_at_install"
}
