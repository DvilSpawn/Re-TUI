package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import ohi.andre.consolelauncher.wallpaper.astro.AstroPixels
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * BZ Reaction: an oscillating Belousov-Zhabotinsky dish on the LED panel, about 45 cells across.
 *
 * Dozens of small centres pump tight rings that reach a few cells and die out. Each cell remembers when the last
 * wave passed and which centre sent it; a wave reaches a resting cell at emit time + distance / speed, so rings stay
 * round, and a cell still recovering blocks waves, so fronts that meet cancel. A wave passing over a centre resets
 * its clock, so faster centres take ground. The whole dish also runs on one slow clock, each patch lagging it a
 * little, so the background floods in blotches; cells still recovering from a ring skip the flood.
 * Runs at half speed and ten frames a second to go easy on the battery. A tap adds a centre.
 */
class BzView(context: Context) : PixelWallpaperView(context, (COLS * P).toFloat()), InkChoice {
    companion object {
        const val SCENE = "bz reaction"
        const val CALM = "calm"
        const val BUSY = "busy"
        val LOOKS = listOf(CALM, BUSY)
        /** Lavender waves on an orange dish, like the real reaction. */
        const val CHEMISTRY = "chemistry"
        private const val COLS = 45
        private const val P = 7
        private const val BLACK = 0xFF000000.toInt()
        private const val LAVENDER = 0xFFC9C3FF.toInt()
        private const val ORANGE = 0xFFD9561C.toInt()
        /** Simulated seconds per real second. */
        private const val PACE = 0.5f
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: CALM
        set(value) { if (field != value) { field = value; reset() }; invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE, CHEMISTRY)
        set(value) { field = value; ink = inkOf(value); invalidate() }
    private var ink = inkOf(color)
    override val inkColor: Int get() = ink
    override val extraChoices: List<String> get() = listOf(CHEMISTRY)
    var seed = RetuiWallpaperSettings.sceneSeed(context, SCENE)
        private set

    private fun inkOf(choice: String) = if (choice == CHEMISTRY) LAVENDER else PixelInks.ink(choice)

    private var cw = 0; private var ch = 0
    private var dish: BzDish? = null
    private var pending = 0f

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: CALM
        color = RetuiWallpaperSettings.inkColor(context, SCENE, CHEMISTRY)
        seed = RetuiWallpaperSettings.sceneSeed(context, SCENE)
        reset()
    }

    /** A fresh dish. */
    fun regenerate() { seed++; reset(); invalidate() }

    override fun signatureColors(): IntArray =
        if (color == CHEMISTRY) intArrayOf(BLACK, ORANGE, LAVENDER) else intArrayOf(BLACK, PixelDither.mix(BLACK, ink, 0.5f), ink)
    override fun frameDelayMs(): Long = 100L

    override fun onGrid(width: Int, height: Int) {
        cw = max(1, gw / P); ch = max(1, gh / P)
        reset()
    }

    private fun reset() {
        if (cw == 0) return
        pending = 0f
        dish = BzDish(cw, ch, seed, look == BUSY).also { it.populate() }
    }

    override fun step(seconds: Float) {
        val d = dish ?: return
        pending += min(seconds, 0.25f) * PACE
        while (pending >= BzDish.TICK) { pending -= BzDish.TICK; d.tick() }
    }

    override fun render() {
        px.fill(BLACK)
        val d = dish ?: return
        val chemistry = color == CHEMISTRY
        val ox = (gw - cw * P) / 2; val oy = (gh - ch * P) / 2
        for (y in 0 until ch) for (x in 0 until cw) {
            val age = d.age(x, y)
            val gx = ox + x * P; val gy = oy + y * P
            when {
                age < 0.2f -> LedGlyphs.draw(px, gw, gh, LedGlyphs.SOLID, gx, gy, ink)
                age < 0.45f -> LedGlyphs.draw(px, gw, gh, LedGlyphs.RING, gx, gy, ink)
                age < 0.7f -> LedGlyphs.draw(px, gw, gh, LedGlyphs.HOLLOW, gx, gy, ink)
                age < 0.9f -> LedGlyphs.draw(px, gw, gh, LedGlyphs.DOT, gx, gy, ink)
                chemistry -> LedGlyphs.draw(px, gw, gh, LedGlyphs.SOLID, gx, gy, ORANGE)
            }
        }
        for (c in d.centres) {
            val x = c.x.roundToInt().coerceIn(0, cw - 1); val y = c.y.roundToInt().coerceIn(0, ch - 1)
            if (d.age(x, y) > 0.45f) LedGlyphs.draw(px, gw, gh, LedGlyphs.DOT, ox + x * P, oy + y * P, ink)
        }
    }

    private var downX = 0f; private var downY = 0f

    override fun handleTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
            MotionEvent.ACTION_UP -> {
                if (hypot(event.x - downX, event.y - downY) > cell * P * 2) return
                val ox = (gw - cw * P) / 2f; val oy = (gh - ch * P) / 2f
                val x = (((event.x - screenX(0f)) / cell - ox) / P - 0.5f).coerceIn(0f, cw - 1f)
                val y = (((event.y - screenY(0f)) / cell - oy) / P - 0.5f).coerceIn(0f, ch - 1f)
                dish?.addCentre(x, y, 60f, now = true)
            }
        }
        invalidate()
    }
}

