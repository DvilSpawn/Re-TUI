package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import ohi.andre.consolelauncher.wallpaper.WallpaperScenes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Blossoms: one branch at night, reaching in from the top-left and heavy with blossom, grown from a seed. Petals fall
 * in three layers: far one-pixel specks like slow snow, small petals that drift on the wind, and a few close ones that
 * tumble. Now and then a petal lets go of a flower. A swipe blows the petals along; brushing the branch shakes flowers
 * and knocks petals loose. The "still" look has no falling petals until touched.
 */
class BlossomsView(context: Context) : PixelWallpaperView(context, 140f), InkChoice, LookChoice {
    companion object {
        const val SCENE = "blossoms"
        const val STILL = "still"
        const val DRIFTING = "drifting"
        const val FLURRY = "flurry"
        val LOOKS = listOf(STILL, DRIFTING, FLURRY)
        const val LAVENDER = "lavender"
        private val OWN_INKS = linkedMapOf(LAVENDER to 0xFFB2A4F6.toInt(), "sakura" to 0xFFFFA8C8.toInt(), "white plum" to 0xFFECE8F6.toInt())
        /** Its own inks, offered before the shared ones. */
        val INKS: List<String> = OWN_INKS.keys.toList()
        private const val GOLD = 0xFFE2B648.toInt()
        private const val GOLD_DIM = 0xFF967028.toInt()
        private const val SKY_TOP = 0xFF1A1126.toInt()
        private const val SKY_BOTTOM = 0xFF06040A.toInt()
        private const val BARK = 0xFF281E3A.toInt()
        private const val BARK_LIGHT = 0xFF4A3C64.toInt()
        private const val TAU = (PI * 2).toFloat()
        private const val MAX_PETALS = 900
    }

    override var look: String = WallpaperScenes.look(context, SCENE)
        set(value) { field = value; refill(); wake(); invalidate() }
    override var color: String = WallpaperScenes.ink(context, SCENE)
        set(value) { field = value; ink = inkOf(value); makeShades(); invalidate() }
    private var ink = inkOf(color)
    override val inkColor: Int get() = ink
    override val extraChoices: List<String> get() = WallpaperScenes.inkExtras(SCENE)
    var seed = RetuiWallpaperSettings.blossomsSeed(context)
        private set

    private fun inkOf(choice: String) = OWN_INKS[choice] ?: PixelInks.ink(choice)

    private class Flower(val x: Int, val y: Int, val level: Int, val size: Int, val eye: Boolean, val phase: Float) { var shake = 0f }
    private class Petal(val layer: Int, var x: Float, var y: Float, val vy: Float, val amp: Float, val freq: Float,
                        val phase: Float, val shade: Float) { var gx = 0f; var gy = 0f; var spin = Random.nextFloat() * TAU }

    private var base = IntArray(0)
    private val flowers = ArrayList<Flower>()
    private val petals = ArrayList<Petal>()
    private var shades = IntArray(5)
    private var time = 0f
    private var nextDrop = 0f
    private var fingerX = Float.NaN; private var fingerY = Float.NaN
    private var lastX = Float.NaN; private var lastY = Float.NaN

    init { makeShades() }

    override fun loadSettings() {
        look = WallpaperScenes.look(context, SCENE)
        color = WallpaperScenes.ink(context, SCENE)
        val saved = RetuiWallpaperSettings.blossomsSeed(context)
        if (saved != seed) { seed = saved; if (gw > 0) build() }
    }

    /** A different branch. */
    fun regenerate() { seed++; build(); invalidate() }

    override fun signatureColors(): IntArray = intArrayOf(SKY_BOTTOM, shades[1], ink)
    override val animated: Boolean get() = look != STILL || petals.isNotEmpty() || !fingerX.isNaN() || flowers.any { it.shake > 0.02f }
    override fun frameDelayMs(): Long = if (animated) 33L else 60_000L
    override fun onGrid(width: Int, height: Int) = build()

