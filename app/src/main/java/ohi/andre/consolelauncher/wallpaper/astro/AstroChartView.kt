package ohi.andre.consolelauncher.wallpaper.astro

import android.content.Context
import android.os.SystemClock
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import ohi.andre.consolelauncher.wallpaper.pixel.InkChoice
import ohi.andre.consolelauncher.wallpaper.pixel.PixelWallpaperView
import ohi.andre.consolelauncher.wallpaper.pixel.WorldInks
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.random.Random

/**
 * Astro Chart: a planet and a busy station at the centre of the screen, small craft docking and
 * landing, and big industrial ships crossing at different depths. Painted on the shared pixel grid
 * (about 270 chart pixels across a phone) and scaled up with nearest sampling so pixels stay crisp.
 *
 * A new world is prepared on a background thread behind a short boot screen: textures, the nebula,
 * the planet's first shading, every ship sprite at every depth and heading, and a minute of traffic.
 * Any ink but "world" draws a black sky and halftones the frame in that ink ("mono" is black and white).
 */
class AstroChartView(context: Context) : PixelWallpaperView(context, GRID), InkChoice {
    companion object {
        const val SCENE = "astro chart"
        private const val STEP = 1f / 20f
        private const val GRID = 270f
        private const val WARM_UP_STEPS = 60 * 20
        private const val MIN_BOOT_MS = 1600L
        private const val ONLINE_MS = 500L
        private const val BLACK = 0xFF000000.toInt()
        private val preparer = Executors.newSingleThreadExecutor { r -> Thread(r, "astro-chart").apply { isDaemon = true } }

        /** The saved ink; before inks existed, Astro had a monochrome switch, which becomes the "mono" ink. */
        fun savedInk(context: Context) = RetuiWallpaperSettings.inkColor(context, SCENE, inkBeforeInks(RetuiWallpaperSettings.astroMono(context)))

        fun inkBeforeInks(mono: Boolean) = if (mono) WorldInks.MONO else WorldInks.WORLD
    }

    var seed = RetuiWallpaperSettings.astroSeed(context)
        private set
    override var color = savedInk(context)
        set(value) { field = value; invalidate() }
    override val inkColor: Int get() = WorldInks.ink(color, AstroWorld.signature(seed)[0])
    override val extraChoices: List<String> get() = WorldInks.EXTRAS
    val worldName get() = AstroWorld.nameOf(seed)

    private var scene: Scene? = null
    @Volatile private var prepared: Scene? = null
    @Volatile private var stage = 0
    @Volatile private var stageProgress = 0f
    @Volatile private var generation = 0
    private var preparing: Triple<Int, Int, Int>? = null  // seed, grid width, grid height being prepared
    private var bootStarted = 0L
    private var readyAt = 0L
    private var boot: AstroFrame? = null
    private var pending = 0f

    /** One world at one grid size. Built off the main thread; only rendered on it. */
    private class Scene(seed: Int, val gw: Int, val gh: Int, report: (Int, Float) -> Unit) {
        val world: AstroWorld
        val base: IntArray
        val frame = AstroFrame(gw, gh)
        val station: AstroStation
        val traffic: SmallTraffic
        private val fleet: FlybyFleet
        private val flybyRng = Random(seed * 31 + 5)
        val flybys = ArrayList<Flyby>()
        private var nextFlyby = 0f
        var time = 0f
        var frames = 0

        init {
            report(0, 0f); world = AstroWorld(seed, gw, gh)
            report(1, 0f); base = world.background()
            report(2, 0f); world.preparePlanet(WARM_UP_STEPS * STEP)
            report(3, 0f); fleet = FlybyFleet(seed, world.neb[1]) { report(3, it) }
            station = AstroStation(world.px.toInt().toFloat(), world.py.toInt().toFloat())
            report(4, 0f); val hulls = SmallHullSet(seed) { report(4, it) }
            traffic = SmallTraffic(seed, station, world.px, world.py, AstroWorld.PLANET_RADIUS.toFloat(), gw, gh, hulls)
            report(5, 0f)
            for (i in 0 until WARM_UP_STEPS) {  // start with the lanes already busy
                step()
                if (i % 60 == 0) report(5, i / WARM_UP_STEPS.toFloat())
            }
            report(6, 1f)
        }

        fun step() {
            time += STEP
            traffic.step(STEP)
            if (time >= nextFlyby && flybys.size < 6) {
                flybys += Flyby(flybyRng, flybys, gw, gh, station.sy, fleet)
                flybys.sortBy { it.z }  // paint far to near
                nextFlyby = time + 2.5f + flybyRng.nextFloat() * 5.5f
            }
            flybys.forEach { it.step(STEP) }
            flybys.removeAll { it.gone }
        }

