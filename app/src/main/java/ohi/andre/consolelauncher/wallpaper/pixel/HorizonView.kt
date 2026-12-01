package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels.dither
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels.mix
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels.shade
import ohi.andre.consolelauncher.wallpaper.astro.AstroWorld
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Horizon: low orbit over one of Astro Chart's worlds, the planet's edge across the lower quarter of a black sky.
 *
 * A voxel-space renderer: each column steps away from the camera across the world's height map and draws a strip
 * for each height, and whatever is already drawn lower on the screen hides what is behind it. The ground drops away
 * with distance ((z² + x²) / 2R), so the horizon forms where the planet curves out of sight and bends down at the
 * edges; mountains break that line as they come over the rim, then slide down under the viewer. Clouds drift above
 * the ground and a glow of atmosphere sits along the horizon. Dragging sideways banks and steers.
 */
class HorizonView(context: Context) : PixelWallpaperView(context, GRID), InkChoice {
    companion object {
        const val SCENE = "horizon"
        const val DAY = "day"
        const val DUSK = "dusk"
        const val NIGHT = "night"
        val LOOKS = listOf(DAY, DUSK, NIGHT)
        private const val GRID = 270f
        /** Height map size (texels a side); it tiles both ways. Four world units per texel. */
        private const val MAP = 256
        private const val UNITS = 4f
        private const val RELIEF = 38f
        private const val CAMERA = 200f
        private const val RADIUS = 4000f
        private const val SCALE = 640f
        private const val SPEED = 26f
        private const val FOV = 0.42f
        private const val NEAR = 330f
        private const val FAR = 1700f
        private const val CLOUD_HEIGHT = 70f
        private const val BLACK = AstroPixels.OPAQUE
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: DAY
        set(value) { field = value; invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE, WorldInks.WORLD)
        set(value) { field = value; invalidate() }
    override val inkColor: Int get() = WorldInks.ink(color, palette.day)
    override val extraChoices: List<String> get() = WorldInks.EXTRAS
    var seed = RetuiWallpaperSettings.sceneSeed(context, SCENE, 0)
        private set
    val worldName: String get() = palette.name

    private var palette = AstroWorld.PALETTES[Math.floorMod(seed, AstroWorld.PALETTES.size)]
    private val heights = FloatArray(MAP * MAP)
    private val clouds = FloatArray(MAP * MAP)
    private var cityDensity = 0
    private var builtSeed = Int.MIN_VALUE
    private var t = 0f
    private var camU = 0f; private var camV = 0f
    private var heading = 0f; private var bank = 0f
    private var downX = Float.NaN; private var fingerX = Float.NaN
    private var top = IntArray(0); private var cloudTop = IntArray(0)

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: DAY
        color = RetuiWallpaperSettings.inkColor(context, SCENE, WorldInks.WORLD)
        seed = RetuiWallpaperSettings.sceneSeed(context, SCENE, 0)
        build()
    }

    /** The next world. */
    fun regenerate() { seed++; build(); invalidate() }

    override fun signatureColors(): IntArray = intArrayOf(BLACK, palette.land[1], palette.day)
    override fun frameDelayMs(): Long = 66L

    override fun onGrid(width: Int, height: Int) {
        top = IntArray(gw); cloudTop = IntArray(gw)
        build()
    }

    private fun build() {
        if (builtSeed == seed) return
        builtSeed = seed
        palette = AstroWorld.PALETTES[Math.floorMod(seed, AstroWorld.PALETTES.size)]
        val shift = 0.52f - palette.sea
        val salt = (seed and 0xff) * 13
        for (v in 0 until MAP) for (u in 0 until MAP) {
            heights[v * MAP + u] = (AstroPixels.fbm(u / 16f, v / 16f, 77 + salt, MAP / 16, 5, MAP / 16) + shift + 0.04f).coerceIn(0f, 1f)
            clouds[v * MAP + u] = AstroPixels.fbm(u / 16f, v / 8f, 91 + salt, MAP / 16, 3, MAP / 8)
        }
        cityDensity = (70 * max(0.35f, 1 - (0.52f - palette.sea) * 3.5f)).toInt()
    }

    /** Height at a world position, smoothed between texels so near ground does not turn to blocks. */
    private fun height(u: Float, v: Float): Float {
        val su = u / UNITS; val sv = v / UNITS
        val iu = floor(su).toInt(); val iv = floor(sv).toInt()
        val fu = su - iu; val fv = sv - iv
        val u0 = Math.floorMod(iu, MAP); val u1 = Math.floorMod(iu + 1, MAP)
        val v0 = Math.floorMod(iv, MAP) * MAP; val v1 = Math.floorMod(iv + 1, MAP) * MAP
        return (heights[v0 + u0] * (1 - fu) + heights[v0 + u1] * fu) * (1 - fv) + (heights[v1 + u0] * (1 - fu) + heights[v1 + u1] * fu) * fv
    }

