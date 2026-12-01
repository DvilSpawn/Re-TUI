package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Storm: a made-up weather system seen by an infrared satellite, on the LED panel about 45 cells across.
 *
 * Cloud is domain-warped noise drifting west to east. Each low twists the cloud round its centre (harder near the
 * middle, so the arms spiral in), clears an eye, and may trail a front: a curved band of thick cloud in its own
 * direction. Lows within range circle their shared centre and draw in (the Fujiwhara effect); when they nearly touch
 * the stronger absorbs the weaker. Holding a finger spins up a new low that follows it, and it drifts off and fades
 * once let go. Thickness is glyph density in one ink, or the infrared scale: blue, white, green, yellow, red.
 */
class StormView(context: Context) : PixelWallpaperView(context, (COLS * P).toFloat()), InkChoice {
    companion object {
        const val SCENE = "storm"
        const val CYCLONE = "cyclone"
        const val FRONTS = "fronts"
        val LOOKS = listOf(CYCLONE, FRONTS)
        const val INFRARED = "infrared"
        private const val COLS = 45
        private const val P = 7
        private const val BLACK = 0xFF000000.toInt()
        private val IR = intArrayOf(
            0xFF28447E.toInt(), 0xFF5F8FD0.toInt(), 0xFFA9C8EE.toInt(), 0xFFEEF3FA.toInt(),
            0xFF45B84F.toInt(), 0xFFE9DD3A.toInt(), 0xFFEF8A24.toInt(), 0xFFD42A2A.toInt()
        )
        /**
         * The spin is drawn as two copies of the cloud, half a cycle apart, each spinning for [RENEW] seconds and
         * then starting over unwound, cross-faded so the twist never winds up into noise.
         */
        private const val RENEW = 24f
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: CYCLONE
        set(value) { if (field != value) { field = value; build() }; invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE, INFRARED)
        set(value) { field = value; ink = inkOf(value); invalidate() }
    private var ink = inkOf(color)
    override val inkColor: Int get() = ink
    override val extraChoices: List<String> get() = listOf(INFRARED)
    var seed = RetuiWallpaperSettings.sceneSeed(context, SCENE)
        private set

    private fun inkOf(choice: String) = if (choice == INFRARED) IR[3] else PixelInks.ink(choice)

    private var cw = 0; private var ch = 0
    private var system: StormSystem? = null
    private var t = 0f
    private var fingerX = Float.NaN; private var fingerY = Float.NaN

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: CYCLONE
        color = RetuiWallpaperSettings.inkColor(context, SCENE, INFRARED)
        seed = RetuiWallpaperSettings.sceneSeed(context, SCENE)
        build()
    }

    /** A different storm. */
    fun regenerate() { seed++; build(); invalidate() }

    override fun signatureColors(): IntArray =
        if (color == INFRARED) intArrayOf(BLACK, IR[1], IR[5]) else intArrayOf(BLACK, PixelDither.mix(BLACK, ink, 0.5f), ink)
    override fun frameDelayMs(): Long = 66L

    override fun onGrid(width: Int, height: Int) {
        cw = max(1, gw / P); ch = max(1, gh / P)
        build()
    }

    private fun build() {
        system = if (cw == 0) null else StormSystem(cw, ch, seed, look == FRONTS)
    }

    override fun step(seconds: Float) {
        val dt = min(seconds, 0.1f)
        t += dt
        system?.step(dt, fingerX, fingerY)
    }

    // ---- cloud ----

    private fun fbm(x: Float, y: Float, salt: Int): Float {
        var v = 0f; var a = 0.5f; var f = 1f
        for (o in 0 until 4) { v += a * AstroPixels.noise(x * f, y * f, salt + o * 13); a *= 0.5f; f *= 2.03f }
        return v
    }

