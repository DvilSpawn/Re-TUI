package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which scripts the creator takes for its own, and may open again. */
class WidgetCreatorScriptTest {
    private val design = WidgetCreator.newDesign("Card").apply {
        getJSONArray("layers").put(WidgetCreator.newLayer(this, "text", 1)).put(WidgetCreator.newLayer(this, "bar", 1))
    }
    private val script = WidgetCreator.generate(design, "card")

    /** A script written by an earlier version: "card" and "first" before scripts carried a check, "checked" when it counted the name. */
    private fun old(name: String) = checkNotNull(javaClass.getResource("/widget-creator/$name.lua")).readText()

    @Test
    fun whatItWritesOpensAgainWithTheSameDesign() {
        assertTrue(WidgetCreator.isCreatorScript(script))
        assertEquals(design.toString(), WidgetCreator.designOf(script).toString())
    }

    @Test
    fun scriptsFromBeforeTheCheckStillOpen() {
        for (name in listOf("card", "first", "checked")) {
            assertEquals(name == "checked", old(name).contains("Creator check"))
            assertTrue(name, WidgetCreator.isCreatorScript(old(name)))
            assertFalse(name, WidgetCreator.isCreatorScript(old(name).replace("ui:set_tick", "ui:set_tick ")))
        }
    }

    @Test
    fun aNameInAnyScriptGivesAnIdNoOtherWidgetHas() {
        assertEquals("my_widget", WidgetCreator.idFor("My widget") { false })
        assertEquals("my_widget_3", WidgetCreator.idFor("My widget") { it in setOf("my_widget", "my_widget_2") })
        assertEquals("widget", WidgetCreator.idFor("Часы") { false })
        assertEquals("widget_2", WidgetCreator.idFor("時計") { it == "widget" })
    }

    @Test
    fun aNameAnotherWidgetHasGetsANumber() {
        assertEquals("My widget", WidgetCreator.nameFor("My widget", listOf("Clock")))
        assertEquals("My widget 2", WidgetCreator.nameFor("My widget", listOf("my widget", "Clock")))
        assertEquals("時計 3", WidgetCreator.nameFor("時計", listOf("時計", "時計 2")))
    }

    @Test
    fun aWidgetIsFoundByTheNameItShows() {
        val widgets = linkedMapOf("qa_old" to "QA new", "widget" to "Часы", "card" to "qa_new_2")
        assertEquals("qa_old", WidgetCreator.find("qa new", widgets))
        assertEquals("qa_old", WidgetCreator.find("qa_new", widgets))
        assertEquals("card", WidgetCreator.find("qa_new_2", widgets))
        assertEquals("widget", WidgetCreator.find("часы", widgets))
        assertEquals(null, WidgetCreator.find("時計", widgets))
        assertEquals(null, WidgetCreator.find("", widgets))
    }

    @Test
    fun wordsThatLookLikeTheEndOfTheDesignAreKept() {
        for (words in listOf("]==]", "A ]==]==] B", "]==", "--[==[widget-creator ]==]", "\\u005d==]")) {
            val design = WidgetCreator.newDesign("Card").apply {
                getJSONArray("layers").put(WidgetCreator.newLayer(this, "text", 1).put("text", words).put("name", words))
            }
            val script = WidgetCreator.generate(design, "card")
            assertEquals(words, design.toString(), WidgetCreator.designOf(script)?.toString())
            assertTrue(words, WidgetCreator.isCreatorScript(script))
        }
    }

    @Test
    fun aScriptChangedByHandIsCode() {
        val inCode = script.replaceFirst("HELLO", "BYE")
        assertNotEquals(script, inCode)
        assertFalse(WidgetCreator.isCreatorScript(inCode))
        assertFalse(WidgetCreator.isCreatorScript(script.replace("\"text\":\"HELLO\"", "\"text\":\"BYE\"")))
        assertFalse(WidgetCreator.isCreatorScript(script + "function on_click() end\n"))
        assertFalse(WidgetCreator.isCreatorScript("-- name = \"Card\"\nfunction on_load() end\n"))
        assertFalse(WidgetCreator.isCreatorScript(null))
    }

    @Test
    fun aNewNameInTheScriptDoesNotCount() {
        for (made in listOf(script, old("card"), old("first"), old("checked"))) {
            val lines = made.lines()
            for (name in listOf("-- name = \"Other\"", "--name='Other'")) {
                assertTrue(WidgetCreator.isCreatorScript((listOf(name) + lines.drop(1)).joinToString("\n")))
                assertFalse(WidgetCreator.isCreatorScript((listOf(name) + lines.drop(1)).joinToString("\n").replaceFirst("cache = {}", "cache = nil")))
            }
            // Only the name at the head: the size below it is the widget's own.
            assertFalse(WidgetCreator.isCreatorScript(made.replaceFirst("-- size = \"", "-- size = \"1")))
        }
    }

    @Test
    fun theLineWithTheIdDoesNotCount() {
        val renamed = script.replace("widget creator card\n", "widget creator other\n")
        assertNotEquals(script, renamed)
        assertTrue(WidgetCreator.isCreatorScript(renamed))
    }

    @Test
    fun aScriptAnotherVersionWroteStillOpens() {
        // As if the creator wrote its helpers another way when this was saved.
        val body = script.substringBefore("-- Creator check: ").replace("local cache = {}", "local cache, more = {}, {}")
        val other = body + "-- Creator check: " + WidgetCreator.check(body) + "\n"
        assertNotEquals(script, other)
        assertTrue(WidgetCreator.isCreatorScript(other))
        assertFalse(WidgetCreator.isCreatorScript(other.replace("more = {}", "more = nil")))
    }
}
