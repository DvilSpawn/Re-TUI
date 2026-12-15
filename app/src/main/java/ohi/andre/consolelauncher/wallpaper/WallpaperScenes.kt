package ohi.andre.consolelauncher.wallpaper

import android.content.Context
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.wallpaper.pixel.BlossomsView
import ohi.andre.consolelauncher.wallpaper.pixel.BzView
import ohi.andre.consolelauncher.wallpaper.pixel.CircuitView
import ohi.andre.consolelauncher.wallpaper.pixel.CrownShynessView
import ohi.andre.consolelauncher.wallpaper.pixel.FluidView
import ohi.andre.consolelauncher.wallpaper.pixel.HorizonView
import ohi.andre.consolelauncher.wallpaper.pixel.IronFilingsView
import ohi.andre.consolelauncher.wallpaper.pixel.NightSkyView
import ohi.andre.consolelauncher.wallpaper.pixel.NumeralView
import ohi.andre.consolelauncher.wallpaper.pixel.PixelInks
import ohi.andre.consolelauncher.wallpaper.pixel.StormView
import ohi.andre.consolelauncher.wallpaper.pixel.TopoView
import ohi.andre.consolelauncher.wallpaper.pixel.TouchGrassView
import ohi.andre.consolelauncher.wallpaper.pixel.WorldInks

/**
 * What each scene lets you set, written once. The scenes read their look and ink through here, the full-screen
 * wallpaper screen offers these lists, and the settings page's wall tab shows the same choices inline.
 */
object WallpaperScenes {
    /** First in the scene list: calm behind text, unlike each other, and each shows something the rest don't. */
    val RECOMMENDED = listOf(BlossomsView.SCENE, NightSkyView.SCENE, MatrixRainView.SCENE, TopoView.SCENE,
        CloudsView.SCENE, NumeralView.SCENE)

    /** Every scene: the recommended ones, then the rest from A to Z. */
    val ORDERED: List<String> get() = RECOMMENDED + WallpaperLibrary.SCENES.filter { it !in RECOMMENDED }.sorted()

    private class Options(val values: List<String>, val default: String)

    private val LOOKS = mapOf(
        BlossomsView.SCENE to Options(BlossomsView.LOOKS, BlossomsView.DRIFTING),
        BzView.SCENE to Options(BzView.LOOKS, BzView.CALM),
        CircuitView.SCENE to Options(CircuitView.LOOKS, CircuitView.STILL),
        FluidView.SCENE to Options(FluidView.LOOKS, FluidView.STILL),
        HorizonView.SCENE to Options(HorizonView.LOOKS, HorizonView.DAY),
        IronFilingsView.SCENE to Options(IronFilingsView.LOOKS, IronFilingsView.BLACK),
        NightSkyView.SCENE to Options(NightSkyView.LOOKS, NightSkyView.SLATE),
        NumeralView.SCENE to Options(NumeralView.LOOKS, NumeralView.SERIF),
        StormView.SCENE to Options(StormView.LOOKS, StormView.CYCLONE),
        TopoView.SCENE to Options(TopoView.LOOKS, TopoView.TERRAIN),
        TouchGrassView.SCENE to Options(TouchGrassView.LOOKS, TouchGrassView.MEADOW),
    )

    /** A scene's own inks (offered before theme, the presets and custom) and the one it starts with. */
    private val INKS = mapOf(
        BlossomsView.SCENE to Options(BlossomsView.INKS, BlossomsView.LAVENDER),
        BzView.SCENE to Options(listOf(BzView.CHEMISTRY), BzView.CHEMISTRY),
        CircuitView.SCENE to Options(emptyList(), PixelInks.THEME),
        CrownShynessView.SCENE to Options(listOf(CrownShynessView.FOREST), CrownShynessView.FOREST),
        FluidView.SCENE to Options(listOf(FluidView.RAINBOW), FluidView.RAINBOW),
        HorizonView.SCENE to Options(WorldInks.EXTRAS, WorldInks.WORLD),
        IronFilingsView.SCENE to Options(emptyList(), PixelInks.THEME),
        NightSkyView.SCENE to Options(emptyList(), PixelInks.THEME),
        NumeralView.SCENE to Options(emptyList(), PixelInks.THEME),
        StormView.SCENE to Options(listOf(StormView.INFRARED), StormView.INFRARED),
        TopoView.SCENE to Options(listOf(TopoView.YELLOW), TopoView.YELLOW),
    )

    fun looks(scene: String): List<String>? = LOOKS[scene]?.values

    fun look(context: Context, scene: String): String {
        val looks = LOOKS.getValue(scene)
        return RetuiWallpaperSettings.pixelLook(context, scene)?.takeIf { it in looks.values } ?: looks.default
    }