    /** Cloud thickness at a cell, with each low's spin [spinTime] seconds along, plus its front and eye. */
    private fun cloud(lows: List<StormSystem.Low>, x: Int, y: Int, spinTime: Float, drift: Float): Float {
        var qx = x.toFloat(); var qy = y.toFloat()
        for (l in lows) {
            val dx = x - l.x; val dy = y - l.y
            val w = exp(-sqrt(dx * dx + dy * dy) / l.radius)
            val ang = l.strength * w * 1.6f + spinTime * 0.25f * w * l.strength
            val ca = cos(ang); val sa = sin(ang)
            qx += (dx * ca - dy * sa) - dx; qy += (dx * sa + dy * ca) - dy
        }
        val wx = qx * 0.09f - drift; val wy = qy * 0.09f
        val warp = fbm(wx + 3, wy - 2, seed) * 2.2f
        return fbm(wx + warp, wy + warp * 0.6f, seed + 20)
    }

    override fun render() {
        px.fill(BLACK)
        val lows = system?.lows ?: return
        val infrared = color == INFRARED
        val wide = look == FRONTS
        val ox = (gw - cw * P) / 2; val oy = (gh - ch * P) / 2
        val drift = (t * 0.35f * 0.09f) % 4096f
        val phaseA = t % RENEW; val phaseB = (t + RENEW / 2) % RENEW
        val wA = 1 - abs(2 * phaseA / RENEW - 1); val wB = 1 - wA
        val norm = 1f / sqrt(wA * wA + wB * wB)
        for (y in 0 until ch) for (x in 0 until cw) {
            var boost = 0f; var eye = 0f
            for (l in lows) {
                val dx = x - l.x; val dy = y - l.y; val d2 = dx * dx + dy * dy
                boost += exp(-sqrt(d2) / l.radius) * 0.25f
                eye = max(eye, exp(-d2 / (2.2f * l.strength)))
                if (l.frontStrength > 0) {
                    val fa = l.frontAngle + t * 0.02f; val cf = cos(fa); val sf = sin(fa)
                    val along = (dx * cf + dy * sf) / l.radius
                    if (along > 0) {
                        val off = (-dx * sf + dy * cf) - l.frontCurve * along * along * l.radius * 0.3f
                        boost += exp(-off * off / (l.frontWidth * (if (wide) 1.4f else 1f))) * exp(-along * 0.5f) * l.frontStrength
                    }
                }
            }
            // Blend the two renewing copies so the mix keeps the cloud's contrast.
            val base = ((cloud(lows, x, y, phaseA, drift) - 0.47f) * wA + (cloud(lows, x, y, phaseB, drift) - 0.47f) * wB) * norm + 0.47f
            val v = (base + boost - eye * 0.9f - 0.42f) * 1.9f
            if (v < 0.08f) continue
            val gx = ox + x * P; val gy = oy + y * P
            if (infrared) {
                val k = min(IR.size - 1, (v * IR.size * 0.95f).toInt())
                LedGlyphs.draw(px, gw, gh, if (k < 1) LedGlyphs.DOT else if (k < 2) LedGlyphs.HOLLOW else if (k < 3) LedGlyphs.RING else LedGlyphs.SOLID, gx, gy, IR[k])
            } else {
                LedGlyphs.draw(px, gw, gh, if (v < 0.25f) LedGlyphs.DOT else if (v < 0.45f) LedGlyphs.HOLLOW else if (v < 0.65f) LedGlyphs.RING else LedGlyphs.SOLID, gx, gy, ink)
            }
        }
    }

    override fun handleTouch(event: MotionEvent) {
        val ox = (gw - cw * P) / 2f; val oy = (gh - ch * P) / 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                fingerX = ((event.x - screenX(0f)) / cell - ox) / P - 0.5f
                fingerY = ((event.y - screenY(0f)) / cell - oy) / P - 0.5f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerX = Float.NaN; fingerY = Float.NaN }
        }
        invalidate()
    }
}

/** Storm's lows without drawing: their drift, the finger's low, and the Fujiwhara dance. See [StormView]. */
class StormSystem(val cw: Int, val ch: Int, seed: Int, fronts: Boolean) {
    companion object {
        const val RANGE = 24f
        const val MAX_LOWS = 5
    }

    class Low(var x: Float, var y: Float, var strength: Float, var radius: Float, val vx: Float, val vy: Float,
              val frontAngle: Float, val frontCurve: Float, val frontStrength: Float, val frontWidth: Float) {
        var fading = false
        var gone = false
    }

    private val rng = Random(seed * 613L + 7)
    val lows = ArrayList<Low>()
    private var held: Low? = null
    private var blocked = false

