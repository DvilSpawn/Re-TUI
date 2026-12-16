package ohi.andre.consolelauncher.managers.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingControlsTest {
    private val names = SettingsMap.all.map { it.label() }.toSet()

    @Test
    fun everyFormatAndCardNamesARealSetting() {
        for (name in FormatTokens.byName.keys) assertTrue(name, name in names)
        for (name in StyleCards.keys) assertTrue(name, name in names)
        for (name in SettingControls.CHOICES.keys) assertTrue(name, name in names)
    }

    @Test
    fun everySettingGetsAControl() {
        for (s in SettingsMap.all) assertNotNull(s.label(), SettingControls.kindOf(s))
    }

    @Test
    fun formatsSplitAndJoinBackExactly() {
        val formats = SettingsMap.all.filter { it.label() in FormatTokens.byName }.map { it.label()!! to it.defaultValue().orEmpty() } +
            StyleCards.byPart.values.flatten().flatMap { it.values.entries }.filter { it.key in FormatTokens.byName }.map { it.key to it.value }
        for ((name, format) in formats) {
            val pieces = FormatTokens.split(format, FormatTokens.byName.getValue(name))
            assertEquals(name, format, pieces.joinToString(""))
        }
    }

    @Test
    fun notificationFormatReadsAsPieces() {
        val tokens = FormatTokens.byName.getValue("notification_format")
        val pieces = FormatTokens.split("[%t] %pkg: %[100][teal]title --- %text", tokens)
        assertEquals(listOf("[", "%t", "] ", "%pkg", ": ", "%[100][teal]title", " --- ", "%text"), pieces)
        val field = FormatTokens.read("%[100][teal]title", tokens) as FormatTokens.Piece.Field
        assertEquals(100, field.length)
        assertEquals("teal", field.colour)
        assertEquals("title", field.token?.meaning)
        assertEquals("%[40]title", FormatTokens.field("title", 40, null))
    }

    @Test
    fun conditionsListsAndBarsAreOnePieceEach() {
        val battery = FormatTokens.byName.getValue("battery_format")
        assertEquals(listOf("%(Charging: /)", "%v", "%"), FormatTokens.split("%(Charging: /)%v%", battery))
        val c = FormatTokens.read("%(Charging: /)", battery) as FormatTokens.Piece.Condition
        assertEquals("Charging: ", c.yes)
        assertEquals("", c.no)
        val unlock = FormatTokens.byName.getValue("unlock_counter_format")
        val pieces = FormatTokens.split("Unlocked %c times (%a10/)%n%t(Unlock n. %i --> %w)3", unlock)
        assertTrue(pieces.toString(), "%a10/" in pieces && "%t(Unlock n. %i --> %w)3" in pieces)
        assertEquals(3, (FormatTokens.read("%t(Unlock n. %i --> %w)3", unlock) as FormatTokens.Piece.Recent).count)
    }

    @Test
    fun samplesReadLikeTheHomeScreen() {
        assertEquals("Charging: 81%", FormatTokens.sample("%(Charging: /)%v%", FormatTokens.byName.getValue("battery_format")))
        assertEquals("Available RAM: 6.57 GB of 14.86 GB (44.22%)",
            FormatTokens.sample("Available RAM: %avgb GB of %totgb GB (%av%%)", FormatTokens.byName.getValue("ram_format")))
        assertEquals("[11:41] com.messages: Sam --- See you at 6",
            FormatTokens.sample("[%t] %pkg: %[100][teal]title --- %text", FormatTokens.byName.getValue("notification_format")))
    }

    @Test
    fun conditionsMayHoldBrackets() {
        val notes = FormatTokens.byName.getValue("notes_header")
        assertEquals(listOf("%(notes (%c)%n/)"), FormatTokens.split("%(notes (%c)%n/)", notes))
        assertEquals("notes (8)\n", FormatTokens.sample("%(notes (%c)%n/)", notes))
        val c = FormatTokens.read("%(notes (%c)%n/)", notes) as FormatTokens.Piece.Condition
        assertEquals("notes (%c)%n", c.yes)
    }

    @Test
    fun anEmptyCardMatchesEmptySettings() {
        val values = mapOf("notes_header" to "", "notes_footer" to "")
        assertEquals("bare", StyleCards.current("notes") { values[it] }?.name)
    }

    @Test
    fun theCurrentCardIsFound() {
        val values = mapOf("battery_format" to "%v%", "battery_progress_bar" to "true")
        assertEquals("bar", StyleCards.current("battery") { values[it] }?.name)
    }
}
