package ohi.andre.consolelauncher.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Re:TUI's wallpaper scenes, all in the app; the artwork two of them draw (Clouds, Nagomi's pond bed) is in its assets. */
object WallpaperLibrary {
    /** Every scene, in the order the pickers show them. */
    val SCENES: List<String> = listOf("solid", ohi.andre.consolelauncher.wallpaper.pixel.BlossomsView.SCENE, "black hole",
        ohi.andre.consolelauncher.wallpaper.pixel.PhotoDitherView.SCENE, ohi.andre.consolelauncher.wallpaper.pixel.RipplesView.SCENE,
        ohi.andre.consolelauncher.wallpaper.pixel.DoomFireView.SCENE, ohi.andre.consolelauncher.wallpaper.pixel.ShorelineView.SCENE,
        "topo noise", "pixel dream", "clouds", "nagomi", "astro chart", "matrix rain", "touch grass", "numeral", "iron filings",
        "night sky", "circuit", "fluid", "bz reaction", "crown shyness", "storm", "horizon")

    /** A bundled wallpaper image at its own pixel size, or null if it cannot be read. */
    fun image(context: Context, name: String): Bitmap? = runCatching {
        context.assets.open("wallpaper/$name").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) }
    }.getOrNull()
}
