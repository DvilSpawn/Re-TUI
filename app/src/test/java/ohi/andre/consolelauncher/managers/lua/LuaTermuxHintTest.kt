package ohi.andre.consolelauncher.managers.lua

import org.junit.Assert.assertEquals
import org.junit.Test

class LuaTermuxHintTest {
    @Test fun dashNotFound() = assertEquals("pkg install jq", LuaWidgetEngine.missingPackageHint("retui: 1: jq: not found\n"))

    @Test fun bashCommandNotFound() = assertEquals("pkg install yt-dlp", LuaWidgetEngine.missingPackageHint("bash: yt-dlp: command not found"))

    @Test fun lastMissingCommandWins() =
        assertEquals("pkg install tailscale", LuaWidgetEngine.missingPackageHint("retui: 1: foo: not found\nretui: 2: tailscale: not found"))

    @Test fun otherErrorsGiveNoHint() = assertEquals("", LuaWidgetEngine.missingPackageHint("permission denied"))
}
