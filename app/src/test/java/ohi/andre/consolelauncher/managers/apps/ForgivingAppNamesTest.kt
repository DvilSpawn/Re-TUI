package ohi.andre.consolelauncher.managers.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgivingAppNamesTest {
    private data class App(val name: String, val uses: Int = 0)

    private val apps = listOf(App("WhatsApp"), App("Play Store"), App("Google Maps"), App("Maps.me"), App("Calculator"),
        App("Calendar"), App("Camera"), App("YouTube Music"), App("YouTube"))

    private fun find(q: String, list: List<App> = apps) = ForgivingAppNames.find(q, list, { it.name }, { it.uses })?.name

    @Test fun partlyTypedAndSlippedNamesOpenTheirApp() {
        assertEquals("WhatsApp", find("whatsap"))
        assertEquals("WhatsApp", find("watsapp"))
        assertEquals("WhatsApp", find("whatap"))
        assertEquals("Play Store", find("play strore"))
        assertEquals("Play Store", find("playstor"))
        assertEquals("Google Maps", find("google maps"))
        assertEquals("Google Maps", find("maps goo"))
        assertEquals("Calculator", find("calcu"))
        assertEquals("Camera", find("camrea"))
    }

    @Test fun aGuessOpensNothing() {
        assertNull(find("ca"))            // too short
        assertNull(find("youtu"))         // YouTube or YouTube Music
        assertNull(find("cal"))           // Calculator or Calendar
        assertNull(find("maps"))          // Google Maps or Maps.me
        assertEquals("YouTube", find("youtube"))  // a whole word beats the start of YouTube Music
        assertNull(find("how tall is everest"))
        assertNull(find("ls"))
        assertNull(find("netflix"))
    }

    @Test fun aMuchMoreUsedAppBreaksATie() {
        val used = listOf(App("Calculator", uses = 40), App("Calendar", uses = 2))
        assertEquals("Calculator", find("cal", used))
        assertNull(find("cal", listOf(App("Calculator", uses = 5), App("Calendar", uses = 3))))
    }

    @Test fun oneEdit() {
        assertTrue(ForgivingAppNames.oneEditApart("strore", "store"))
        assertTrue(ForgivingAppNames.oneEditApart("camrea", "camera"))
        assertTrue(ForgivingAppNames.oneEditApart("watsapp", "whatsapp"))
        assertFalse(ForgivingAppNames.oneEditApart("store", "store"))
        assertFalse(ForgivingAppNames.oneEditApart("stoer", "storm"))
    }
}
