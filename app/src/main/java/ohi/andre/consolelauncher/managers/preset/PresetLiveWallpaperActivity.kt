package ohi.andre.consolelauncher.managers.preset

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings

/**
 * Opens Android's live wallpaper page for a preset's wallpaper. The preset's settings are staged so the page previews
 * them, and only become the wallpaper's when the user sets it there; cancelling leaves the current one as it was.
 * Systems that go straight home after applying are caught by the wallpaper service, as for Use on phone.
 */
class PresetLiveWallpaperActivity : Activity() {
    private var name: String? = null
    private var component: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        name = intent.getStringExtra(EXTRA_PRESET)
        component = name?.let { runCatching { PresetWallpaper.liveComponent(it) }.getOrNull() }
        if (savedInstanceState != null) return
        val target = component?.let { ComponentName(packageName, it) } ?: return finish()
        runCatching { PresetWallpaper.stageLive(applicationContext, name!!) }
        val change = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, target)
        runCatching { startActivityForResult(change, REQUEST) }
            .onFailure { runCatching { startActivityForResult(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER), REQUEST) }.onFailure { finish() } }
    }

    @Deprecated("Activity result API is not used by this trampoline")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val preset = name
        // Some Android versions report cancel even after setting it, so trust the wallpaper actually in use.
        val current = WallpaperManager.getInstance(this).wallpaperInfo?.component
        if (preset != null && current?.packageName == packageName && current.className == component) {
            runCatching { PresetWallpaper.restoreLive(applicationContext, preset) }
        } else {
            RetuiWallpaperSettings.discardPending(this)
        }
        finish()
    }

    companion object {
        const val EXTRA_PRESET = "preset"
        private const val REQUEST = 41
    }
}
