package ohi.andre.consolelauncher.tuils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRunTest {
    private val window = 4_000L

    @Test
    fun ownAnswerCountsHoweverLate() {
        assertTrue(CommandRun.answers(run = 7L, command = 7L, age = 100L, window = window))
        assertTrue(CommandRun.answers(run = 7L, command = 7L, age = 3_600_000L, window = window))
    }

    @Test
    fun anotherCommandsAnswerNeverCounts() {
        assertFalse(CommandRun.answers(run = 7L, command = 8L, age = 100L, window = window))
        // Closed by hand: the panel is no command's.
        assertFalse(CommandRun.answers(run = 7L, command = 0L, age = 100L, window = window))
    }

    @Test
    fun unsignedOutputCountsOnlyWithinTheWindow() {
        assertTrue(CommandRun.answers(run = 0L, command = 7L, age = window, window = window))
        assertFalse(CommandRun.answers(run = 0L, command = 7L, age = window + 1, window = window))
    }

    @Test
    fun everyCommandHasItsOwnNumber() {
        val first = CommandRun.next()
        assertNotEquals(0L, first)
        assertNotEquals(first, CommandRun.next())
    }

    @Test
    fun withinIsUndoneEvenWhenItFails() {
        CommandRun.within(3L) {
            CommandRun.within(4L) { assertEquals(4L, CommandRun.current) }
            assertEquals(3L, CommandRun.current)
        }
        runCatching { CommandRun.within(5L) { error("failed") } }
        assertEquals(0L, CommandRun.current)
    }

    @Test
    fun aThreadWorksForTheCommandThatStartedIt() {
        var seen = -1L
        lateinit var thread: StoppableThread
        CommandRun.within(9L) {
            thread = object : StoppableThread() {
                override fun run() {
                    super.run()
                    seen = CommandRun.current
                }
            }
        }
        thread.start()
        thread.join()
        assertEquals(9L, seen)
        assertEquals(0L, CommandRun.current)
    }
}
