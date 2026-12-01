package ohi.andre.consolelauncher.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.Toast
import ohi.andre.consolelauncher.wallpaper.nagomi.NagomiView
import ohi.andre.consolelauncher.wallpaper.nagomi.NagomiBackground
import ohi.andre.consolelauncher.wallpaper.nagomi.NagomiWallpaperService
import java.io.File
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import androidx.core.util.AtomicFile
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.AdapterView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog
import ohi.andre.consolelauncher.commands.tuixt.TuixtDialog.ConfirmAction
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleHeader
import ohi.andre.consolelauncher.managers.settings.AppearanceSettings
import ohi.andre.consolelauncher.managers.settings.LauncherSettings
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.tuils.frame.CrtOverlayDrawable
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.applyFullscreen
import ohi.andre.consolelauncher.wallpaper.astro.AstroChartView
import ohi.andre.consolelauncher.wallpaper.pixel.DoomFireView
import ohi.andre.consolelauncher.wallpaper.pixel.PhotoDitherView
import ohi.andre.consolelauncher.wallpaper.pixel.PixelLook
import ohi.andre.consolelauncher.wallpaper.pixel.RipplesView
import ohi.andre.consolelauncher.wallpaper.pixel.TouchGrassView
import ohi.andre.consolelauncher.wallpaper.pixel.NumeralView
import ohi.andre.consolelauncher.wallpaper.pixel.NightSkyView
import ohi.andre.consolelauncher.wallpaper.pixel.BlossomsView
import ohi.andre.consolelauncher.wallpaper.pixel.TopoView
import ohi.andre.consolelauncher.wallpaper.pixel.WorldInks
import ohi.andre.consolelauncher.wallpaper.pixel.BzView
import ohi.andre.consolelauncher.wallpaper.pixel.CrownShynessView
import ohi.andre.consolelauncher.wallpaper.pixel.StormView
import ohi.andre.consolelauncher.wallpaper.pixel.HorizonView
import ohi.andre.consolelauncher.wallpaper.pixel.CircuitView
import ohi.andre.consolelauncher.wallpaper.pixel.FluidView
import ohi.andre.consolelauncher.wallpaper.pixel.IronFilingsView
import ohi.andre.consolelauncher.wallpaper.pixel.InkChoice
import ohi.andre.consolelauncher.wallpaper.pixel.PixelInks
import ohi.andre.consolelauncher.wallpaper.pixel.ShorelineView
import ohi.andre.consolelauncher.wallpaper.astro.AstroWorld

private const val PHOTO_REQUEST = 3078
private const val APPLY_REQUEST = 3079
private const val NAGOMI_APPLY_REQUEST = 3080

class RetuiWallpaperActivity : ohi.andre.consolelauncher.localization.LocalizedAppCompatActivity() {
    private lateinit var root: FrameLayout
    private lateinit var preview: android.view.View
    private lateinit var sceneSpinner: Spinner
    private lateinit var applyButton: Button
    private var previewAvailable = true
    private lateinit var colorSpinner: Spinner
    private lateinit var colorLabel: TextView
    private lateinit var densityLabel: TextView
    private lateinit var heightLabel: TextView
    private lateinit var boundsLabel: TextView
    private lateinit var zoomLabel: TextView
    private lateinit var zoomMinus: Button
    private lateinit var zoomPlus: Button
    private val positionControls = mutableListOf<View>()
    private val tuningControls = mutableListOf<View>()
    private val pixelColorControls = mutableListOf<Button>()
    private val fireColorControls = mutableListOf<Button>()
    private lateinit var fireColorRow: View
    private lateinit var pixelColorRow: View
    private lateinit var settingsPanel: View
    private lateinit var regrowRow: View
    private lateinit var regrowButton: Button
    private lateinit var panelParams: FrameLayout.LayoutParams
    private var scene = BlossomsView.SCENE
    private lateinit var nagomiControls: LinearLayout
    private lateinit var grassCredit: TextView
    private var nagomiBackground: File? = null
    private var pickedPhoto: File? = null
    private var wasOursBeforeApply = false
    private lateinit var photoControls: View
    private lateinit var ripplesButton: TextView
    private lateinit var shoreControls: LinearLayout
    private lateinit var inkControls: LinearLayout
    private var resumed = false
    private var imageRevision = 0
    private var imageLoading = false


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyFullscreen(this)