    private fun makeShades() {
        shades = intArrayOf(PixelDither.mix(SKY_TOP, ink, 0.32f), PixelDither.mix(SKY_TOP, ink, 0.55f), PixelDither.mix(SKY_TOP, ink, 0.8f),
            ink, PixelDither.mix(ink, 0xFFFFFFFF.toInt(), 0.5f))
    }

    // ---- the branch: drawn once into the base layer ----

    private fun build() {
        val w = gw; val h = gh
        if (w < 8 || h < 8) return
        val random = Random(seed * 7919 + 11)
        base = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val v = min(1f, y / h.toFloat() * 1.4f + abs(x / w.toFloat() - 0.2f) * 0.35f) * 6f
            val lo = v.toInt(); val level = (lo + if (v - lo > PixelDither.threshold(x, y)) 1 else 0) / 6f
            base[y * w + x] = PixelDither.mix(SKY_TOP, SKY_BOTTOM, min(1f, level))
        }
        fun put(x: Float, y: Float, c: Int) {
            val ix = x.roundToInt(); val iy = y.roundToInt()
            if (ix in 0 until w && iy in 0 until h) base[iy * w + ix] = c
        }
        val clusters = ArrayList<FloatArray>()

        // A limb wanders, thins out and throws off side branches; clusters gather along it.
        fun limb(x0: Float, y0: Float, a0: Float, length: Float, thick: Float, depth: Int) {
            var x = x0; var y = y0; var a = a0
            var k = 0
            while (k < length) {
                a += (random.nextFloat() - 0.5f) * 0.12f + 0.004f * depth
                x += cos(a); y += sin(a)
                val r = max(0f, thick * (1 - k / length * 0.6f) / 2f)
                val rr = kotlin.math.ceil(r).toInt()
                for (dy in -rr..rr) for (dx in -rr..rr) {
                    if (dx * dx + dy * dy > r * r + 0.3f) continue
                    put(x + dx, y + dy, if (dy < -r * 0.3f) BARK_LIGHT else BARK)
                }
                put(x, y, BARK)
                val density = when (depth) { 0 -> 0.02f; 1 -> 0.13f; 2 -> 0.1f; else -> 0.06f }
                if (k > 3 && random.nextFloat() < density) clusters += floatArrayOf(x, y, depth.toFloat())
                if (depth < 3 && k > 4 && random.nextFloat() < if (depth == 0) 0.13f else 0.09f) {
                    val side = if (random.nextFloat() < 0.62f) 1 else -1
                    limb(x, y, a + side * (0.45f + random.nextFloat() * 0.6f), length * (0.3f + random.nextFloat() * 0.35f), max(1f, thick * 0.55f), depth + 1)
                }
                if (x > w + 4 || y > h * 0.44f || y < -4) return
                k++
            }
            // Twig ends carry a few gold buds.
            if (depth >= 2) repeat(3) {
                if (random.nextFloat() < 0.6f) put(x + (random.nextFloat() - 0.5f) * 4, y + (random.nextFloat() - 0.5f) * 4, if (random.nextBoolean()) GOLD else GOLD_DIM)
            }
            if (random.nextFloat() < 0.6f) clusters += floatArrayOf(x, y, depth.toFloat())
        }
        limb(-6f, h * 0.05f, 0.24f, w * 0.95f, 5f, 0)
        limb(-4f, h * 0.16f, 0.62f, w * 0.35f, 2.4f, 1)
        limb(w * 0.3f, -3f, 1.2f, h * 0.12f, 2f, 2)

