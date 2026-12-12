package ohi.andre.consolelauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class UIManagerUnifiedStatusTest {
    @Test fun compactsUnifiedStatusValues() {
        assertEquals("23 C", UIManager.compactUnifiedLine("23 C\nCloudy"))
        assertEquals(
            "Partly cloudy",
            UIManager.compactUnifiedWeatherCondition("Weather: Partly cloudy, Temp: 29.7")
        )
        assertEquals("267.15/460.98 GB", UIManager.compactUnifiedCapacity(267.15, 460.98))
        assertEquals("", UIManager.compactUnifiedCapacity(0.0, 0.0))
        assertEquals(true, UIManager.shouldAutoHideUnifiedModules(""))
        assertEquals(false, UIManager.shouldAutoHideUnifiedModules("music"))
    }
}