        root = FrameLayout(this)
        scene = savedInstanceState?.getString("preview_scene") ?: intent.getStringExtra("preview_scene") ?: RetuiWallpaperSettings.scene(this)
        nagomiBackground = if (savedInstanceState?.containsKey("nagomi_background") == true)
            savedInstanceState.getString("nagomi_background")?.let(::File)?.takeIf { it.isFile }
        else NagomiBackground.saved(this).takeIf { it.isFile }
        preview = createPreview(scene)
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        addPositionControl("↑", edge(Gravity.TOP or Gravity.CENTER_HORIZONTAL, top = 278)) { move(0f, -16f) }
        addPositionControl("↓", edge(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bottom = 12)) { move(0f, 16f) }
        addPositionControl("←", edge(Gravity.START or Gravity.CENTER_VERTICAL)) { move(-16f, 0f) }
        addPositionControl("→", edge(Gravity.END or Gravity.CENTER_VERTICAL)) { move(16f, 0f) }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.argb(184, 18, 14, 24))
        }
        settingsPanel = panel
        val selectors = row()
        selectors.addView(label(getString(R.string.editor_retuiwallpaperactivity_wallpaper_f00e8)))
        val scenes = availableScenes()
        sceneSpinner = spinner(scenes, scenes.indexOf(scene).coerceAtLeast(0), ::switchScene)
        selectors.addView(sceneSpinner)
        colorLabel = label(getString(R.string.editor_retuiwallpaperactivity_color_34171))
        selectors.addView(colorLabel)
        colorSpinner = paletteSpinner()
        selectors.addView(colorSpinner)
        panel.addView(selectors)

        pixelColorRow = row().apply {
            addView(label(getString(R.string.wallpaper_pixel_colors)))
            listOf("BG", "DIM", "MID", "LIT", "HOVER", "CREST").forEachIndexed { index, name ->
                pixelColorControls += compactControl(name) { showPixelColorPicker(index) }
                addView(pixelColorControls.last())
            }
        }
        panel.addView(pixelColorRow)

        fireColorRow = row().apply {
            addView(label(getString(R.string.wallpaper_pixel_colors)))
            listOf("BG", "EMBER", "FLAME", "TIP").forEachIndexed { index, name ->
                fireColorControls += compactControl(name) { showFireColorPicker(index) }
                addView(fireColorControls.last())
            }
        }
        panel.addView(fireColorRow)

        val tuning = row()
        heightLabel = label(when (scene) {
            "black hole" -> getString(R.string.editor_retuiwallpaperactivity_tilt_aceae)
            else -> getString(R.string.editor_retuiwallpaperactivity_height_6ea6c)
        })
        tuning.addView(heightLabel)
        tuning.addView(compactControl("−") { adjustHeight(-0.05f) })
        tuning.addView(compactControl("+") { adjustHeight(0.05f) })
        zoomLabel = label(getString(R.string.editor_retuiwallpaperactivity_zoom_c6653))
        zoomMinus = compactControl("−") { adjustScale(-0.1f) }
        zoomPlus = compactControl("+") { adjustScale(0.1f) }
        tuning.addView(zoomLabel)
        tuning.addView(zoomMinus)
        tuning.addView(zoomPlus)
        panel.addView(tuning)
        tuningControls.add(tuning)

        val shape = row()
        boundsLabel = label(when (scene) {
            "black hole" -> getString(R.string.editor_retuiwallpaperactivity_radius_69ea4)
            else -> getString(R.string.editor_retuiwallpaperactivity_bounds_d399f)
        })
        shape.addView(boundsLabel)
        shape.addView(compactControl("−") { adjustWidth(-0.1f) })
        shape.addView(compactControl("+") { adjustWidth(0.1f) })
        densityLabel = label(when (scene) {
            "black hole" -> getString(R.string.editor_retuiwallpaperactivity_dust_1717e)
            else -> getString(R.string.editor_retuiwallpaperactivity_petals_5dc16)
        })
        shape.addView(densityLabel)
        shape.addView(compactControl("−") { adjustDensity(-1) })
        shape.addView(compactControl("+") { adjustDensity(1) })
        panel.addView(shape)
        tuningControls.add(shape)

        val regrow = row()
        regrowButton = compactControl(getString(R.string.editor_retuiwallpaperactivity_regenerate_e63ad)) {
            when (val current = preview) {
                is BlackHoleView -> current.regenerate()
                is TopoView -> current.regenerate()
                is PixelDreamView -> current.regenerate()
                is AstroChartView -> { current.reseed(); replacePaletteSpinner() }
                is MatrixRainView -> { current.nextCharSet(); updateSceneControls() }
                is CircuitView -> current.regenerate()
                is BlossomsView -> current.regenerate()
                is BzView -> current.regenerate()
                is CrownShynessView -> current.regenerate()
                is StormView -> current.regenerate()
                is HorizonView -> current.regenerate()
            }
        }
        regrow.addView(regrowButton)
        regrowRow = regrow
        panel.addView(regrow)
        tuningControls.add(regrow)

        nagomiControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@RetuiWallpaperActivity).apply {
                text = getString(R.string.nagomi_credit)
                setTextColor(Color.WHITE)
                textSize = 13f
                setPadding(dp(4), dp(6), dp(4), dp(6))
            })
            addView(row().apply {
                addView(compactControl(getString(R.string.nagomi_choose_image)) {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "image/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }, 3077)
                })
                addView(compactControl(getString(R.string.nagomi_reset_image)) {
                    imageRevision++
                    imageLoading = false
                    nagomiBackground = null
                    (preview as? NagomiView)?.pondBackground = null
                })
            })
            addView(row().apply {
                addView(compactControl(getString(R.string.nagomi_github)) { openNagomiLink("https://github.com/msk1039/nagomi") })
                addView(compactControl(getString(R.string.nagomi_demo)) { openNagomiLink("https://nagomi-blue.vercel.app/") })
                addView(compactControl(getString(R.string.nagomi_license_label)) { showNagomiLicense() })
            })
            addView(TextView(this@RetuiWallpaperActivity).apply {
                text = getString(R.string.nagomi_description)
                setTextColor(Color.WHITE)
                textSize = 12f
                setPadding(dp(4), dp(6), dp(4), dp(6))
            })
            addView(compactControl(getString(R.string.nagomi_notification_access)) {
                startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(46)) })
        }
        panel.addView(nagomiControls)
        grassCredit = TextView(this).apply {
            text = getString(R.string.wallpaper_touch_grass_credit)
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(4), dp(6), dp(4), dp(6))
            visibility = View.GONE
        }
        panel.addView(grassCredit)

        photoControls = row().apply {
            addView(compactControl(getString(R.string.wallpaper_photo_choose)) {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "image/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }, PHOTO_REQUEST)
            })
            ripplesButton = compactControl("") {
                (preview as? PhotoDitherView)?.let { it.ripples = !it.ripples }
                updateSceneControls()
            }
            addView(ripplesButton)
        }
        panel.addView(photoControls)

        shoreControls = row()
        panel.addView(shoreControls)
        inkControls = row()
        panel.addView(inkControls)

        val apply = row()
        applyButton = compactControl(getString(R.string.editor_retuiwallpaperactivity_use_on_phone_d908b)) { useOnPhone() }
        apply.addView(applyButton)
        apply.addView(compactControl(getString(R.string.wallpaper_browse_downloads)) { openWallpaperDownloads() })
        panel.addView(apply)
        panelParams = FrameLayout.LayoutParams(-1, dp(318), Gravity.TOP).apply {
            leftMargin = dp(8); topMargin = dp(8); rightMargin = dp(8)
        }
        root.addView(panel, panelParams)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            panelParams.topMargin = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            ).top + dp(8)
            panel.layoutParams = panelParams
            insets
        }
        ViewCompat.requestApplyInsets(root)
        updateSceneControls()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (::sceneSpinner.isInitialized) {
            val scenes = availableScenes()
            val replacement = spinner(scenes, scenes.indexOf(scene).coerceAtLeast(0), ::switchScene)
            (sceneSpinner.parent as ViewGroup).let { parent ->
                val index = parent.indexOfChild(sceneSpinner)
                parent.removeView(sceneSpinner); sceneSpinner = replacement; parent.addView(replacement, index)
            }
            if (!previewAvailable && WallpaperLibrary.available(this, scene)) {
                replacePreview()
                replacePaletteSpinner()
                updateSceneControls()
            }
        }
        (preview as? NagomiView)?.setResumed(true)
    }

    private fun availableScenes(): List<String> = (listOf("solid", BlossomsView.SCENE, "black hole", PhotoDitherView.SCENE, RipplesView.SCENE, DoomFireView.SCENE, ShorelineView.SCENE) +
        WallpaperPackStore.SCENES.values.filter { WallpaperLibrary.available(this, it) } + scene).distinct()

    private fun openWallpaperDownloads() {
        startActivity(Intent(this, WallpaperGalleryActivity::class.java).putExtra("preview_scene", scene))
    }

    override fun onPause() {
        resumed = false
        (preview as? NagomiView)?.setResumed(false)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("preview_scene", scene)
        outState.putString("nagomi_background", nagomiBackground?.path)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Legacy activity result used by this activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == APPLY_REQUEST) { finishApply(resultCode); return }
        if (requestCode == NAGOMI_APPLY_REQUEST) { finishApply(resultCode, NagomiWallpaperService::class.java.name); return }
        if (requestCode == PHOTO_REQUEST && resultCode == RESULT_OK) { importPhoto(data?.data ?: return); return }
        if (requestCode != 3077 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val revision = ++imageRevision
        imageLoading = true
        Toast.makeText(this, R.string.nagomi_image_loading, Toast.LENGTH_SHORT).show()
        Thread({
            val result = runCatching { NagomiBackground.import(applicationContext, uri) }
            runOnUiThread {
                if (isDestroyed || revision != imageRevision) {
                    result.getOrNull()?.delete()
                    return@runOnUiThread
                }
                imageLoading = false
                result.onSuccess { file ->
                    nagomiBackground = file
                    (preview as? NagomiView)?.pondBackground = file
                }.onFailure {
                    Toast.makeText(this, R.string.nagomi_image_failed, Toast.LENGTH_LONG).show()
                }
            }
        }, "Nagomi image import").start()
    }

    /** Copies the picked photo privately (bounded, rotated upright) and previews it; Use on phone saves it. */
    private fun importPhoto(uri: Uri) {
        val revision = ++imageRevision
        imageLoading = true
        Thread({
            val result = runCatching { NagomiBackground.import(applicationContext, uri) }
            runOnUiThread {
                if (isDestroyed || revision != imageRevision) { result.getOrNull()?.delete(); return@runOnUiThread }
                imageLoading = false
                result.onSuccess { file ->
                    pickedPhoto?.delete()
                    pickedPhoto = file
                    (preview as? PhotoDitherView)?.photo = file
                }.onFailure { Toast.makeText(this, R.string.nagomi_image_failed, Toast.LENGTH_LONG).show() }
            }
        }, "Dither photo import").start()
    }

    private fun openNagomiLink(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.nagomi_link_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showNagomiLicense() {
        val parser = resources.getXml(R.xml.nagomi_license)
        val text = StringBuilder()
        try {
            while (parser.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == org.xmlpull.v1.XmlPullParser.TEXT) text.append(parser.text)
                parser.next()
            }
        } finally { parser.close() }
        val scroll = android.widget.ScrollView(this).apply {
            addView(TextView(this@RetuiWallpaperActivity).apply {
                this.text = text.toString().trim()
                setTextColor(Color.WHITE)
                textSize = 13f
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setTextIsSelectable(true)
            })
        }
        TuixtDialog.showContent(this, getString(R.string.nagomi_credit), scroll,
            getString(android.R.string.ok), getString(android.R.string.cancel), ConfirmAction { }, heightFraction = 0.75f)
    }

    private fun move(dx: Float, dy: Float) {
        when (val current = preview) {
            is PhotoDitherView -> current.offset += dy / 16f * PhotoDitherView.OFFSET_STEP
            is ShorelineView -> { current.offsetX += dx / 16f * ShorelineView.OFFSET_STEP; current.offsetY += dy / 16f * ShorelineView.OFFSET_STEP }
            is BlackHoleView -> { current.offsetX += dx; current.offsetY += dy }
        }
    }

    private fun save() {
        check(WallpaperLibrary.available(this, scene)) { "Download the selected wallpaper before applying it" }
        if (scene == NagomiView.SCENE) NagomiBackground.apply(this, nagomiBackground)
        // Staged, not applied: Android's apply page previews these, and they only replace the running wallpaper's
        // settings once the user applies there (see onActivityResult). Nagomi too: committing its scene early turned
        // a running Re:TUI wallpaper into the fallback scene, even when the apply page was cancelled.
        val target: Context = RetuiWallpaperSettings.beginPending(this)
        PhotoDitherView.pending(this).delete()
        if (scene == PhotoDitherView.SCENE) pickedPhoto?.let { picked ->
            val staged = AtomicFile(PhotoDitherView.pending(this))
            val output = staged.startWrite()
            try { picked.inputStream().use { it.copyTo(output) }; staged.finishWrite(output) } catch (e: Exception) { staged.failWrite(output); throw e }
        }
        RetuiWallpaperSettings.saveScene(target, scene)
        when (val current = preview) {
            is BlackHoleView -> {
                RetuiWallpaperSettings.save(target, current.offsetX, current.offsetY, current.sceneScale,
                    current.diskTilt, current.diskWidth,
                    current.particleDensity
                )
                RetuiWallpaperSettings.saveBlackHolePalette(target, current.paletteName)
                RetuiWallpaperSettings.saveBlackHoleSeed(target, current.seed)
            }
            is TopoView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveTopoSeed(target, current.seed)
            }
            is PixelDreamView -> RetuiWallpaperSettings.savePixelDream(target, current.paletteName, current.currentSeed(),
                current.color(0), current.color(1), current.color(2), current.color(3),
                current.color(4), current.color(5)
            )
            is SolidColorView -> RetuiWallpaperSettings.saveSolidColor(target, hex(current.color))
            is CloudsView -> RetuiWallpaperSettings.saveCloudScene(target, current.sceneNumber)
            is AstroChartView -> {
                RetuiWallpaperSettings.saveAstroSeed(target, current.seed, current.color == WorldInks.MONO)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
            }
            is BzView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveSceneSeed(target, scene, current.seed)
            }
            is CrownShynessView -> {
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveSceneSeed(target, scene, current.seed)
            }
            is StormView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveSceneSeed(target, scene, current.seed)
            }
            is HorizonView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveSceneSeed(target, scene, current.seed)
            }
            is MatrixRainView -> RetuiWallpaperSettings.saveMatrix(target, current.styleName, current.charSet.name)
            is PhotoDitherView -> RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look.id, current.ripples, current.offset)
            is RipplesView -> RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.style)
            is TouchGrassView -> RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
            is NumeralView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
            }
            is IronFilingsView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
            }
            is NightSkyView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
            }
            is FluidView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
            }
            is CircuitView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveCircuitSeed(target, current.seed)
            }
            is BlossomsView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.look)
                RetuiWallpaperSettings.saveInkColor(target, scene, current.color)
                RetuiWallpaperSettings.saveBlossomsSeed(target, current.seed)
            }
            is DoomFireView -> {
                RetuiWallpaperSettings.savePixelWallpaper(target, scene, current.styleName)
                RetuiWallpaperSettings.saveDoomFireColors(target, current.customColors())
            }
            is ShorelineView -> RetuiWallpaperSettings.saveShoreline(target, current.look.id, current.offsetX, current.offsetY, current.mode, current.customText)
        }
    }

    /** Android reported back from its apply page: keep the staged choices only if the wallpaper was applied. */
    private fun finishApply(resultCode: Int, service: String = RetuiWallpaperService::class.java.name) {
        val ours = (WallpaperManager.getInstance(this).wallpaperInfo?.component?.className == service)
        // Some systems return no result when applying, so becoming the live wallpaper also counts as applied.
        val applied = resultCode == RESULT_OK || (ours && !wasOursBeforeApply)
        android.util.Log.i("TUI-Wallpaper", "apply page result=$resultCode applied=$applied")
        if (applied) {
            RetuiWallpaperService.applyStaged(this)
            pickedPhoto = null
        } else {
            RetuiWallpaperSettings.discardPending(this)
            PhotoDitherView.pending(this).delete()
        }
    }

    private fun createPreview(name: String): android.view.View {
        previewAvailable = WallpaperLibrary.available(this, name)
        if (!previewAvailable) return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(128), dp(24), dp(24))
            setBackgroundColor(Color.rgb(16, 18, 24))
            addView(TextView(this@RetuiWallpaperActivity).apply {
                setText(R.string.wallpaper_optional_restore_description)
                setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
            })
            addView(control(getString(R.string.wallpaper_restore_download)) { openWallpaperDownloads() }.apply {
                minHeight = dp(48)
            })
        }
        return when (name) {
            "black hole" -> BlackHoleView(this).apply { loadPosition() }
            TopoView.SCENE -> TopoView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            PixelDreamView.SCENE -> PixelDreamView(this).apply { loadPosition(); setOnTouchListener { _, event -> acceptTouch(event) } }
            "solid" -> SolidColorView(this)
            CloudsView.SCENE -> CloudsView(this)
            AstroChartView.SCENE -> AstroChartView(this)
            MatrixRainView.SCENE -> MatrixRainView(this)
            PhotoDitherView.SCENE -> PhotoDitherView(this).apply { pickedPhoto?.let { photo = it } }
            RipplesView.SCENE -> RipplesView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            // The preview takes touches too, so the grass can be tried before applying it.
            TouchGrassView.SCENE -> TouchGrassView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            NumeralView.SCENE -> NumeralView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            IronFilingsView.SCENE -> IronFilingsView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            NightSkyView.SCENE -> NightSkyView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            CircuitView.SCENE -> CircuitView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            FluidView.SCENE -> FluidView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            BzView.SCENE -> BzView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            CrownShynessView.SCENE -> CrownShynessView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            StormView.SCENE -> StormView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            HorizonView.SCENE -> HorizonView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
            DoomFireView.SCENE -> DoomFireView(this)
            ShorelineView.SCENE -> ShorelineView(this)
            NagomiView.SCENE -> NagomiView(this).apply {
                pondBackground = nagomiBackground
                setResumed(resumed)
            }
            else -> BlossomsView(this).apply { setOnTouchListener { _, event -> handleTouch(event); true } }
        }.also { view ->
            if (AppearanceSettings.crtFilter() && view !is NagomiView) {
                view.foreground = CrtOverlayDrawable(this).apply {
                    setAccentColor(LauncherSettings.getColor(Theme.output_text_color))
                }
            }
        }
    }

    private fun replacePreview() {
        root.removeView(preview)
        preview = createPreview(scene)
        root.addView(preview, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun switchScene(name: String) {
        if (name == scene) return
        scene = name
        replacePreview()
        densityLabel.text = when (scene) {
            "black hole" -> getString(R.string.editor_retuiwallpaperactivity_dust_1717e)
            else -> getString(R.string.editor_retuiwallpaperactivity_petals_5dc16)
        }
        heightLabel.text = when (scene) {
            "black hole" -> getString(R.string.editor_retuiwallpaperactivity_tilt_aceae)
            else -> getString(R.string.editor_retuiwallpaperactivity_height_6ea6c)
        }
        boundsLabel.text = when (scene) {
            "black hole" -> getString(R.string.editor_retuiwallpaperactivity_radius_69ea4)
            else -> getString(R.string.editor_retuiwallpaperactivity_bounds_d399f)
        }
        val replacement = paletteSpinner()
        (colorSpinner.parent as ViewGroup).let { parent ->
            val index = parent.indexOfChild(colorSpinner)
            parent.removeView(colorSpinner)
            colorSpinner = replacement
            parent.addView(colorSpinner, index)
        }
        updateSceneControls()
    }

    private fun paletteSpinner(): Spinner = when (val current = preview) {
        is NagomiView -> spinner(listOf("Nagomi"), 0) { }
        // The worlds; monochrome and the other inks are in the colour row.
        is AstroChartView -> AstroWorld.PALETTES.map { it.name }.let { names ->
            spinner(names, names.indexOf(current.worldName).coerceAtLeast(0)) { current.showWorld(names.indexOf(it)) }
        }
        // Pixel wallpapers: the palette the picture is dithered to (fire also keeps its classic colours).
        is DoomFireView -> spinner(DoomFireView.LOOKS, DoomFireView.LOOKS.indexOf(current.styleName).coerceAtLeast(0)) {
            current.styleName = it
            updateSceneControls()
        }
        is PhotoDitherView -> PixelLook.entries.map { it.id }.let { names -> spinner(names, names.indexOf(current.look.id)) { current.look = PixelLook.of(it) } }
        is ShorelineView -> PixelLook.entries.map { it.id }.let { names -> spinner(names, names.indexOf(current.look.id)) { current.look = PixelLook.of(it) } }
        is RipplesView -> spinner(RipplesView.STYLES, RipplesView.STYLES.indexOf(current.style).coerceAtLeast(0)) { current.style = it }
        is TouchGrassView -> spinner(TouchGrassView.LOOKS, TouchGrassView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is NumeralView -> spinner(NumeralView.LOOKS, NumeralView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is IronFilingsView -> spinner(IronFilingsView.LOOKS, IronFilingsView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is NightSkyView -> spinner(NightSkyView.LOOKS, NightSkyView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is CircuitView -> spinner(CircuitView.LOOKS, CircuitView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is BlossomsView -> spinner(BlossomsView.LOOKS, BlossomsView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is FluidView -> spinner(FluidView.LOOKS, FluidView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is MatrixRainView -> spinner(MatrixRainView.STYLE_NAMES, MatrixRainView.STYLE_NAMES.indexOf(current.styleName).coerceAtLeast(0), current::setStyle)
        is CloudsView -> CloudsView.sceneNames(this).let { names ->
            spinner(names, current.sceneNumber - 1) { current.setScene(names.indexOf(it) + 1) }
        }
        is BlackHoleView -> spinner(BlackHoleView.PALETTE_NAMES, BlackHoleView.PALETTE_NAMES.indexOf(current.paletteName).coerceAtLeast(0), current::setPalette)
        is TopoView -> spinner(TopoView.LOOKS, TopoView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is BzView -> spinner(BzView.LOOKS, BzView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is CrownShynessView -> spinner(listOf("aerial"), 0) { }
        is StormView -> spinner(StormView.LOOKS, StormView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is HorizonView -> spinner(HorizonView.LOOKS, HorizonView.LOOKS.indexOf(current.look).coerceAtLeast(0)) { current.look = it }
        is PixelDreamView -> spinner(PixelDreamThemes.names, PixelDreamThemes.indexOf(current.paletteName)) {
            val id = PixelDreamThemes.idAt(PixelDreamThemes.names.indexOf(it))
            if (id != PixelDreamView.CUSTOM) {
                current.setPalette(id)
                updateSceneControls()
            }
        }
        is SolidColorView -> {
            val currentHex = hex(current.color)
            val themeColors = RetuiWallpaperSettings.themeColors()
                .map { hex(Color.parseColor(it) or Color.BLACK) }
                .distinct()
            val colors = listOf("PICK…", currentHex) + themeColors.filterNot { it == currentHex }
            solidColorSpinner(colors, 1) { value ->
                if (value == "PICK…") showSolidColorPicker(current) else current.color = Color.parseColor(value) or Color.BLACK
            }
        }
        else -> spinner(listOf(scene), 0) { }
    }

    private fun updateSceneControls() {
        val available = WallpaperLibrary.available(this, scene)
        applyButton.isEnabled = available
        val clouds = scene == CloudsView.SCENE
        val nagomi = scene == NagomiView.SCENE
        val astro = scene == AstroChartView.SCENE
        val matrix = scene == MatrixRainView.SCENE
        val newScene = scene == BzView.SCENE || scene == CrownShynessView.SCENE || scene == StormView.SCENE || scene == HorizonView.SCENE
        val pixelScene = scene == PhotoDitherView.SCENE || scene == RipplesView.SCENE || scene == TouchGrassView.SCENE || scene == DoomFireView.SCENE || scene == ShorelineView.SCENE ||
            scene == NumeralView.SCENE || scene == IronFilingsView.SCENE || scene == NightSkyView.SCENE || scene == CircuitView.SCENE || scene == FluidView.SCENE || scene == BlossomsView.SCENE || scene == TopoView.SCENE || newScene
        photoControls.visibility = if (scene == PhotoDitherView.SCENE) View.VISIBLE else View.GONE
        bindShoreControls(available)
        bindInkControls(available)
        (preview as? PhotoDitherView)?.let {
            ripplesButton.text = getString(if (it.ripples) R.string.wallpaper_photo_ripples_on else R.string.wallpaper_photo_ripples_off)
        }
        nagomiControls.visibility = if (nagomi && available) View.VISIBLE else View.GONE
        grassCredit.visibility = if (scene == TouchGrassView.SCENE) View.VISIBLE else View.GONE
        colorLabel.visibility = if (nagomi || !available) View.GONE else View.VISIBLE
        colorSpinner.visibility = if (nagomi || !available) View.GONE else View.VISIBLE
        colorLabel.text = getString(if (clouds) R.string.wallpaper_clouds_scene_label else if (astro) R.string.wallpaper_astro_world_label else if (matrix) R.string.wallpaper_matrix_style_label else if (pixelScene) R.string.wallpaper_pixel_look_label else R.string.editor_retuiwallpaperactivity_color_34171)
        val visibility = if (!available || scene == "solid" || scene == PixelDreamView.SCENE || clouds || nagomi || astro || matrix || pixelScene) View.GONE else View.VISIBLE
        positionControls.forEach { it.visibility = visibility }
        // The photo moves up and down only: show its ↑ and ↓.
        if (scene == PhotoDitherView.SCENE && available) positionControls.take(2).forEach { it.visibility = View.VISIBLE }
        // The shoreline moves the time (and its waves) every way.
        if (scene == ShorelineView.SCENE && available) positionControls.forEach { it.visibility = View.VISIBLE }
        tuningControls.forEach { it.visibility = visibility }
        if ((astro || matrix || scene == CircuitView.SCENE || scene == BlossomsView.SCENE || scene == TopoView.SCENE || scene == PixelDreamView.SCENE || newScene) && available) regrowRow.visibility = View.VISIBLE  // Astro: a new world; Matrix: the next glyph set
        regrowButton.text = when {
            astro -> getString(R.string.wallpaper_astro_reseed)
            scene == CircuitView.SCENE -> getString(R.string.wallpaper_circuit_new_board)
            scene == BlossomsView.SCENE -> getString(R.string.wallpaper_blossoms_new_branch)
            scene == TopoView.SCENE -> getString(R.string.wallpaper_topo_new_map)
            scene == BzView.SCENE -> getString(R.string.wallpaper_bz_new_dish)
            scene == CrownShynessView.SCENE -> getString(R.string.wallpaper_crown_new_canopy)
            scene == StormView.SCENE -> getString(R.string.wallpaper_storm_new_storm)
            scene == HorizonView.SCENE -> getString(R.string.wallpaper_horizon_new_world)
            matrix -> getString(R.string.wallpaper_matrix_glyphs, (preview as? MatrixRainView)?.charSet?.name ?: "")
            else -> getString(R.string.editor_retuiwallpaperactivity_regenerate_e63ad)
        }
        pixelColorRow.visibility = if (scene == PixelDreamView.SCENE && available) View.VISIBLE else View.GONE
        fireColorRow.visibility = if (scene == DoomFireView.SCENE && available) View.VISIBLE else View.GONE
        val zoomVisibility = View.VISIBLE
        zoomLabel.visibility = zoomVisibility
        zoomMinus.visibility = zoomVisibility
        zoomPlus.visibility = zoomVisibility
        // Nagomi and touch grass carry a credit line, so their panel grows to fit it.
        panelParams.height = if (!available) dp(116) else if (nagomi || scene == TouchGrassView.SCENE) ViewGroup.LayoutParams.WRAP_CONTENT
            else if (scene == PhotoDitherView.SCENE || scene == ShorelineView.SCENE || scene == DoomFireView.SCENE || scene == NumeralView.SCENE || scene == IronFilingsView.SCENE || scene == NightSkyView.SCENE || scene == FluidView.SCENE) dp(166) else if (scene == CircuitView.SCENE || scene == BlossomsView.SCENE || scene == TopoView.SCENE || newScene || astro) dp(216) else dp(if (clouds || pixelScene) 116 else if (matrix) 166 else 268)
        settingsPanel.layoutParams = panelParams
        pixelColorControls.forEachIndexed { index, button ->
            val pixel = preview as? PixelDreamView ?: return@forEachIndexed
            button.setBackgroundColor(pixel.color(index))
            button.setTextColor(if (ColorUtils.calculateLuminance(pixel.color(index)) > 0.5) Color.BLACK else Color.WHITE)
        }
        fireColorControls.forEachIndexed { index, button ->
            val fire = preview as? DoomFireView ?: return@forEachIndexed
            button.setBackgroundColor(fire.color(index))
            button.setTextColor(if (ColorUtils.calculateLuminance(fire.color(index)) > 0.5) Color.BLACK else Color.WHITE)
        }
    }

    /** Numeral and iron filings: the ink, the launcher's theme by default, a preset, or a colour picked by hand. */
    private fun bindInkControls(available: Boolean) {
        inkControls.removeAllViews()
        val target = preview as? InkChoice
        inkControls.visibility = if (target != null && available) View.VISIBLE else View.GONE
        if (target == null) return
        val choice = if (target.color.startsWith("#")) PixelInks.CUSTOM else target.color
        inkControls.addView(label(getString(R.string.wallpaper_ink_color_label)))
        val choices = target.extraChoices + PixelInks.CHOICES
        inkControls.addView(spinner(choices, choices.indexOf(choice).coerceAtLeast(0)) { picked ->
            if (picked == choice) return@spinner
            if (picked == PixelInks.CUSTOM) pickInk(target)
            else { target.color = picked; bindInkControls(true) }
        })
        inkControls.addView(compactControl(getString(R.string.wallpaper_ink_pick_color)) { pickInk(target) })
    }

    private fun pickInk(target: InkChoice) {
        showColorPicker(target.inkColor, getString(R.string.wallpaper_ink_pick_color)) { color ->
            target.color = "#%08X".format(color)
            bindInkControls(true)
        }
    }

    /** Shoreline: what is written on the sand (time, date or your own text) and a button to edit the text. */
    private fun bindShoreControls(available: Boolean) {
        shoreControls.removeAllViews()
        val shore = preview as? ShorelineView
        shoreControls.visibility = if (shore != null && available) View.VISIBLE else View.GONE
        if (shore == null) return
        shoreControls.addView(label(getString(R.string.wallpaper_shore_text_label)))
        shoreControls.addView(spinner(ShorelineView.MODES, ShorelineView.MODES.indexOf(shore.mode)) { mode ->
            if (mode == shore.mode) return@spinner
            shore.mode = mode
            if (mode == ShorelineView.CUSTOM && shore.customText.isBlank()) editShoreText(shore)
        })
        shoreControls.addView(compactControl(getString(R.string.wallpaper_shore_edit_text)) { editShoreText(shore) })
    }

    private fun editShoreText(shore: ShorelineView) {
        TuixtDialog.showInput(this, getString(R.string.wallpaper_shore_text_title),
            shore.customText.ifBlank { getString(R.string.wallpaper_shore_text_hint) },
            getString(android.R.string.ok), getString(android.R.string.cancel)
        ) { value ->
            if (value.isNullOrBlank()) return@showInput
            shore.customText = value.trim()
            shore.mode = ShorelineView.CUSTOM
            bindShoreControls(true)
        }
    }

    private fun addPositionControl(label: String, params: FrameLayout.LayoutParams, action: () -> Unit) {
        control(label, action).also {
            positionControls.add(it)
            root.addView(it, params)
        }
    }

    private fun showSolidColorPicker(solid: SolidColorView) = showColorPicker(
        solid.color,
        getString(R.string.editor_retuiwallpaperactivity_pick_solid_color_04728)
    ) { color ->
        solid.color = color
        replacePaletteSpinner()
    }

    private fun showPixelColorPicker(index: Int) {
        val pixel = preview as? PixelDreamView ?: return
        showColorPicker(pixel.color(index), getString(R.string.wallpaper_pixel_pick_color)) { color ->
            pixel.setCustomColor(index, color)
            replacePaletteSpinner()
            updateSceneControls()
        }
    }

    private fun showFireColorPicker(index: Int) {
        val fire = preview as? DoomFireView ?: return
        showColorPicker(fire.color(index), getString(R.string.wallpaper_fire_pick_color)) { color ->
            fire.setCustomColor(index, color)
            replacePaletteSpinner()
            updateSceneControls()
        }
    }

    private fun replacePaletteSpinner() {
        val replacement = paletteSpinner()
        (colorSpinner.parent as ViewGroup).let { parent ->
            val index = parent.indexOfChild(colorSpinner)
            parent.removeView(colorSpinner)
            colorSpinner = replacement
            parent.addView(colorSpinner, index)
        }
    }

    private fun showColorPicker(initialColor: Int, title: String, onUse: (Int) -> Unit) {
        val content = LayoutInflater.from(this).inflate(R.layout.color_picker_dialog, root, false)
        val preview = content.findViewById<View>(R.id.color_preview)
        val alpha = content.findViewById<SeekBar>(R.id.seek_alpha)
        val hue = content.findViewById<SeekBar>(R.id.seek_hue)
        val saturation = content.findViewById<SeekBar>(R.id.seek_sat)
        val brightness = content.findViewById<SeekBar>(R.id.seek_val)
        val hexPreview = content.findViewById<TextView>(R.id.hex_preview)
        val hexInput = content.findViewById<EditText>(R.id.hex_input)
        styleHeader(this, content.findViewById(R.id.picker_title))
        hexInput.visibility = View.VISIBLE
        hexInput.setText(hex(initialColor))
        hexInput.setSelection(hexInput.length())
        val hsv = FloatArray(3)
        Color.colorToHSV(initialColor, hsv)
        alpha.progress = Color.alpha(initialColor)
        hue.progress = hsv[0].toInt()
        saturation.progress = (hsv[1] * 100).toInt()
        brightness.progress = (hsv[2] * 100).toInt()

        var updatingHexFromSliders = false
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val color = Color.HSVToColor(alpha.progress, floatArrayOf(
                    hue.progress.toFloat(), saturation.progress / 100f, brightness.progress / 100f
                ))
                preview.setBackgroundColor(color)
                hexPreview.text = hex(color)
                if (fromUser) {
                    updatingHexFromSliders = true
                    try {
                        hexInput.setText(hex(color))
                        hexInput.setSelection(hexInput.length())
                        hexInput.error = null
                    } finally {
                        updatingHexFromSliders = false
                    }
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        }
        listOf(alpha, hue, saturation, brightness).forEach { it.setOnSeekBarChangeListener(listener) }
        hexInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                // RGB rounding (and black/gray) must not overwrite the chosen HSV sliders.
                if (updatingHexFromSliders) return
                val color = s?.toString()?.let(RetuiWallpaperSettings::parseColorValue) ?: return
                val newHsv = FloatArray(3)
                Color.colorToHSV(color, newHsv)
                alpha.progress = Color.alpha(color)
                hue.progress = newHsv[0].toInt()
                saturation.progress = (newHsv[1] * 100).toInt()
                brightness.progress = (newHsv[2] * 100).toInt()
                preview.setBackgroundColor(color)
                hexPreview.text = hex(color)
                hexInput.error = null
            }
        })
        listener.onProgressChanged(null, 0, false)

        TuixtDialog.showContent(this, title, content, getString(R.string.editor_retuiwallpaperactivity_use_7dcf4), getString(R.string.editor_retuiwallpaperactivity_cancel_1507c), ConfirmAction {
            RetuiWallpaperSettings.parseColorValue(hexInput.text.toString())?.let(onUse)
                ?: hexInput.setError(getString(R.string.wallpaper_hex_invalid))
        })
    }

    private fun hex(color: Int): String = String.format(Locale.ROOT, "#%08X", color)

    private fun solidColorSpinner(items: List<String>, selected: Int, onSelected: (String) -> Unit) =
        spinner(items, selected, onSelected).apply {
            adapter = object : ArrayAdapter<String>(
                this@RetuiWallpaperActivity,
                android.R.layout.simple_spinner_dropdown_item,
                items
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    decorate(super.getView(position, convertView, parent) as TextView, items[position])

                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                    decorate(super.getDropDownView(position, convertView, parent) as TextView, items[position])

                private fun decorate(text: TextView, value: String): TextView = text.apply {
                    if (value == "PICK…") text.text = getString(R.string.wallpaper_pick_color)
                    val swatch = value.takeUnless { it == "PICK…" }?.let {
                        GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            setColor(Color.parseColor(it))
                            setStroke(dp(1), Color.WHITE)
                            setBounds(0, 0, dp(24), dp(24))
                        }
                    }
                    setCompoundDrawables(swatch, null, null, null)
                    compoundDrawablePadding = dp(8)
                }
            }
            setSelection(selected)
        }

    private fun adjustHeight(delta: Float) = when (val current = preview) {
        is BlackHoleView -> current.diskTilt += delta
        else -> Unit
    }
    private fun adjustWidth(delta: Float) = when (val current = preview) {
        is BlackHoleView -> current.diskWidth += delta
        else -> Unit
    }
    private fun adjustScale(delta: Float) = when (val current = preview) {
        is BlackHoleView -> current.sceneScale += delta
        else -> Unit
    }
    private fun adjustDensity(delta: Int) = when (val current = preview) {
        is BlackHoleView -> current.particleDensity += delta
        else -> Unit
    }

    private fun useOnPhone() {
        if (!WallpaperLibrary.available(this, scene)) { openWallpaperDownloads(); return }
        if (imageLoading) {
            Toast.makeText(this, R.string.nagomi_image_loading, Toast.LENGTH_SHORT).show()
            return
        }
        try { save() } catch (_: Exception) {
            Toast.makeText(this, R.string.nagomi_image_failed, Toast.LENGTH_LONG).show()
            return
        }
        val component = ComponentName(this, if (scene == NagomiView.SCENE) NagomiWallpaperService::class.java else RetuiWallpaperService::class.java)
        wasOursBeforeApply = WallpaperManager.getInstance(this).wallpaperInfo?.component?.className == component.className
        val request = if (scene == NagomiView.SCENE) NAGOMI_APPLY_REQUEST else APPLY_REQUEST
        RetuiWallpaperSettings.markApplyStarted(this)
        // A selected component can have a stopped engine after an update or test run.
        // Let Android bind/apply it instead of assuming wallpaperInfo means it is running.
        try {
            startActivityForResult(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    component
                )
            }, request)
        } catch (_: Exception) {
            startActivityForResult(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER), request)
        }
    }

    private fun control(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.argb(180, 30, 22, 40))
        setOnClickListener { action() }
        minWidth = 0
        minHeight = 0
    }

    private fun compactControl(text: String, action: () -> Unit) = control(text, action).apply {
        textSize = 11f
        layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 10f
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, dp(46), 0.7f)
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(-1, dp(50))
    }

    private fun spinner(items: List<String>, selected: Int, onSelected: (String) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@RetuiWallpaperActivity, android.R.layout.simple_spinner_dropdown_item, items.map {
            when (it) {
                "black hole" -> getString(R.string.wallpaper_black_hole)
                TopoView.SCENE -> getString(R.string.wallpaper_topo_noise)
                BzView.SCENE -> getString(R.string.wallpaper_bz)
                CrownShynessView.SCENE -> getString(R.string.wallpaper_crown_shyness)
                StormView.SCENE -> getString(R.string.wallpaper_storm)
                HorizonView.SCENE -> getString(R.string.wallpaper_horizon)
                PixelDreamView.SCENE -> getString(R.string.wallpaper_pixel_dream)
                CloudsView.SCENE -> getString(R.string.wallpaper_clouds)
                MatrixRainView.SCENE -> getString(R.string.wallpaper_matrix_rain)
                PhotoDitherView.SCENE -> getString(R.string.wallpaper_dither_photo)
                RipplesView.SCENE -> getString(R.string.wallpaper_ripples)
                TouchGrassView.SCENE -> getString(R.string.wallpaper_touch_grass)
                NumeralView.SCENE -> getString(R.string.wallpaper_numeral)
                IronFilingsView.SCENE -> getString(R.string.wallpaper_iron_filings)
                NightSkyView.SCENE -> getString(R.string.wallpaper_night_sky)
                CircuitView.SCENE -> getString(R.string.wallpaper_circuit)
                FluidView.SCENE -> getString(R.string.wallpaper_fluid)
                BlossomsView.SCENE -> getString(R.string.wallpaper_blossoms)
                DoomFireView.SCENE -> getString(R.string.wallpaper_doom_fire)
                ShorelineView.SCENE -> getString(R.string.wallpaper_shoreline)
                NagomiView.SCENE -> getString(R.string.nagomi_title)
                "solid" -> getString(R.string.wallpaper_solid)
                else -> it
            }
        })
        setSelection(selected)
        setBackgroundColor(Color.argb(150, 30, 22, 40))
        layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.3f).apply { marginEnd = dp(4) }
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) = onSelected(items[position])
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun edge(gravity: Int, top: Int = 0, bottom: Int = 0) =
        FrameLayout.LayoutParams(dp(56), dp(56), gravity).apply {
            topMargin = dp(top); bottomMargin = dp(bottom)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
