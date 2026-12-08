package ohi.andre.consolelauncher.tuils

import android.content.Context

/** Every way typed text can become ASCII art: the bundled FIGlet fonts, then Re:TUI's own block letters. */
object TextArt {
    val STYLES: List<String> = FigletFont.BUNDLED + BlockLetters.STYLES

    fun render(context: Context, style: String, text: String): String =
        if (style in BlockLetters.STYLES) BlockLetters.render(text, style)
        else FigletFont.load(context, style)?.render(text.trim()).orEmpty()
}