        /** Paints the frame; [plain] draws a black sky and white stars, ready to be halftoned in an ink. */
        fun render(plain: Boolean) {
            val f = frame
            if (plain) f.px.fill(BLACK) else System.arraycopy(base, 0, f.px, 0, base.size)
            val t = time
            frames++
            world.drawStars(f, t, plain)
            flybys.forEach { if (it.far) it.draw(f, t, frames) }
            world.drawRings(f, t, front = false)
            world.drawPlanet(f, t)
            world.drawRings(f, t, front = true)
            traffic.ships.forEach { it.drawTrails(f) }
            station.draw(f, t)
            traffic.ships.forEach { it.draw(f, frames) }
            flybys.forEach { if (!it.far) it.draw(f, t, frames) }
        }
    }

    override fun frameDelayMs(): Long = 50L
    override fun onGrid(width: Int, height: Int) { invalidate() }

    /** The ready scene for the current seed and size, or null while one is being prepared (and the boot screen shows). */
    private fun currentScene(now: Long): Scene? {
        if (gw <= 0 || gh <= 0) return null
        scene?.let { if (it.gw == gw && it.gh == gh) return it }
        if (preparing != Triple(seed, gw, gh)) startPreparing(gw, gh, now)
        val done = prepared ?: return null
        // hold the boot screen for a moment so it reads as a boot, then show "system online" briefly
        if (readyAt == 0L) readyAt = max(now, bootStarted + MIN_BOOT_MS)
        if (now < readyAt + ONLINE_MS) return null
        scene = done
        prepared = null
        preparing = null
        pending = 0f
        return done
    }

    private fun startPreparing(gw: Int, gh: Int, now: Long) {
        val job = ++generation
        val worldSeed = seed
        preparing = Triple(worldSeed, gw, gh)
        prepared = null
        stage = 0; stageProgress = 0f
        bootStarted = now; readyAt = 0L
        preparer.execute {
            if (job != generation) return@execute
            val built = Scene(worldSeed, gw, gh) { s, p -> if (job == generation) { stage = s; stageProgress = p } }
            if (job == generation) prepared = built
        }
    }

    /** Fixed simulation steps for real elapsed time; a long gap (hidden, screen off) is not replayed. */
    override fun step(seconds: Float) {
        val s = currentScene(SystemClock.uptimeMillis()) ?: return
        pending += seconds
        var steps = 0
        while (pending >= STEP && steps < 5) { s.step(); pending -= STEP; steps++ }
        if (steps == 5) pending = 0f
    }

    override fun resetClock() { super.resetClock(); pending = 0f }

    private fun dropScene() {
        scene = null
        preparing = null
        invalidate()
    }

    /** Step to the next kind of world: a new planet, nebula, stars and rings. */
    fun reseed() { seed += 1; dropScene() }

    /** Jump to a particular kind of world (rose sea, dune, ...). */
    fun showWorld(index: Int) {
        if (index < 0 || Math.floorMod(seed, AstroWorld.PALETTES.size) == index) return
        seed += Math.floorMod(index - seed, AstroWorld.PALETTES.size)
        dropScene()
    }

    override fun loadSettings() {
        color = savedInk(context)
        val saved = RetuiWallpaperSettings.astroSeed(context)
        if (saved != seed) { seed = saved; dropScene() }
    }

    override fun render() {
        val now = SystemClock.uptimeMillis()
        val s = currentScene(now)
        if (s != null) {
            val plain = color != WorldInks.WORLD
            s.render(plain)
            if (plain) s.frame.monochrome(ink = WorldInks.ink(color, BLACK))
            System.arraycopy(s.frame.px, 0, px, 0, px.size)
            return
        }
        val f = boot?.takeIf { it.w == gw && it.h == gh } ?: AstroFrame(gw, gh).also { boot = it }
        val shownStage = if (prepared != null) AstroBoot.STAGES.size else stage
        AstroBoot.draw(f, (now - bootStarted) / 1000f, shownStage, stageProgress, worldName)
        System.arraycopy(f.px, 0, px, 0, px.size)
    }

    override fun release() {
        super.release()
        generation++  // abandon any world still being prepared
        scene = null; prepared = null; preparing = null; boot = null
    }

    override fun signatureColors(): IntArray =
        if (color == WorldInks.WORLD) AstroWorld.signature(seed)
        else WorldInks.ink(color, BLACK).let { intArrayOf(it, BLACK, AstroPixels.mix(BLACK, it, 0.5f)) }
}