    private fun newLow(x: Float, y: Float, strength: Float, radius: Float, vx: Float, vy: Float) = Low(
        x, y, strength, radius, vx, vy, rng.nextFloat() * 6.283f, (if (rng.nextBoolean()) -1 else 1) * (0.5f + rng.nextFloat()),
        if (rng.nextFloat() < 0.25f) 0f else 0.2f + rng.nextFloat() * 0.35f, 6 + rng.nextFloat() * 10
    )

    init {
        if (fronts) for (i in 0 until 2) {
            lows += newLow(cw * (0.2f + 0.6f * rng.nextFloat()), ch * (0.2f + 0.3f * i + 0.1f * rng.nextFloat()), 2.2f, 10f,
                0.25f + rng.nextFloat() * 0.2f, (rng.nextFloat() - 0.5f) * 0.15f)
        } else {
            lows += newLow(cw * 0.45f + (rng.nextFloat() - 0.5f) * 8, ch * 0.35f + (rng.nextFloat() - 0.5f) * 10, 3.2f, 14f,
                0.25f + rng.nextFloat() * 0.2f, (rng.nextFloat() - 0.5f) * 0.15f)
        }
    }

    /** Move the lows on by [dt] seconds; a finger at ([fingerX], [fingerY]) (NaN when up) spins up and steers a low. */
    fun step(dt: Float, fingerX: Float, fingerY: Float) {
        for (l in lows) {
            l.x += l.vx * dt; l.y += l.vy * dt
            if (l.x > cw + l.radius) l.x = -l.radius
            if (l.fading) l.strength -= dt * 0.03f
        }
        interact(dt)
        lows.removeAll { it.strength <= 0.2f }
        if (!fingerX.isNaN() && !blocked) {
            val h = held ?: newLow(fingerX, fingerY, 0.5f, 8f, 0.3f, 0f).also { low ->
                lows.firstOrNull { !it.fading }?.takeIf { lows.count { l -> !l.fading } >= MAX_LOWS }?.fading = true
                lows += low; held = low
            }
            h.x += (fingerX - h.x) * 0.2f; h.y += (fingerY - h.y) * 0.2f
            h.strength = min(3f, h.strength + dt * 1.2f)
        } else if (fingerX.isNaN()) {
            blocked = false
            held?.fading = true; held = null
        }
    }

    /** Fujiwhara: nearby lows circle their shared centre and draw in; the stronger moves less, and absorbs the weaker on contact. */
    private fun interact(dt: Float) {
        for (i in lows.indices) for (j in i + 1 until lows.size) {
            val a = lows[i]; val b = lows[j]
            val dx = b.x - a.x; val dy = b.y - a.y; val d = hypot(dx, dy)
            if (d > RANGE || d < 0.01f) continue
            val fall = 1 - d / RANGE; val nx = dx / d; val ny = dy / d
            orbit(a, b, nx, ny, d, fall, 1f, dt)
            orbit(b, a, nx, ny, d, fall, -1f, dt)
        }
        for (i in lows.indices) for (j in i + 1 until lows.size) {
            val a = lows[i]; val b = lows[j]
            if (a.gone || b.gone || hypot(b.x - a.x, b.y - a.y) > 2.5f) continue
            val big = if (a.strength >= b.strength) a else b; val small = if (big === a) b else a
            val w = small.strength / (big.strength + small.strength)
            if (big !== held) { big.x += (small.x - big.x) * w; big.y += (small.y - big.y) * w }
            big.strength = min(4.5f, big.strength + small.strength * 0.6f)
            big.radius = min(18f, hypot(big.radius, small.radius * 0.6f))
            big.fading = big.fading && small.fading
            small.gone = true
            if (small === held) { held = null; blocked = true }
        }
        lows.removeAll { it.gone }
    }

    private fun orbit(p: Low, other: Low, nx: Float, ny: Float, d: Float, fall: Float, sign: Float, dt: Float) {
        if (p === held) return
        val spin = min(3f, 6 * other.strength / d) * fall
        val pull = min(1f, 0.8f * other.strength / d) * fall
        p.x += (-ny * sign * spin + nx * sign * pull) * dt
        p.y += (nx * sign * spin + ny * sign * pull) * dt
    }

}
