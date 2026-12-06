package ohi.andre.consolelauncher.commands.tuixt

import android.content.Intent
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.managers.settings.SettingsPreviewFixture
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.xml.XMLPrefsManager
import ohi.andre.consolelauncher.managers.xml.options.*
import ohi.andre.consolelauncher.presentation.*
import ohi.andre.consolelauncher.tuils.*
import ohi.andre.consolelauncher.tuils.frame.TerminalBorderDrawable
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONObject
import java.io.File

/** Opt-in read-only investigation of the device's real settings; never saves a draft. */
class WirelessLauncherReviewTest {
    @Test fun outputFrameFlipKeepsItsMirrorInConstantState() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            fun render(drawable: android.graphics.drawable.Drawable): android.graphics.Bitmap {
                val bitmap = android.graphics.Bitmap.createBitmap(300,100,android.graphics.Bitmap.Config.ARGB_8888)
                drawable.setBounds(0,0,300,100); drawable.draw(android.graphics.Canvas(bitmap))
                return bitmap
            }
            val normal = render(TerminalBorderDrawable(android.graphics.Color.BLACK,android.graphics.Color.GREEN,3,0f,false,0f,0f,true))
            val frame = TerminalBorderDrawable(android.graphics.Color.BLACK,android.graphics.Color.GREEN,3,0f,false,0f,0f,true,flipVertically=true)
            val flipped = render(frame)
            val copied = render(frame.constantState!!.newDrawable())
            try {
                var mirroredError = 0L
                var originalError = 0L
                for (y in 0 until 100) for (x in 0 until 300) {
                    val expected = normal.getPixel(x,99-y)
                    val actual = flipped.getPixel(x,y)
                    for (shift in listOf(0,8,16,24)) {
                        mirroredError += kotlin.math.abs(((expected ushr shift) and 255)-((actual ushr shift) and 255))
                        originalError += kotlin.math.abs(((normal.getPixel(x,y) ushr shift) and 255)-((actual ushr shift) and 255))
                    }
                    assertEquals(actual,copied.getPixel(x,y))
                }
                // Rasterizing a reflected vector can vary at antialiased edges; compare against both orientations.
                assertTrue("Frame did not flip: mirror error=$mirroredError original error=$originalError", originalError > 0 && mirroredError < originalError / 5)
            } finally { normal.recycle(); flipped.recycle(); copied.recycle() }
        }
    }
}
