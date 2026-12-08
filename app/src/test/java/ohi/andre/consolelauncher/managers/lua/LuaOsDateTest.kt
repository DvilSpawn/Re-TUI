package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ohi.andre.consolelauncher.managers.lua.vm.LuaError
import ohi.andre.consolelauncher.managers.lua.vm.LuaTable
import java.util.Locale

class LuaOsDateTest {
    // 2026-12-01 19:05:09 UTC, a Tuesday.
    private val t = 1796151909.0

    private fun date(f: String): String {
        val saved = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try { return LuaWidgetEngine.osDateValue(f, t).tojstring() } finally { Locale.setDefault(saved) }
    }

    @Test fun numericConversionsMatchLua() {
        assertEquals("2026-12-01 19:05:09", date("!%Y-%m-%d %H:%M:%S"))
        assertEquals("26/12/01 07 PM", date("!%y/%m/%d %I %p"))
        assertEquals("335 2 2", date("!%j %w %u"))
    }

    @Test fun namesAndLiteralTextNoLongerCrash() {
        assertEquals("Tuesday 01 December", date("!%A %d %B"))
        assertEquals("Today is Tue, Dec  1", date("!Today is %a, %b %e"))
        assertEquals("100% at 19:05", date("!100%% at %R"))
    }

    @Test fun starTGivesATable() {
        val table = LuaWidgetEngine.osDateValue("!*t", t) as LuaTable
        assertEquals(2026, table.get("year").toint())
        assertEquals(12, table.get("month").toint())
        assertEquals(1, table.get("day").toint())
        assertEquals(3, table.get("wday").toint())
    }

    @Test fun osTimeTakesADateTableAndRollsOver() {
        fun table(vararg kv: Pair<String, Int>) = LuaTable().also { t -> kv.forEach { (k, v) -> t.set(k, v) } }
        val saved = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            assertEquals(1796126400.0, LuaWidgetEngine.osTimeOf(table("year" to 2026, "month" to 12, "day" to 1)), 0.0)
            // day 0 of January 2027 is 31 December 2026, noon
            val last = LuaWidgetEngine.osDateValue("!*t", LuaWidgetEngine.osTimeOf(table("year" to 2026, "month" to 13, "day" to 0))) as LuaTable
            assertEquals(31, last.get("day").toint())
            assertEquals(12, last.get("month").toint())
        } finally { java.util.TimeZone.setDefault(saved) }
    }

    @Test fun unknownConversionIsAnErrorLikeLua52() {
        try { date("%Q"); throw AssertionError("expected an error") }
        catch (e: LuaError) { assertTrue(e.message!!.contains("invalid conversion specifier")) }
    }
}