    fun setLook(context: Context, scene: String, look: String) = RetuiWallpaperSettings.savePixelWallpaper(context, scene, look)

    /** The scene's own inks, offered before theme, the presets and custom. */
    fun inkExtras(scene: String): List<String> = INKS[scene]?.values.orEmpty()

    fun ink(context: Context, scene: String): String =
        RetuiWallpaperSettings.inkColor(context, scene, INKS[scene]?.default ?: PixelInks.THEME)

    fun setInk(context: Context, scene: String, ink: String) = RetuiWallpaperSettings.saveInkColor(context, scene, ink)

    /** The label of the scene's "new …" button, or null when it has none that a stored seed drives. */
    fun regrowLabel(scene: String): Int? = when (scene) {
        BlossomsView.SCENE -> R.string.wallpaper_blossoms_new_branch
        CircuitView.SCENE -> R.string.wallpaper_circuit_new_board
        TopoView.SCENE -> R.string.wallpaper_topo_new_map
        BzView.SCENE -> R.string.wallpaper_bz_new_dish
        CrownShynessView.SCENE -> R.string.wallpaper_crown_new_canopy
        StormView.SCENE -> R.string.wallpaper_storm_new_storm
        HorizonView.SCENE -> R.string.wallpaper_horizon_new_world
        else -> null
    }

    /** A new picture: moves the scene's seed on by [step] (-1 takes it back). */
    fun regrow(context: Context, scene: String, step: Int = 1) {
        when (scene) {
            BlossomsView.SCENE -> RetuiWallpaperSettings.saveBlossomsSeed(context, RetuiWallpaperSettings.blossomsSeed(context) + step)
            CircuitView.SCENE -> RetuiWallpaperSettings.saveCircuitSeed(context, RetuiWallpaperSettings.circuitSeed(context) + step)
            TopoView.SCENE -> RetuiWallpaperSettings.saveTopoSeed(context, RetuiWallpaperSettings.topoSeed(context) + step)
            HorizonView.SCENE -> RetuiWallpaperSettings.saveSceneSeed(context, scene, RetuiWallpaperSettings.sceneSeed(context, scene, 0) + step)
            BzView.SCENE, CrownShynessView.SCENE, StormView.SCENE ->
                RetuiWallpaperSettings.saveSceneSeed(context, scene, RetuiWallpaperSettings.sceneSeed(context, scene) + step)
        }
    }

    /** One setting with a short list of values; [custom] is a value set on the full-screen wallpaper screen instead. */
    class Choice(
        val label: Int,
        val values: List<String>,
        val get: (Context) -> String,
        val set: (Context, String) -> Unit,
        val custom: String? = null
    )

    /** The scene's settings that fit a list of choices, in the order the wall tab shows them. */
    fun choices(context: Context, scene: String): List<Choice> {
        val out = ArrayList<Choice>()
        if (scene in LOOKS) out += Choice(R.string.wallpaper_pixel_look_label, LOOKS.getValue(scene).values,
            { look(it, scene) }, { c, v -> setLook(c, scene, v) })
        if (scene in INKS) out += Choice(R.string.wallpaper_ink_color_label, inkExtras(scene) + PixelInks.CHOICES,
            // A colour picked by hand reads as custom.
            { ink(it, scene).let { v -> if (v.startsWith("#")) PixelInks.CUSTOM else v } }, { c, v -> setInk(c, scene, v) },
            PixelInks.CUSTOM)
        when (scene) {
            MatrixRainView.SCENE -> {
                out += Choice(R.string.wallpaper_matrix_style_label, MatrixRainView.STYLE_NAMES, RetuiWallpaperSettings::matrixStyle,
                    set = { c, v -> RetuiWallpaperSettings.saveMatrix(c, v, RetuiWallpaperSettings.matrixGlyphs(c)) })
                out += Choice(R.string.wallpaper_matrix_glyphs_label, MatrixRainView.CharSet.values().map { it.name.lowercase() },
                    { RetuiWallpaperSettings.matrixGlyphs(it).lowercase() },
                    set = { c, v -> RetuiWallpaperSettings.saveMatrix(c, RetuiWallpaperSettings.matrixStyle(c), v) })
            }
            CloudsView.SCENE -> {
                val names = CloudsView.sceneNames(context)
                out += Choice(R.string.wallpaper_clouds_scene_label, names, { names[RetuiWallpaperSettings.cloudScene(it) - 1] },
                    set = { c, v -> RetuiWallpaperSettings.saveCloudScene(c, names.indexOf(v) + 1) })
            }
        }
        return out
    }
}
