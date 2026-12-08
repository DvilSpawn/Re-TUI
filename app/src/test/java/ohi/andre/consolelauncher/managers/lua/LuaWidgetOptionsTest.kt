package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertEquals
import org.junit.Test

class LuaWidgetOptionsTest {
    private val script = """
        -- name = "Clock"
        -- option_face = "digits|analog | words"
        -- option_cities = "text:America/New_York,Asia/Tokyo"
        -- option_empty = ""
        -- permissions = "active-tick"
        local x = 1
        -- option_late = "a|b"
    """.trimIndent()

    @Test fun choicesKeepOrderAndFirstIsDefault() {
        val face = LuaWidgetManager.options(script).first { it.key == "face" }
        assertEquals(listOf("digits", "analog", "words"), face.choices)
        assertEquals("digits", face.default)
    }

    @Test fun textOptionHasNoChoices() {
        val cities = LuaWidgetManager.options(script).first { it.key == "cities" }
        assertEquals(null, cities.choices)
        assertEquals("America/New_York,Asia/Tokyo", cities.default)
    }

    @Test fun emptyAndPostHeaderOptionsAreIgnored() =
        assertEquals(listOf("face", "cities"), LuaWidgetManager.options(script).map { it.key })
}
