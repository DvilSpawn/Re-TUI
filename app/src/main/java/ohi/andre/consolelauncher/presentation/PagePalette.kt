package ohi.andre.consolelauncher.presentation

import ohi.andre.consolelauncher.commands.tuixt.SettingsColorSafety.composite
import ohi.andre.consolelauncher.commands.tuixt.SettingsColorSafety.contrast

/**
 * The settings page's colours, all from what the home screen already shows: its output panel over its background, its
 * output text and its input text. Nothing here is a setting of its own, and a look whose colours clash (or are clear)
 * still gives a page that reads: a shade moves until it does, its hue kept.
 */
internal class PagePalette(private val background: Int, private val output: Int, private val text: Int, private val input: Int) {
    /** The page's background, always solid. */
    val page: Int
    val ink: Int
    /** Help texts, lines and unselected names: between the two. */
    val dim: Int
    val accent: Int

    init {
        val solidText = text or BLACK
        val panel = composite(output, composite(background, BLACK))
        page = shade(panel, solidText, BODY, stay = true)
        ink = shade(solidText, page, SMALL)
        dim = toward((ink and 0x00FFFFFF) or (0x99 shl 24), ink, page)
        accent = shade(input or BLACK, page, SMALL)
    }

    /**
     * [colour] made darker or lighter, away from [other], only as far as [ratio] asks. A light page stays light and a
     * dark one dark ([stay]); words may cross to the other side of a mid-tone page when their own has no room.
     */
    private fun shade(colour: Int, other: Int, ratio: Double, stay: Boolean = false): Int {
        val now = contrast(colour, other)
        if (now >= ratio) return colour
        val best = if (contrast(WHITE, other) > contrast(BLACK, other)) WHITE else BLACK
        val own = if (contrast(colour, BLACK) > contrast(other, BLACK)) WHITE else BLACK
        // Two colours this alike have no lighter one worth keeping.
        val end = if (now >= ALIKE && (stay || contrast(own, other) >= ratio)) own else best
        return step(colour, end) { contrast(it, other) >= ratio }
    }

    private fun toward(colour: Int, end: Int, page: Int): Int = step(composite(colour, page), end) { contrast(it, page) >= SMALL }

    private fun step(colour: Int, end: Int, reads: (Int) -> Boolean): Int =
        (0..20).map { composite((end and 0x00FFFFFF) or ((it * 255 / 20) shl 24), colour) }.let { steps -> steps.firstOrNull(reads) ?: steps.last() }

    companion object {
        @Volatile private var last: PagePalette? = null

        /** A screen asks once per colour it draws, nearly always for the same look. */
        fun of(background: Int, output: Int, text: Int, input: Int): PagePalette =
            last?.takeIf { it.background == background && it.output == output && it.text == text && it.input == input }
                ?: PagePalette(background, output, text, input).also { last = it }

        private const val BLACK = -0x1000000
        private const val WHITE = -1
        /** WCAG's contrast for small text (AA), and for body text meant to be read at length (AAA). */
        private const val SMALL = 4.5
        private const val BODY = 7.0
        private const val ALIKE = 1.5
    }
}
