package ohi.andre.consolelauncher.wallpaper.pixel

import android.content.Context
import android.view.MotionEvent
import ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Iron filings: a plain plate until it is touched. A finger is a bar magnet, and filings show up around it lying along
 * its field lines, gathered into loops from pole to pole and thinning out with distance, like filings sprinkled round a
 * magnet. The bar points the way the finger moves; two fingers are two magnets whose fields meet. Lift, and the filings
 * fade back into the plate. Nothing is drawn while the plate is empty.
 */
class IronFilingsView(context: Context) : PixelWallpaperView(context, 180f), InkChoice {
    companion object {
        const val SCENE = "iron filings"
        const val BLACK = "black"
        const val PAPER = "paper"
        val LOOKS = listOf(BLACK, PAPER)
        /** Half a magnet's length, in cells: the poles sit this far either side of the finger. */
        private const val HALF = 7f
        private const val SPACING = 2.4f
        /** Field lines per magnet that the filings gather along. */
        private const val LINES = 22f
        private const val GROW_S = 0.3f
        private const val FADE_S = 2.2f
        private const val FRAME_MS = 50L
        private const val IDLE_MS = 60_000L
        private const val BLACK_PAPER = 0xFF000000.toInt()
        private const val LIGHT_PAPER = 0xFFE8E3D7.toInt()
    }

    var look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: BLACK
        set(value) { field = value; invalidate() }
    override var color = RetuiWallpaperSettings.inkColor(context, SCENE)
        set(value) { field = value; ink = PixelInks.ink(value); invalidate() }
    private var ink = PixelInks.ink(color)
    override val inkColor: Int get() = ink

    // Where each filing lies, and a per-filing threshold so they appear and fade one by one.
    private var n = 0
    private var fx = FloatArray(0); private var fy = FloatArray(0); private var seed = FloatArray(0)

    /** A magnet: where it is, which way north points, how strongly it shows (0 to 1), and the finger holding it, if any. */
    private class Magnet(var x: Float, var y: Float, var angle: Float, var finger: Int?) {
        var strength = 0f; var lastX = x; var lastY = y
    }
    private val magnets = ArrayList<Magnet>()

    private fun paper() = if (look == PAPER) LIGHT_PAPER else BLACK_PAPER

    override fun loadSettings() {
        look = RetuiWallpaperSettings.pixelLook(context, SCENE)?.takeIf { it in LOOKS } ?: BLACK
        color = RetuiWallpaperSettings.inkColor(context, SCENE)
    }
    override fun signatureColors(): IntArray = intArrayOf(paper(), PixelDither.mix(paper(), ink, 0.5f), ink)
    override val animated: Boolean get() = magnets.isNotEmpty()
    override fun frameDelayMs(): Long = if (animated) FRAME_MS else IDLE_MS

    override fun onGrid(width: Int, height: Int) {
        val random = Random(7)
        val cols = (gw / SPACING).toInt(); val rows = (gh / SPACING).toInt()
        n = cols * rows
        fx = FloatArray(n); fy = FloatArray(n); seed = FloatArray(n)
        var k = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            fx[k] = (c + 0.5f + (random.nextFloat() - 0.5f)) * SPACING
            fy[k] = (r + 0.5f + (random.nextFloat() - 0.5f)) * SPACING
            seed[k] = random.nextFloat()
            k++
        }
    }

    override fun step(seconds: Float) {
        val it = magnets.iterator()
        while (it.hasNext()) {
            val m = it.next()
            if (m.finger != null) m.strength = min(1f, m.strength + seconds / GROW_S)
            else { m.strength -= seconds / FADE_S; if (m.strength <= 0f) it.remove() }
        }
    }

    override fun render() {
        val paper = paper()
        px.fill(paper)
        if (magnets.isEmpty()) return
        val mid = PixelDither.mix(paper, ink, 0.55f)
        val poles = magnets.map {
            val cx = cos(it.angle) * HALF; val cy = sin(it.angle) * HALF
            floatArrayOf(it.x + cx, it.y + cy, it.x - cx, it.y - cy, it.strength)
        }
        for (i in 0 until n) {
            val x = fx[i]; val y = fy[i]
            // A flat (2D) field: each pole pulls as 1/r. Its field lines are where the angles seen from the poles
            // differ by a constant, so that difference, cut into bands, gathers the filings into lines.
            var bx = 0f; var by = 0f; var flux = 0f; var show = 0f
            for (p in poles) {
                val nx = x - p[0]; val ny = y - p[1]; val sx = x - p[2]; val sy = y - p[3]
                val rn = nx * nx + ny * ny + 1f; val rs = sx * sx + sy * sy + 1f
                bx += p[4] * (nx / rn - sx / rs); by += p[4] * (ny / rn - sy / rs)
                flux += atan2(ny, nx) - atan2(sy, sx)
                if (p[4] > show) show = p[4]
            }
            val strength = hypot(bx, by)
            val near = min(1f, strength * 14f).pow(0.5f)
            val band = (flux * LINES / (2f * PI.toFloat())).let { it - floor(it) }
            val off = min(band, 1f - band)
            val onLine = exp(-(off / 0.16f) * (off / 0.16f))
            // Off the lines only a few strays show, so the loops read clearly.
            val visible = near * (0.06f + 0.94f * onLine) * show
            if (visible <= seed[i]) continue
            val angle = atan2(by, bx)
            val ca = cos(angle); val sa = sin(angle)
            val c = if (visible > 0.35f) ink else mid
            var t = -1.5f
            while (t <= 1.5f) {
                val gx0 = floor(x + ca * t).toInt(); val gy0 = floor(y + sa * t).toInt()
                if (gx0 in 0 until gw && gy0 in 0 until gh) px[gy0 * gw + gx0] = c
                t += 0.75f
            }
        }
    }

    override fun handleTouch(event: MotionEvent) {
        fun gridX(i: Int) = (event.getX(i) - screenX(0f)) / cell
        fun gridY(i: Int) = (event.getY(i) - screenY(0f)) / cell
        fun held(id: Int) = magnets.firstOrNull { it.finger == id }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                magnets += Magnet(gridX(i), gridY(i), 0f, event.getPointerId(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                val m = held(event.getPointerId(i)) ?: continue
                val x = gridX(i); val y = gridY(i)
                val dx = x - m.lastX; val dy = y - m.lastY
                // The bar turns, smoothly, to point the way the finger moves.
                if (hypot(dx, dy) > 0.6f) {
                    var a = atan2(dy, dx) - m.angle
                    a = atan2(sin(a), cos(a))
                    m.angle += a * 0.3f
                    m.lastX = x; m.lastY = y
                }
                m.x = x; m.y = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                // Let go: the magnet stays where it was and fades.
                held(event.getPointerId(event.actionIndex))?.finger = null
                if (event.actionMasked != MotionEvent.ACTION_POINTER_UP) magnets.forEach { it.finger = null }
            }
        }
        wake()
        invalidate()
    }
}
