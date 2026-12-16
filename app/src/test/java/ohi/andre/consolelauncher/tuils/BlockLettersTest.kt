package ohi.andre.consolelauncher.tuils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockLettersTest {
    @Test
    fun halfBlocksPackTwoPixelRowsIntoALine() {
        assertEquals(
            """
            █   █ ▀█▀
            █▄▄▄█  █
            █   █  █
            ▀   ▀ ▀▀▀
            """.trimIndent(),
            BlockLetters.render("hi", BlockLetters.HALF)
        )
    }

    @Test
    fun blocksDrawEachPixelTwoCellsWide() {
        val lines = BlockLetters.render("I", BlockLetters.BLOCKS).lines()
        assertEquals(7, lines.size)
        assertEquals("██████", lines.first())
        assertEquals("  ██", lines[3])
    }

    @Test
    fun shadeAddsAShadowBelowAndRight() {
        val lines = BlockLetters.render(".", BlockLetters.SHADE).lines()
        assertEquals(8, lines.size)
        assertEquals("██", lines[6])
        assertEquals("  ░░", lines[7])
    }

    @Test
    fun unknownCharactersDrawAsAQuestionMarkAndBlankIsEmpty() {
        assertEquals(BlockLetters.render("?", BlockLetters.HALF), BlockLetters.render("§", BlockLetters.HALF))
        assertEquals("", BlockLetters.render("   ", BlockLetters.BLOCKS))
        assertTrue(TextArt.STYLES.containsAll(BlockLetters.STYLES + FigletFont.BUNDLED))
    }
}
