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

    data class Entry(val id: String, val name: String, val description: String, val script: String) {
        val sha256: String get() = ModuleLibrary.hash(script)
    }

    enum class State { NOT_INSTALLED, INSTALLED, EDITED, UPDATE, EDITED_UPDATE }

    fun entries(context: Context): List<Entry> = runCatching {
        val list = JSONObject(context.assets.open("$DIR/index.json").bufferedReader().use { it.readText() }).getJSONArray("widgets")
        (0 until list.length()).map { i ->
            val item = list.getJSONObject(i)
            val id = item.getString("id")
            Entry(id, item.getString("name"), item.getString("description"),
                context.assets.open("$DIR/$id.lua").bufferedReader().use { it.readText() })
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
}
