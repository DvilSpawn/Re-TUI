package ohi.andre.consolelauncher.managers.terminal

import ohi.andre.consolelauncher.managers.terminal.CommandLineWords.Kind.KNOWN
import ohi.andre.consolelauncher.managers.terminal.CommandLineWords.Kind.QUIET
import ohi.andre.consolelauncher.managers.terminal.CommandLineWords.Kind.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Test

class CommandLineWordsTest {
    private fun parts(line: String): List<Pair<String, CommandLineWords.Kind>> {
        val name = CommandLineWords.name(line, sequenceOf("Open Camera", "Signal", "gm")) { it in setOf("open", "music", "ls") }
        return CommandLineWords.parts(line, name).map { line.substring(it.start, it.end) to it.kind }
    }

    @Test fun commandsAliasesAndApps() {
        assertEquals(listOf("music" to KNOWN, "-next" to QUIET), parts("music -next"))
        assertEquals(listOf("gm" to KNOWN), parts("gm"))
        assertEquals(listOf("signal" to KNOWN), parts("signal"))
        assertEquals(listOf("ls" to KNOWN), parts("  ls"))
    }

    @Test fun theWholeAppNameIsColoured() {
        assertEquals(listOf("open" to KNOWN), parts("open cam"))
        assertEquals(listOf("open camera" to KNOWN), parts("open camera"))
    }

    @Test fun unknownOnlyOnceFinished() {
        assertEquals(emptyList<Any>(), parts("instal"))
        assertEquals(listOf("instal" to UNKNOWN), parts("instal "))
        assertEquals(listOf("signals" to UNKNOWN), parts("signals now"))
    }

    @Test fun quotesAndOptions() {
        assertEquals(listOf("music" to KNOWN, "\"a b\"" to QUIET), parts("music \"a b\""))
        assertEquals(listOf("music" to KNOWN), parts("music \"a b"))
        assertEquals(listOf("ls" to KNOWN), parts("ls - a-b"))
    }

    @Test fun nothingToColour() {
        assertEquals(emptyList<Any>(), parts(""))
        assertEquals(emptyList<Any>(), parts("   "))
    }
}
