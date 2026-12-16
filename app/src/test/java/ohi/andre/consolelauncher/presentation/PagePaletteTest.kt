package ohi.andre.consolelauncher.presentation

import ohi.andre.consolelauncher.commands.tuixt.SettingsColorSafety.contrast
import org.junit.Assert.*
import org.junit.Test

class PagePaletteTest {
    private fun c(hex: String) = hex.toLong(16).toInt()
    private fun palette(background: String, output: String, text: String, input: String) =
        PagePalette(c(background), c(output), c(text), c(input))

    private fun reads(name: String, p: PagePalette) {
        assertEquals("$name page is solid", 0xFF, p.page ushr 24)
        for ((part, colour) in listOf("ink" to p.ink, "dim" to p.dim, "accent" to p.accent))
            assertTrue("$name $part ${contrast(colour, p.page)}", contrast(colour, p.page) >= 4.5)
    }

    @Test fun aClearPanelShowsTheBackgroundAndGoodColoursAreKept() {
        val p = palette("FF24283B", "00000000", "FFC0CAF5", "FF7AA2F7")
        assertEquals(c("FF24283B"), p.page); assertEquals(c("FFC0CAF5"), p.ink); assertEquals(c("FF7AA2F7"), p.accent)
    }

    @Test fun textLikeTheBackgroundReadsOnItsOwnPanel() {
        assertEquals(c("FFFFF5EB"), palette("FF282828", "FFFFF5EB", "FF282828", "FF282828").page)
    }

    @Test fun aLightPageStaysLight() {
        val p = palette("FFFFFFFF", "FFFFFFFF", "FFFF0000", "FFFF0000")
        assertEquals(c("FFFFFFFF"), p.page); reads("red on white", p)
    }

    @Test fun marketPresetsRead() {
        for ((name, v) in mapOf("earthy" to "FFD9C9B2 FF958578 FFF8F6EE FFF8F6EE", "kois" to "FFD9C9B2 006A7D5A FFF8F6EE FFF8F6EE",
            "grand theft" to "FF33151B D0532326 FFEAE7E8 FFEA675B", "samurai" to "FF1D232A D01F252C FFE8E9E9 FF7C94B6",
            "f-14" to "FF0A050A D00C0711 FFE6E6E6 FF7D6ECA", "skynet" to "00000000 00000000 FFE5E7EB FF34D399")) {
            val (b, o, t, i) = v.split(' '); reads(name, palette(b, o, t, i))
        }
    }

    @Test fun anyColoursRead() {
        val random = java.util.Random(7)
        repeat(5000) { n -> reads("random $n", PagePalette(random.nextInt(), random.nextInt(), random.nextInt(), random.nextInt())) }
        for (same in listOf("FF000000", "FF777777", "FFFFFFFF", "00000000")) reads(same, palette(same, same, same, same))
    }
}
