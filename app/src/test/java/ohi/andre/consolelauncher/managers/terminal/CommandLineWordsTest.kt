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

    private fun colour(wanted: Long, text: Long, bar: Long) =
        CommandLineWords.readableOr(wanted.toInt(), text.toInt(), bar.toInt())

    @Test fun aColourThatCannotBeReadFallsBackToTheText() {
        val text = 0xFF7AA2F7
        // A borderless theme: the accent follows a transparent border.
        assertEquals(text.toInt(), colour(0x00A45BCF, text, 0xFF1A1B26))
        assertEquals(text.toInt(), colour(0xFF000000, text, 0xFF1A1B26))
        assertEquals(text.toInt(), colour(0xFF000000, text, 0x00000000))
        assertEquals(0xFF222222.toInt(), colour(0xFFF5F5F5, 0xFF222222, 0x00000000))
    }

    @Test fun aReadableColourStays() {
        assertEquals(0xFF00E5FF.toInt(), colour(0xFF00E5FF, 0xFFFFFFFF, 0xFF101418))
        assertEquals(0xFF00E5FF.toInt(), colour(0xFF00E5FF, 0xFFFFFFFF, 0x00000000))
    }
}