        // Flowers: back ones dim, front ones bright, a gold eye on some.
        flowers.clear()
        for ((cx, cy, d) in clusters) {
            val count = if (d == 1f) 4 + random.nextInt(8) else 2 + random.nextInt(5)
            val spread = if (d == 1f) 4.5f else 3f
            repeat(count) {
                val a = random.nextFloat() * TAU; val r = sqrt(random.nextFloat()) * spread
                val depth = random.nextFloat()
                val level = when { depth < 0.25f -> 0; depth < 0.55f -> 1; depth < 0.85f -> 2; else -> 3 }
                val size = if (depth > 0.8f && random.nextBoolean()) 2 else if (depth > 0.25f) 1 else 0
                flowers += Flower((cx + cos(a) * r).roundToInt(), (cy + sin(a) * r * 0.8f).roundToInt(), level, size,
                    random.nextFloat() < 0.18f, random.nextFloat() * TAU)
            }
        }
        flowers.sortBy { it.level * 10 + it.size }
        petals.clear()
        refill(scatter = true)
    }

    // ---- petals ----

    private fun wanted(): IntArray {
        val area = gw * gh
        return when (look) {
            FLURRY -> intArrayOf(area / 55, area / 260, 9)
            DRIFTING -> intArrayOf(area / 110, area / 600, 4)
            else -> intArrayOf(0, 0, 0)
        }
    }

    private fun newPetal(layer: Int, x: Float, y: Float): Petal {
        val (lo, hi) = when (layer) { 0 -> 3f to 6f; 1 -> 7f to 12f; else -> 13f to 20f }
        return Petal(layer, x, y, lo + Random.nextFloat() * (hi - lo), 1f + Random.nextFloat() * (layer + 1) * 2f,
            0.6f + Random.nextFloat() * 1.2f, Random.nextFloat() * TAU, Random.nextFloat())
    }

    /** Top the layers up to what the look wants; on a fresh branch they start spread over the whole screen. */
    private fun refill(scatter: Boolean = false) {
        if (gw == 0) return
        val want = wanted()
        val have = IntArray(3)
        for (p in petals) have[p.layer]++
        for (layer in 0..2) repeat(max(0, want[layer] - have[layer])) {
            petals += newPetal(layer, Random.nextFloat() * gw, if (scatter || petals.isEmpty()) Random.nextFloat() * gh else -2f - Random.nextFloat() * gh * 0.3f)
        }
    }

    override fun step(seconds: Float) {
        if (gw == 0) return
        val dt = min(seconds, 0.06f)
        time += dt
        val wind = 2.2f + sin(time * 0.21f) * 1.6f + sin(time * 0.07f + 1f) * 1.2f
        val want = wanted()
        val have = IntArray(3)
        val it = petals.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.gx *= exp(-dt * 1.4f); p.gy *= exp(-dt * 1.8f)
            val parallax = when (p.layer) { 0 -> 0.4f; 1 -> 0.75f; else -> 1.1f }
            p.x += (wind * parallax + sin(time * p.freq + p.phase) * p.amp + p.gx) * dt
            p.y += (p.vy + p.gy) * dt
            p.spin += dt * (2f + p.freq * 2f)
            if (p.x < -3) p.x += gw + 6; if (p.x > gw + 3) p.x -= gw + 6
            if (p.y > gh + 3) {
                if (have[p.layer] < want[p.layer]) { p.y = -2f - Random.nextFloat() * 6f; p.x = Random.nextFloat() * gw; p.gx = 0f; p.gy = 0f }
                else { it.remove(); continue }
            }
            have[p.layer]++
        }
        // Now and then a petal lets go of a flower.
        if (look != STILL && time > nextDrop && flowers.isNotEmpty()) {
            val f = flowers[Random.nextInt(flowers.size)]
            petals += newPetal(if (Random.nextFloat() < 0.7f) 1 else 2, f.x.toFloat(), f.y.toFloat())
            nextDrop = time + (if (look == FLURRY) 0.15f else 0.6f) + Random.nextFloat() * 0.8f
        }
        // The finger blows petals along, shakes the flowers it brushes and knocks petals loose.
        if (!fingerX.isNaN() && !lastX.isNaN()) {
            val dx = fingerX - lastX; val dy = fingerY - lastY; val speed = hypot(dx, dy)
            if (speed > 0.05f) {
                for (p in petals) {
                    val d = hypot(p.x - fingerX, p.y - fingerY)
                    if (d < 22f) { val k = (1 - d / 22f) * 7f; p.gx += dx * k; p.gy += dy * k * 0.6f }
                }
                for (f in flowers) {
                    if (hypot(f.x - fingerX, f.y - fingerY) >= 9f) continue
                    f.shake = 1f
                    if (Random.nextFloat() < 0.05f * min(3f, speed) && petals.size < MAX_PETALS) {
                        petals += newPetal(if (Random.nextFloat() < 0.6f) 1 else 2, f.x.toFloat(), f.y.toFloat()).apply { gx = dx * 6f; gy = max(0f, dy * 3f) }
                    }
                }
            }
        }
        lastX = fingerX; lastY = fingerY
        for (f in flowers) f.shake = max(0f, f.shake - dt * 0.9f)
    }

    // ---- drawing ----

    private fun plot(x: Int, y: Int, c: Int) { if (x in 0 until gw && y in 0 until gh) px[y * gw + x] = c }

    private fun drawFlower(f: Flower) {
        val jiggle = if (f.shake > 0f) sin(time * 22f + f.phase) * f.shake * 1.4f else 0f
        val x = (f.x + jiggle).roundToInt(); val y = (f.y + abs(jiggle) * 0.5f).roundToInt()
        val body = shades[f.level]; val light = shades[min(4, f.level + 1)]; val edge = shades[max(0, f.level - 1)]
        val eye = if (f.eye) (if (f.level >= 2) GOLD else GOLD_DIM) else light
        when (f.size) {
            0 -> plot(x, y, body)
            1 -> { plot(x, y - 1, body); plot(x - 1, y, body); plot(x + 1, y, body); plot(x, y + 1, body); plot(x, y, eye) }
            else -> {
                for (dy in -2..2) for (dx in -2..2) {
                    val r = dx * dx + dy * dy
                    if (r > 5 || (r == 4 && dy == 2)) continue
                    plot(x + dx, y + dy, if (r <= 1) light else if (r == 2) edge else body)
                }
                plot(x, y, eye)
            }
        }
    }

    private fun drawPetal(p: Petal) {
        val x = p.x.roundToInt(); val y = p.y.roundToInt()
        when (p.layer) {
            0 -> plot(x, y, shades[if (p.shade < 0.5f) 0 else 1])
            1 -> { plot(x, y, shades[if (p.shade < 0.5f) 2 else 3]); if (sin(p.spin) > 0.3f) plot(x + 1, y, shades[2]) }
            else -> {
                val c = shades[if (p.shade < 0.4f) 3 else 4]; val hi = shades[4]; val dim = shades[2]
                // A close petal tumbles through four shapes.
                when ((((p.spin % TAU) + TAU) % TAU / TAU * 4).toInt()) {
                    0 -> { plot(x, y, hi); plot(x + 1, y, c); plot(x, y + 1, c); plot(x + 1, y + 1, dim) }
                    1 -> { plot(x - 1, y, dim); plot(x, y, c); plot(x + 1, y, hi) }
                    2 -> { plot(x, y - 1, c); plot(x, y, hi); plot(x + 1, y, c); plot(x, y + 1, dim) }
                    else -> { plot(x, y, c); plot(x, y + 1, dim) }
                }
            }
        }
    }

    override fun render() {
        if (base.size != px.size) { px.fill(SKY_BOTTOM); return }
        System.arraycopy(base, 0, px, 0, base.size)
        for (p in petals) if (p.layer == 0) drawPetal(p)
        for (f in flowers) drawFlower(f)
        for (p in petals) if (p.layer > 0) drawPetal(p)
    }

    override fun handleTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                fingerX = (event.x - screenX(0f)) / cell; fingerY = (event.y - screenY(0f)) / cell
                if (event.actionMasked == MotionEvent.ACTION_DOWN) { lastX = fingerX; lastY = fingerY }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { fingerX = Float.NaN; fingerY = Float.NaN; lastX = Float.NaN; lastY = Float.NaN }
        }
        wake(); invalidate()
    }
}