/**
 * The BZ dish without drawing: [cw] x [ch] cells, each remembering when its last wave passed ([age]) and which centre
 * sent it. See [BzView] for the model.
 */
class BzDish(val cw: Int, val ch: Int, val seed: Int, busy: Boolean) {
    companion object {
        /** Wave speed, cells per simulated second. */
        const val SPEED = 4f
        const val RECOVERY = 1.2f
        private const val ACTIVE = 0.5f
        const val TICK = 1f / 30f
        private const val MAX_CENTRES = 40
        private const val REBASE = 10_000f
    }

    class Centre(val x: Float, val y: Float, val period: Float, val reach: Float, var next: Float, val die: Float) {
        var seen = -1e9f
    }

    private val n = cw * ch
    private val last = FloatArray(n) { -1e9f }
    private val srcX = FloatArray(n); private val srcY = FloatArray(n)
    private val emitted = FloatArray(n); private val reachOf = FloatArray(n)
    private val lag = FloatArray(n)
    val centres = ArrayList<Centre>()
    private val rng = Random(seed * 104729L xor 0x5DEECE66DL)
    var time = 0f; private set
    /** Seconds between the dish's own flashes; 0 turns them off (for tests). */
    var flood = if (busy) 5f else 7f
    private val wanted = if (busy) 32 else 18

    init {
        for (y in 0 until ch) for (x in 0 until cw) {
            lag[y * cw + x] = AstroPixels.noise(x * 0.08f, y * 0.08f, seed + 40) * 1.8f + AstroPixels.noise(x.toFloat(), y.toFloat(), seed) * 0.25f
        }
    }

    /** Seconds since a wave last passed cell (x, y). */
    fun age(x: Int, y: Int): Float = time - last[y * cw + x]

    /** Fill to the usual number of centres and run on, so it opens mid-reaction. */
    fun populate(warmUpTicks: Int = 600) {
        while (centres.size < wanted) addCentre()
        repeat(warmUpTicks) { tick(refill = true) }
    }

    fun addCentre(x: Float = 1 + rng.nextFloat() * (cw - 2), y: Float = 2 + rng.nextFloat() * (ch - 4), life: Float = 30 + rng.nextFloat() * 50,
                  reach: Float = 4 + rng.nextFloat() * 7, now: Boolean = false): Centre {
        val c = Centre(x, y, 1.6f + rng.nextFloat(), reach, if (now) time else time + rng.nextFloat() * 2, time + life)
        centres += c
        while (centres.size > MAX_CENTRES) centres.removeAt(0)
        return c
    }

    private fun fire(i: Int, x: Float, y: Float, reach: Float) {
        last[i] = time; srcX[i] = x; srcY[i] = y; emitted[i] = time; reachOf[i] = reach
    }

    fun tick(refill: Boolean = true) {
        time += TICK
        for (c in centres) {
            val i = c.y.roundToInt().coerceIn(0, ch - 1) * cw + c.x.roundToInt().coerceIn(0, cw - 1)
            if (last[i] > c.seen) { c.seen = last[i]; c.next = last[i] + c.period }
            if (time >= c.next && time - last[i] > RECOVERY) { fire(i, c.x, c.y, c.reach); c.seen = time; c.next = time + c.period }
        }
        for (y in 0 until ch) for (x in 0 until cw) {
            val i = y * cw + x
            if (time - last[i] <= RECOVERY) continue
            // The dish's own flash: background cells fire together (each a little late) and do not spread.
            if (flood > 0 && floor((time - lag[i]) / flood) > floor((time - TICK - lag[i]) / flood)) { fire(i, x.toFloat(), y.toFloat(), 0f); continue }
            var best = Float.MAX_VALUE; var from = -1
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx; val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= cw || ny >= ch) continue
                val j = ny * cw + nx
                if (time - last[j] > ACTIVE) continue
                val d = hypot(x - srcX[j], y - srcY[j])
                if (d > reachOf[j]) continue
                val arrives = emitted[j] + d / SPEED
                if (arrives <= time && arrives < best) { best = arrives; from = j }
            }
            if (from >= 0 && best - last[i] > RECOVERY) {
                last[i] = best; srcX[i] = srcX[from]; srcY[i] = srcY[from]; emitted[i] = emitted[from]; reachOf[i] = reachOf[from]
            }
        }
        centres.removeAll { it.die <= time }
        if (refill) while (centres.size < wanted) addCentre()
        if (time > REBASE) rebase()
    }

    /** Keep the clock small so float times stay precise on a wallpaper that runs for days. */
    private fun rebase() {
        time -= REBASE
        for (i in last.indices) { last[i] -= REBASE; emitted[i] -= REBASE }
        val moved = centres.map { Centre(it.x, it.y, it.period, it.reach, it.next - REBASE, it.die - REBASE).also { c -> c.seen = it.seen - REBASE } }
        centres.clear(); centres += moved
    }
}
