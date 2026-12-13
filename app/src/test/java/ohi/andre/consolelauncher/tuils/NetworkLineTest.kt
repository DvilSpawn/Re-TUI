package ohi.andre.consolelauncher.tuils

import ohi.andre.consolelauncher.managers.settings.FormatTokens
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class NetworkLineTest {
    private fun ip(vararg text: String) = text.map(InetAddress::getByName)

    @Test fun globalAndLinkLocalAddressesAreToldApart() {
        val all = ip("192.168.0.10", "fe80:0:0:0:1:2:3:4", "fd00:0:0:0:1:2:3:4", "2a00:1:0:0:1:2:3:4")
        assertEquals("2a00:1:0:0:1:2:3:4", NetUtils.ipv6(all, linkLocal = false))
        assertEquals("fe80:0:0:0:1:2:3:4", NetUtils.ipv6(all, linkLocal = true))
        assertEquals("", NetUtils.ipv6(ip("192.168.0.10", "fd00:0:0:0:1:2:3:4", "fe80:0:0:0:1:2:3:4"), linkLocal = false))
        assertEquals("", NetUtils.ipv6(ip("192.168.0.10"), linkLocal = true))
    }

    @Test fun ratesComeFromTheTimeBetweenReadings() {
        val rate = TrafficRate()
        assertFalse(rate.sample(1_000, 500, 10_000))
        assertTrue(rate.sample(721_000, 36_500, 13_000))
        assertEquals(240_000, rate.down); assertEquals(12_000, rate.up)
        assertFalse("too soon", rate.sample(900_000, 40_000, 13_100))
        assertEquals(240_000, rate.down)
        assertFalse("after a long pause", rate.sample(9_000_000, 40_000, 60_000))
        assertEquals(0, rate.down)
        assertFalse("not reported", rate.sample(-1, -1, 63_000))
    }

    @Test fun ratesReadShort() {
        assertEquals(listOf("0 B/s", "999 B/s", "240 kB/s", "1.2 MB/s"), listOf(0L, 999L, 240_900L, 1_200_000L).map(TrafficRate::label))
    }

    @Test fun longerPlaceholdersAreNotReadAsIp6() {
        val tokens = FormatTokens.byName.getValue("network_info_format")
        assertEquals(listOf("%ip6a", " ", "%ip6b", " ", "%ip6", " ↓ ", "%rxrate"), FormatTokens.split("%ip6a %ip6b %ip6 ↓ %rxrate", tokens))
        assertEquals("2a00::1 ↓ 240 kB/s", FormatTokens.sample("%ip6a ↓ %rxrate", tokens))
    }
}
