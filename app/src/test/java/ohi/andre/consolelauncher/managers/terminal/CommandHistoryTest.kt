package ohi.andre.consolelauncher.managers.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandHistoryTest {
    private fun history(vararg lines: String) = CommandHistory().apply { lines.forEach { add(it, true) } }

    @Test fun completesFromTheNewestMatch() {
        val history = history("music -next", "mode dot", "music -play")
        assertEquals("ic -play", history.completion("mus"))
        assertEquals("ic -play", history.completion("MUS"))
        assertEquals("", history.completion("music -play"))
        assertEquals("", history.completion(""))
        assertEquals("ic -next", history.completion("mus") { it != "music -play" })
    }

    @Test fun repeatsMoveToTheEnd() {
        assertEquals(listOf("pwd", "ls"), history("ls", "pwd", "ls").kept())
    }

    @Test fun theOldestGoesFirst() {
        val history = CommandHistory(2)
        listOf("a", "b", "c").forEach { history.add(it, true) }
        assertEquals(listOf("b", "c"), history.kept())
    }

    @Test fun stepsOnlyThroughLinesThatStartWithWhatWasTyped() {
        val history = history("music -next", "pwd", "music -play", "ls")
        val newest = history.before(Int.MAX_VALUE, "mus")
        assertEquals("music -play", history.at(newest))
        val older = history.before(newest, "mus")
        assertEquals("music -next", history.at(older))
        assertEquals(-1, history.before(older, "mus"))
        assertEquals(newest, history.after(older, "mus"))
        assertEquals(-1, history.after(newest, "mus"))
        assertEquals("ls", history.at(history.before(Int.MAX_VALUE, "")))
    }

    @Test fun unkeptLinesOnlyStepBack() {
        val history = CommandHistory().apply { add("reply sam hi", false) }
        assertEquals("reply sam hi", history.at(history.before(Int.MAX_VALUE, "")))
        assertEquals("", history.completion("rep"))
        assertTrue(history.kept().isEmpty())
    }

    @Test fun aLineHandedOnStaysPrivate() {
        val history = CommandHistory().apply { add("pwd", false); add("pwd", true) }
        assertTrue(history.kept().isEmpty())
        history.add("ls", true)
        history.add("pwd", true)
        assertEquals(listOf("ls", "pwd"), history.kept())
    }

    @Test fun savedLinesComeBeforeRecentOnes() {
        val history = history("pwd", "ls").apply { restore(listOf("ls", "mode dot")) }
        assertEquals(listOf("mode dot", "pwd", "ls"), history.kept())
    }

    @Test fun privateTextIsNotKept() {
        fun keeps(line: String, vararg runs: String) = CommandHistory.mayKeep(line, listOf(line) + runs, listOf("X", "Secret Notes"))
        assertTrue(keeps("music -next"))
        assertFalse(keeps(" music -next"))
        assertFalse(keeps("reply sam hi"))
        assertFalse(keeps("Webhook door open"))
        assertFalse(keeps("r hi", "reply sam hi"))
        assertFalse(keeps("apps -st secret notes"))
        assertFalse(keeps("secretnotes"))
        assertFalse(keeps("x"))
        assertTrue(keeps("flexbox"))
    }
}