    override fun step(seconds: Float) {
        val dt = min(seconds, 0.1f)
        t += dt
        if (t > 10_000f) t -= 10_000f
        val target = if (fingerX.isNaN()) 0f else ((fingerX - downX) / max(1, width) * 3).coerceIn(-1f, 1f)
        bank += (target - bank) * min(1f, dt * 3)
        heading += bank * dt * 0.35f
        // The map repeats every MAP * UNITS, so the camera can wrap without a seam (and floats stay precise).
        val period = MAP * UNITS
        camU = (camU + cos(heading) * SPEED * dt) % period
        camV = (camV + sin(heading) * SPEED * dt) % period
    }

    override fun render() {
        px.fill(BLACK)
        if (gw == 0 || top.size != gw) return
        val p = palette
        val night = look == NIGHT; val dusk = look == DUSK
        val base = if (night) -0.35f else if (dusk) 0.12f else 0.5f
        val haze = if (night) p.night else if (dusk) mix(p.dusk, p.day, 0.4f) else p.day
        val cloudLit = if (night) shade(p.cloud, 0.25f) else if (dusk) mix(p.cloud, p.dusk, 0.4f) else p.cloud
        val glow = mix(p.night, p.day, if (night) 0.15f else if (dusk) 0.5f else 0.9f)
        // The horizon sits three quarters of the way down whatever the screen's shape.
        val pitch = gh * 0.75f - SCALE * sqrt(2 * CAMERA / RADIUS)
        val ch = cos(heading); val sh = sin(heading); val tilt = bank * 28
        val cloudShift = t * 2.2f
        top.fill(gh); cloudTop.fill(gh)
        val half = gw / 2f
        for (x in 0 until gw) {
            val lateral = (x - half) / half * FOV
            val roll = tilt * (x - half) / half
            var z = NEAR; var dz = 1.6f
            while (z < FAR) {
                val lx = lateral * z
                val u = camU + ch * z - sh * lx; val v = camV + sh * z + ch * lx
                val drop = (z * z + lx * lx) / (2 * RADIUS)
                val h = height(u, v)
                val water = h < p.sea
                val lift = if (water) 0f else (h - p.sea) * RELIEF
                val y = floor(pitch + roll + (CAMERA - lift + drop) / z * SCALE).toInt()
                if (y < top[x]) {
                    val slope = (h - height(u + 4, v - 2)) * 16
                    val tones = if (water) p.ocean else if (h > 0.8f) AstroWorld.ICE else if (h < 0.66f) p.land else p.high
                    val fog = min(0.8f, (z / FAR).pow(1.6f) * 1.2f)
                    val city = if (night && !water) {
                        val k = (floor(u).toInt() * 73856093 xor floor(v).toInt() * 19349663) and 1023
                        if (k < cityDensity && sin(t * 1.5f + k) > -0.7f) p.city[k % 3] else 0
                    } else 0
                    for (yy in max(0, y) until min(top[x], gh)) {
                        val lv = base + (if (water) 0f else slope) + (dither(x, yy) - 0.5f) * 0.28f
                        var c = tones[if (lv > 0.55f) 0 else if (lv > 0.2f) 1 else if (lv > -0.08f) 2 else 3]
                        if (water && h > p.sea - 0.03f && lv > -0.08f) c = mix(c, p.shallow, 0.35f)
                        if (lv > -0.12f && lv < 0.08f) c = mix(c, p.dusk, 0.38f)
                        if (city != 0 && (yy + x) and 1 == 1) c = city
                        px[yy * gw + x] = if (fog > 0.02f) mix(c, haze, fog) else c
                    }
                    top[x] = max(0, y)
                }
                // The cloud sheet, above the ground, with its own front-to-back cover.
                val cy = floor(pitch + roll + (CAMERA - CLOUD_HEIGHT + drop) / z * SCALE).toInt()
                if (cy < cloudTop[x]) {
                    val cl = clouds[Math.floorMod(floor(v / UNITS).toInt(), MAP) * MAP + Math.floorMod(floor((u - cloudShift) / UNITS).toInt(), MAP)]
                    if (cl > 0.6f) {
                        val a = (if (cl > 0.68f) 0.75f else 0.4f) * (1 - min(0.6f, (z / FAR) * (z / FAR)))
                        for (yy in max(0, cy) until min(cloudTop[x], gh)) {
                            if (yy >= top[x] - 1 && a > dither(x, yy) * 0.9f) px[yy * gw + x] = mix(px[yy * gw + x], cloudLit, a)
                        }
                    }
                    cloudTop[x] = max(0, cy)
                }
                z += dz; dz *= 1.012f
            }
            // The atmosphere's glow along the planet's edge.
            val edge = top[x]
            for (k in 1..16) {
                val yy = edge - k
                if (yy < 0) break
                val fall = (1 - k / 16f).pow(1.5f)
                if (fall * (if (night) 0.6f else 1f) > dither(x, yy)) px[yy * gw + x] = mix(px[yy * gw + x], glow, 0.75f * fall)
            }
        }
        WorldInks.apply(px, gw, gh, color)
    }

    override fun handleTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; fingerX = event.x }
            MotionEvent.ACTION_MOVE -> fingerX = event.x
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerX = Float.NaN; downX = Float.NaN }
        }
    }
}
