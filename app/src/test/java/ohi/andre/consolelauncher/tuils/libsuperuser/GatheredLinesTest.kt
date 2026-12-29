package ohi.andre.consolelauncher.tuils.libsuperuser

import org.junit.Assert.assertEquals
import org.junit.Test

class GatheredLinesTest {
    private val turns = ArrayList<Runnable>()
    private val shown = ArrayList<Triple<Long, String, Boolean>>()
    private val lines = GatheredLines({ turns += it }) { run, text, several -> shown += Triple(run, text, several) }

    /** The home gets to what was waiting for its turn. */
    private fun turn() { val now = turns.toList(); turns.clear(); now.forEach { it.run() } }

    @Test fun aSlowCommandShowsLineByLine() {
        listOf("one", "two", "three").forEach { lines.add(7L, it); turn() }
        assertEquals(listOf("one", "two", "three").map { Triple(7L, it, false) }, shown)
    }

    @Test fun aFastOneShowsWhatHasCome() {
        lines.add(7L, "1")
        turn()
        (2..500).forEach { lines.add(7L, "$it") }
        assertEquals(1, turns.size)
        turn()
        assertEquals(listOf(Triple(7L, "1", false), Triple(7L, (2..500).joinToString("\n"), true)), shown)
    }

    @Test fun theLastLinesAreNeverHeldBack() {
        lines.add(7L, "a")
        lines.add(7L, "b")
        turn()
        lines.add(7L, "c")
        assertEquals(1, turns.size)
        turn()
        assertEquals("c", shown.last().second)
    }

    @Test fun eachCommandKeepsItsOwnLinesInOrder() {
        lines.add(7L, "a")
        lines.add(7L, "b")
        lines.add(8L, "c")
        lines.add(8L, "")
        turn()
        assertEquals(listOf(Triple(7L, "a\nb", true), Triple(8L, "c\n", true)), shown)
    }
}
