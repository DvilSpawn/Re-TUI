package ohi.andre.consolelauncher.managers.lua

import android.content.Context
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.lua.vm.LuaTable
import ohi.andre.consolelauncher.managers.lua.vm.LuaValue

/**
 * Made-up data for a widget drawn as a preview: it has no access yet, and a preview must not show the phone's own events,
 * music or notifications anyway. Times are set around now so every face has something to show.
 */
internal object PreviewSamples {
    private fun table(vararg pairs: Pair<String, Any>) = LuaTable().also { t ->
        pairs.forEach { (k, v) ->
            t.set(k, when (v) {
                is String -> LuaValue.valueOf(v); is Boolean -> LuaValue.valueOf(v); is Int -> LuaValue.valueOf(v)
                is Long -> LuaValue.valueOf(v.toDouble()); is Double -> LuaValue.valueOf(v); else -> LuaValue.NIL
            })
        }
    }
    private fun list(items: List<LuaTable>) = LuaTable().also { t -> items.forEachIndexed { i, item -> t.set(i + 1, item) } }
    private fun now() = System.currentTimeMillis() / 1000L
    /** Local midnight [days] from today, in epoch seconds. */
    private fun midnight(days: Int) = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, days)
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000L

    fun events(context: Context): LuaTable {
        val now = now() / 300 * 300
        fun event(id: Int, title: Int, begin: Long, minutes: Int, place: String = "", allDay: Boolean = false) =
            table("id" to id, "title" to context.getString(title), "location" to place, "begin" to begin, "end" to begin + minutes * 60L, "all_day" to allDay)
        return list(listOf(
            event(1, R.string.lua_preview_event_dinner, now + 45 * 60, 90, context.getString(R.string.lua_preview_event_dinner_place)),
            event(2, R.string.lua_preview_event_call, now + 3 * 3600, 30),
            event(3, R.string.lua_preview_event_rent, midnight(1), 1440, allDay = true),
            event(4, R.string.lua_preview_event_dentist, midnight(1) + 9 * 3600 + 1800, 60),
            event(5, R.string.lua_preview_event_book_club, midnight(3) + 19 * 3600, 120)))
    }

    fun reminders(context: Context) = list(listOf(table("title" to context.getString(R.string.lua_preview_reminder), "at" to now() / 300 * 300 + 2 * 3600)))

    fun track(context: Context) = table(
        "title" to context.getString(R.string.lua_preview_track_title), "artist" to context.getString(R.string.lua_preview_track_artist),
        "app" to context.getString(R.string.lua_preview_track_app), "position" to 83, "duration" to 214, "playing" to true)

    fun notifications(context: Context): LuaTable {
        val now = now()
        return list(listOf(
            table("key" to "preview:1", "app" to context.getString(R.string.lua_preview_note_messages),
                "title" to context.getString(R.string.lua_preview_note_messages_title), "text" to context.getString(R.string.lua_preview_note_messages_text), "time" to now - 120),
            table("key" to "preview:2", "app" to context.getString(R.string.lua_preview_note_mail),
                "title" to context.getString(R.string.lua_preview_note_mail_title), "text" to "", "time" to now - 14 * 60),
            table("key" to "preview:3", "app" to context.getString(R.string.lua_preview_note_calendar),
                "title" to "", "text" to context.getString(R.string.lua_preview_note_calendar_text), "time" to now - 3600)))
    }
}
