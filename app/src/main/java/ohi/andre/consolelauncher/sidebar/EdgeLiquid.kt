package ohi.andre.consolelauncher.sidebar

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The edge tab as a liquid, for as long as it is dragged and lands. The swell it leaves the edge from, the neck and
 * the drop at the finger are one distance field, traced into one outline a frame: however see-through the sidebar
 * is, no part of it can lie over another (#35).
 *
 * Everything is in dp with the edges at 0 and [width]. Plain arithmetic, so it can be tested; it allocates nothing
 * once made.
 */
internal class EdgeLiquid(
    private val raster: Raster,
    private var tabWidth: Float,
    private val tabHeight: Float,
    right: Boolean,
    y: Float
) {
    /**
     * The tab goes [IN], the liquid is [HELD] and goes [HOME], the tab comes [OUT] and is at [REST]. In between
     * nothing shows ([GONE]): the moment to change windows, so no two of them ever show parts of it together.
     */
    enum class Phase { IN, HELD, HOME, GONE, OUT, REST }

    private val width = raster.width
    private val height = raster.height

    /** A value on a damped spring. */
    private class Spring(var at: Float) {
        var speed = 0f
        fun set(value: Float, speed: Float = 0f) { at = value; this.speed = speed }
        fun step(to: Float, stiffness: Float, damping: Float, dt: Float) {
            speed += ((to - at) * stiffness - speed * damping) * dt
            at += speed * dt
        }
    }

    var phase = Phase.IN; private set
    /** Whether there is a window for the liquid to come out in. */
    var ready = false
    /** The edge the liquid stands on, or stood on last. */
    var onRight = right; private set
    /** Where on that edge. */
    private val root = Spring(y)
    private val dropX = Spring(if (right) width + 6 else -6f)
    private val dropY = Spring(y)
    private val tab = Spring(tabWidth)
    private val length = Spring(1f)
    /** How far the edge swells where the liquid stands on it. */
    private val swell = Spring(HIDDEN)
    private var fingerX = if (right) width else 0f
    private var fingerY = y
    private var homeRight = right
    private var homeY = y
    private var joined = true
    /** 0 to 1: the drop growing, the ends of a snapped neck pulling back, a new neck growing in. */
    private var grow = 0f
    private var snap = 1f
    private var knit = 1f
    private var snapX = 0f
    private var snapY = 0f

    fun move(x: Float, y: Float) { fingerX = x; fingerY = y }

    /** With the tab inside, the liquid comes out under the finger, from where the tab stood. */
    fun swellOut() {
        phase = Phase.HELD
        tab.set(-14f)
        root.set(fingerY.coerceIn(root.at - tabHeight / 2, root.at + tabHeight / 2))
        dropY.set(root.at)
        // Just short of showing, and on its way out.
        swell.set(-12f, 200f)
    }

    /** The finger let go: the drop sinks into the edge at [y]. */
    fun release(right: Boolean, y: Float) {
        if (phase != Phase.HELD) return
        phase = Phase.HOME
        homeRight = right; homeY = y
        if (right != onRight && joined) part()
    }

    /** The tab, [wide] by now, comes out of its edge again, once its window is where the drop went in. */
    fun comeOut(wide: Float) {
        phase = Phase.OUT
        tabWidth = wide
        tab.set(0f, 277f)
        length.set(.61f, 4.5f)
    }

    /** How far the tab stands out of its edge, below 0 inside it. A wide one swings past its place no further than a slim one. */
    val tabOut get() = if (tab.at < tabWidth) tab.at else tabWidth + (tab.at - tabWidth) * min(1f, 16 / (tabWidth + 9))
    /** How much of its length the tab has. */
    val tabLength get() = if (length.at < 1) length.at else 1 + (length.at - 1) * min(1f, 84 / tabHeight)

    private fun edge(right: Boolean) = if (right) width else 0f

    private fun part() { joined = false; snap = 0f; snapX = edge(onRight); snapY = root.at }

    /** Moves everything on by [seconds], in steps short enough for the springs. */
    fun advance(seconds: Float) {
        val steps = max(1, Math.ceil(seconds * 300.0).toInt())
        repeat(steps) { step(seconds / steps) }
    }

    private fun step(dt: Float) {
        if (phase == Phase.REST || phase == Phase.GONE) return
        if (phase == Phase.IN) {
            // Not quite in until the liquid can follow at once.
            if (ready) tab.step(-14f, 2500f, 40f, dt) else tab.step(1.5f, 900f, 40f, dt)
            if (tab.at < -1.5f) phase = Phase.GONE
            return
        }
        if (phase == Phase.OUT) {
            tab.step(tabWidth, 560f, 21f, dt)
            length.step(1f, 460f, 25f, dt)
            if (abs(tab.at - tabWidth) < .05f && abs(tab.speed) < 2 && abs(length.at - 1) < .004f) phase = Phase.REST
            return
        }
        val held = phase == Phase.HELD
        val toX = if (held) fingerX else edge(homeRight) + (if (homeRight) 1 else -1) * (RADIUS + 34)
        dropX.step(toX, if (held) 340f else 230f, if (held) 22f else 21f, dt)
        dropY.step(if (held) fingerY else homeY, if (held) 340f else 300f, if (held) 22f else 26f, dt)
        grow = min(1f, grow + dt / .16f)
        snap = min(1f, snap + dt / .17f)
        knit = min(1f, knit + dt / .16f)
        var away = abs(dropX.at - edge(onRight))
        if (joined) {
            if (hypot(away, (dropY.at - root.at) * .8f) > REACH) part()
        } else {
            val near = if (held) dropX.at > width / 2 else homeRight
            val gap = abs(dropX.at - edge(near))
            if (gap < RADIUS * 1.5f) { onRight = near; joined = true; knit = 0f; root.set(dropY.at); away = gap }
        }
        if (joined) root.step(if (held) dropY.at else homeY, 300f, 24f, dt)
        val inside = if (onRight) width - dropX.at else dropX.at
        val near = (1 - away / REACH).coerceIn(0f, 1f)
        val to = when {
            !joined -> HIDDEN
            held -> 20 * (1 - .55f * (1 - near)) * grow
            inside > -6 -> 18 * near
            else -> HIDDEN
        }
        swell.step(to, if (held) 420f else 700f, if (held) 24f else 44f, dt)
    }

    // The bar inside the shape: the tab's own at rest, a dot in a free drop.
    var barX = 0f; private set
    var barY = 0f; private set
    var barHalfWidth = 0f; private set
    var barHalfHeight = 0f; private set
    /** 0 in the tab, 1 in the drop. */
    var barLift = 0f; private set

    private fun placeBar(tabBar: Float) {
        val inward = if (onRight) -1 else 1
        val e = ease(grow)
        val j = if (joined) 1 - (abs(dropX.at - edge(onRight)) / REACH).coerceIn(0f, 1f) else 0f
        val dot = radius * .16f
        barX = mix(edge(onRight) + inward * 3.5f, dropX.at, e); barY = mix(root.at, dropY.at, e)
        barHalfWidth = mix(tabBar, mix(dot, 1.6f, j), e)
        barHalfHeight = mix(34f, mix(dot, radius * .46f, j), e)
        barLift = e
    }

    // The shape of this frame, as the field reads it.
    private var radius = 0f
    /** How widely the drop runs into the rest; it grows in with the drop, which starts as a small swell. */
    private var melt = 34f
    private var stretch = 1f
    private var squeeze = 1f
    private var turnCos = 1f
    private var turnSin = 0f
    private val necks = FloatArray(2 * 7)
    private var neckCount = 0

    private fun neck(ax: Float, ay: Float, bx: Float, by: Float, ra: Float, rb: Float, pinch: Float) {
        val i = neckCount++ * 7
        necks[i] = ax; necks[i + 1] = ay; necks[i + 2] = bx - ax; necks[i + 3] = by - ay
        necks[i + 4] = ra; necks[i + 5] = rb; necks[i + 6] = pinch
    }

    private fun shape() {
        neckCount = 0
        val x = dropX.at; val y = dropY.at
        radius = mix(3f, RADIUS, ease(grow))
        melt = mix(1f, 34f, ease(grow))
        stretch = 1 + min(hypot(dropX.speed, dropY.speed) / 2600, .45f)
        squeeze = sqrt(stretch)
        val turn = atan2(dropY.speed, dropX.speed)
        turnCos = cos(turn); turnSin = sin(turn)
        val ex = edge(onRight)
        // Past the edge the drop is no longer on its way out: no neck there.
        val p = ((if (onRight) width - x else x) / REACH).coerceIn(0f, 1f)
        if (joined && p > .2f) {
            // It fills out as the drop moves off the edge, so it is not there all at once.
            val n = ease(knit) * ease(((p - .2f) / .15f).coerceIn(0f, 1f))
            neck(ex + (if (onRight) 1 else -1) * mix(34f, 4f, n), root.at, x, y, (20 * (1 - p) + 7) * n, (18 * (1 - p) + 7) * n + .5f, .72f * p)
        } else if (snap < 1) {
            val q = .5f * (1 - ease(snap)); val z = 7 * (1 - snap)
            neck(snapX, snapY, mix(snapX, x, q), mix(snapY, y, q), z + 2, 2.8f, 0f)
            neck(x, y, mix(x, snapX, q), mix(y, snapY, q), z + 4, 2.8f, 0f)
        }
    }

    /** Below 0 inside the liquid, and never changing faster than 3 a dp. */
    private fun field(x: Float, y: Float): Float {
        val wall = min(x + 1, width + 1 - x)
        // How far in from the edge the liquid stands on.
        val depth = if (onRight) width - x else x
        val dy = abs(y - root.at)
        var f = wall
        if (swell.at > HIDDEN + .5f) {
            val d = depth + 60 - swell.at
            f = blend(f, sqrt(d * d + dy * dy) - 60, 20f)
        }
        for (n in 0 until neckCount) {
            val i = n * 7
            val px = x - necks[i]; val py = y - necks[i + 1]
            val bx = necks[i + 2]; val by = necks[i + 3]
            val long = bx * bx + by * by
            val t = if (long == 0f) 0f else ((px * bx + py * by) / long).coerceIn(0f, 1f)
            val r = mix(necks[i + 4], necks[i + 5], t) * (1 - necks[i + 6] * 4 * t * (1 - t))
            val dx = px - bx * t; val dz = py - by * t
            f = blend(f, sqrt(dx * dx + dz * dz) - r, 14f)
        }
        val px = x - dropX.at; val py = y - dropY.at
        val u = (px * turnCos + py * turnSin) / stretch
        val v = (py * turnCos - px * turnSin) * squeeze
        return blend(f, (sqrt(u * u + v * v) - radius) / squeeze, melt)
    }

    /** The room the tracing works in, enough for the whole screen: made before the first drag and used by every one. */
    class Raster(val width: Float, val height: Float) {
        internal val columns = (width / CELL).toInt() + 2 * MARGIN_CELLS + 2
        internal val rows = (height / CELL).toInt() + 2 * MARGIN_CELLS + 2
        internal val grid = FloatArray((columns + 1) * (rows + 1))
        /** For each crossing of a grid line, two a node: the crossing after it along the outline, -1 when there is none. */
        internal val next = IntArray(grid.size * 2) { -1 }
        internal val crossings = IntArray(MAX_POINTS)
    }
    private val grid = raster.grid
    private val next = raster.next
    private val crossings = raster.crossings
    private var crossingCount = 0
    private var left = 0f
    private var top = 0f
    private var wide = 0
    private var high = 0

    /** The outline: x and y of its points, one closed loop after the other, and where in [points] each loop ends. */
    val points = FloatArray(MAX_POINTS * 2)
    val loopEnds = IntArray(MAX_LOOPS)
    var loops = 0; private set
    /** From where to where across the screen it shows, both 0 when nothing does. */
    var minX = 0f; private set
    var maxX = 0f; private set

    /** Traces the shape as it stands now. [barHalf] is half the resting bar's width. */
    fun trace(barHalf: Float) {
        shape()
        placeBar(barHalf)
        loops = 0; minX = 0f; maxX = 0f
        if (phase != Phase.HELD && phase != Phase.HOME) return
        val atEdge = joined || snap < 1 || swell.at > HIDDEN + .5f
        var x0 = width; var x1 = 0f; var y0 = height; var y1 = 0f
        if (atEdge) {
            x0 = if (onRight) width - 60 else -8f; x1 = if (onRight) width + 8 else 60f
            y0 = root.at - 90; y1 = root.at + 90
            if (snap < 1) { x0 = min(x0, snapX - 8); x1 = max(x1, snapX + 8); y0 = min(y0, snapY - 60); y1 = max(y1, snapY + 60) }
        }
        val m = radius * 1.5f + 30
        x0 = min(x0, dropX.at - m); x1 = max(x1, dropX.at + m); y0 = min(y0, dropY.at - m); y1 = max(y1, dropY.at + m)
        // On a fixed raster, so what stands still is traced the same every frame.
        left = floor(max(x0, -8f) / CELL) * CELL; top = floor(max(y0, -8f) / CELL) * CELL
        wide = min(raster.columns, Math.ceil((min(x1, width + 8) - left) / CELL.toDouble()).toInt())
        high = min(raster.rows, Math.ceil((min(y1, height + 8) - top) / CELL.toDouble()).toInt())
        if (wide < 2 || high < 2) return
        sample()
        connect()
        follow()
        if (phase == Phase.HOME && maxX == minX && (if (homeRight) dropX.at > width else dropX.at < 0)) { phase = Phase.GONE; loops = 0 }
    }

    private fun sample() {
        val row = wide + 1
        for (j in 0..high) {
            var i = 0
            while (i <= wide) {
                if (i == 0 || j == 0 || i == wide || j == high) { grid[j * row + i++] = 2f; continue }
                val f = field(left + i * CELL, top + j * CELL)
                grid[j * row + i++] = f
                // Far from the outline the next few points are on the same side of it.
                var skip = (abs(f) / (3 * CELL)).toInt() - 1
                while (skip-- > 0 && i < wide) grid[j * row + i++] = f
            }
        }
    }

    private fun link(from: Int, to: Int) { if (crossingCount < MAX_POINTS) { next[from] = to; crossings[crossingCount++] = from } }

    /** Marching squares: every cell the outline passes through links the crossing it comes in by to the one it leaves by. */
    private fun connect() {
        crossingCount = 0
        val row = wide + 1
        for (j in 0 until high) for (i in 0 until wide) {
            val at = j * row + i
            val kind = (if (grid[at] < 0) 1 else 0) or (if (grid[at + 1] < 0) 2 else 0) or
                (if (grid[at + row + 1] < 0) 4 else 0) or (if (grid[at + row] < 0) 8 else 0)
            if (kind == 0 || kind == 15) continue
            val t = at * 2; val b = (at + row) * 2; val l = at * 2 + 1; val r = (at + 1) * 2 + 1
            when (kind) {
                1 -> link(t, l); 2 -> link(r, t); 3 -> link(r, l); 4 -> link(b, r)
                5 -> { link(t, l); link(b, r) }
                6 -> link(b, t); 7 -> link(b, l); 8 -> link(l, b); 9 -> link(t, b)
                10 -> { link(r, t); link(l, b) }
                11 -> link(r, b); 12 -> link(l, r); 13 -> link(t, r); 14 -> link(l, t)
            }
        }
    }

    /** Follows the links round into closed loops, leaving out specks. */
    private fun follow() {
        val row = wide + 1
        var end = 0
        for (c in 0 until crossingCount) {
            var k = crossings[c]
            if (next[k] < 0) continue
            val start = end
            var area = 0f
            while (next[k] >= 0) {
                val node = k shr 1; val down = k and 1
                val a = grid[node]; val b = grid[if (down == 1) node + row else node + 1]
                val t = a / (a - b)
                if (end < points.size) {
                    points[end] = left + (node % row + if (down == 1) 0f else t) * CELL
                    points[end + 1] = top + (node / row + if (down == 1) t else 0f) * CELL
                    end += 2
                }
                val following = next[k]; next[k] = -1; k = following
            }
            var p = end - 2
            for (q in start until end step 2) { area += points[p] * points[q + 1] - points[q] * points[p + 1]; p = q }
            if (abs(area) < SPECK || loops == MAX_LOOPS) { end = start; continue }
            loopEnds[loops++] = end
        }
        // Along the edge it stands on the outline runs just off the screen; that does not count, nor what is too thin to see.
        var any = false
        for (i in 0 until end step 2) {
            val x = points[i]
            if (x < SLIVER || x > width - SLIVER) continue
            if (!any || x < minX) minX = x
            if (!any || x > maxX) maxX = x
            any = true
        }
    }

    private companion object {
        /** The drop's radius, and how far it can go from the edge before the neck snaps. */
        const val RADIUS = 38f
        const val REACH = 132f
        /** A swell this deep inside the edge does not show. */
        const val HIDDEN = -24f
        const val CELL = 3f
        const val MARGIN_CELLS = 4
        const val SPECK = 140f
        const val SLIVER = .5f
        const val MAX_POINTS = 2048
        const val MAX_LOOPS = 4

        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun ease(t: Float) = 1 - (1 - t) * (1 - t)

        /** The nearer of two distances, run together smoothly where they are within [k] of each other. */
        fun blend(a: Float, b: Float, k: Float): Float {
            val h = max(k - abs(a - b), 0f) / k
            return min(a, b) - h * h * k / 4
        }
    }
}
