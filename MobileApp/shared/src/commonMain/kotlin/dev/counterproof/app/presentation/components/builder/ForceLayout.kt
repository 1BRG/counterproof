package dev.counterproof.app.presentation.components.builder

import dev.counterproof.app.engine.probe.EdgeV
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fruchterman-Reingold, run incrementally (blueprint Section 7.2). Nodes start on a circle in index order, so the
 * layout uses no randomness: two instances fed the same bounds and graph produce the same positions, tick for tick.
 *
 * ```text
 * k = 0.9 * sqrt(area / n)
 * each tick:
 *     for every pair (u, v):   push apart along u - v with force k^2 / d
 *     for every edge (u, v):   pull together with force d^2 / k
 *     for every node:          pull toward the centre with force 0.02 * d
 *     move each unpinned node by its net force, capped at temperature T
 *     T = T * 0.95;  sleep when T < 0.5
 * ```
 *
 * Positions live in [xs] / [ys] (primitive arrays the canvas reads in its draw phase); they and the force scratch
 * arrays are reallocated only when the node count changes, so a [step] allocates nothing. The loop is quadratic per
 * tick, which is fine up to [MAX_INTERACTIVE_NODES]; larger graphs are drawn view-only and never laid out.
 *
 * Not thread-safe: the editor drives it from the main thread (composition side effects, the frame loop and pointer
 * handlers).
 */
class ForceLayout {
    /** The node count. */
    var n: Int = 0
        private set

    /** Node x positions, `0 until n` valid (the array may be read in the draw phase; never resized mid-tick). */
    var xs: FloatArray = FloatArray(0)
        private set

    /** Node y positions, `0 until n` valid. */
    var ys: FloatArray = FloatArray(0)
        private set

    private var fx = FloatArray(0)
    private var fy = FloatArray(0)
    private var pinned = BooleanArray(0)
    private var edgeU = IntArray(0)
    private var edgeV = IntArray(0)

    /** The number of edges the layout pulls along (self-loops included, but they exert no force). */
    var edgeCount: Int = 0
        private set

    var width: Float = 0f
        private set
    var height: Float = 0f
        private set
    var padding: Float = 0f
        private set

    /** The current temperature: the most any node may move in one tick. */
    var temperature: Float = 0f
        private set

    /** Ticks run since creation (for tests and the frame counter). */
    var ticks: Long = 0L
        private set

    /** True while the layout still moves; it sleeps once the temperature falls under [SLEEP_TEMPERATURE]. */
    val isAwake: Boolean get() = n > 0 && temperature >= SLEEP_TEMPERATURE

    /**
     * Sets the canvas size and the inner padding nodes stay within. Positions scale with the canvas (or, when the
     * previous canvas was empty, are placed on the initial circle) and the layout wakes. Returns false when unchanged.
     */
    fun setBounds(width: Float, height: Float, padding: Float): Boolean {
        val w = sanitize(width)
        val h = sanitize(height)
        val p = sanitize(padding)
        if (w == this.width && h == this.height && p == this.padding) return false
        val oldW = this.width
        val oldH = this.height
        this.width = w
        this.height = h
        this.padding = p
        if (oldW > 0f && oldH > 0f) {
            val sx = w / oldW
            val sy = h / oldH
            for (i in 0 until n) {
                xs[i] = clampX(xs[i] * sx)
                ys[i] = clampY(ys[i] * sy)
            }
        } else {
            for (i in 0 until n) placeOnCircle(i, n)
        }
        wake()
        return true
    }

    /**
     * Sets the graph. Surviving nodes `0 until min(old, new)` keep their positions and pins; new nodes go to their
     * places on the initial circle. Edges are copied into primitive arrays. Wakes the layout and returns true when
     * anything changed; returns false (and allocates nothing) when the graph is the same.
     */
    fun setGraph(n: Int, edges: List<EdgeV>): Boolean {
        val count = n.coerceAtLeast(0)
        var changed = false
        if (count != this.n) {
            resize(count)
            changed = true
        }
        if (edges.size != edgeCount) {
            edgeU = IntArray(edges.size)
            edgeV = IntArray(edges.size)
            edgeCount = edges.size
            changed = true
        }
        for (i in edges.indices) {
            val e = edges[i]
            if (edgeU[i] != e.u || edgeV[i] != e.v) {
                edgeU[i] = e.u
                edgeV[i] = e.v
                changed = true
            }
        }
        if (changed) wake()
        return changed
    }

    /** Appends one node at `(x, y)`, pinned there (a node the user placed by tapping). */
    fun appendNode(x: Float, y: Float) {
        resize(n + 1)
        pin(n - 1, x, y)
    }

    /** Removes [node]; the nodes after it shift down one index (as the graph renumbers them) and keep their places. */
    fun removeNode(node: Int) {
        if (node !in 0 until n) return
        for (i in node until n - 1) {
            xs[i] = xs[i + 1]
            ys[i] = ys[i + 1]
            pinned[i] = pinned[i + 1]
        }
        resize(n - 1, keepPrefix = true)
        wake()
    }

    /** Moves [node] to `(x, y)` (clamped inside the padding) without pinning it, and wakes the layout. */
    fun moveTo(node: Int, x: Float, y: Float) {
        if (node !in 0 until n) return
        xs[node] = clampX(x)
        ys[node] = clampY(y)
        wake()
    }

    /** Moves [node] to `(x, y)` and pins it there: ticks never move a pinned node. */
    fun pin(node: Int, x: Float, y: Float) {
        if (node !in 0 until n) return
        moveTo(node, x, y)
        pinned[node] = true
    }

    /**
     * Holds [node] at `(x, y)` during a drag: pinned there, but the layout is not woken, so the other nodes stay still
     * under the pointer (a drop target must not flee). Call [wake] (or [pin]) when the drag ends.
     */
    fun drag(node: Int, x: Float, y: Float) {
        if (node !in 0 until n) return
        xs[node] = clampX(x)
        ys[node] = clampY(y)
        pinned[node] = true
    }

    fun unpin(node: Int) {
        if (node !in 0 until n) return
        pinned[node] = false
        wake()
    }

    fun isPinned(node: Int): Boolean = node in 0 until n && pinned[node]

    /** Raises the temperature back to the starting value for the current canvas. */
    fun wake() {
        temperature = max(temperature, startTemperature())
    }

    /** The node nearest `(x, y)` within [radius], or -1. */
    fun nodeAt(x: Float, y: Float, radius: Float): Int = GraphEditorMath.nodeAt(xs, ys, n, x, y, radius)

    /** One tick. Returns whether the layout is still awake afterwards. Allocates nothing. */
    fun step(): Boolean {
        if (!isAwake) return false
        val count = n
        val left = lo(width)
        val top = lo(height)
        val usableW = max(hi(width) - left, 1f)
        val usableH = max(hi(height) - top, 1f)
        val k = max(K_FACTOR * sqrt(usableW * usableH / count), MIN_K)
        val k2 = k * k
        val cx = width / 2f
        val cy = height / 2f
        for (i in 0 until count) {
            fx[i] = 0f
            fy[i] = 0f
        }
        // Repulsion between every pair.
        for (u in 0 until count) {
            for (v in u + 1 until count) {
                var dx = xs[u] - xs[v]
                var dy = ys[u] - ys[v]
                var d2 = dx * dx + dy * dy
                if (d2 < MIN_DISTANCE * MIN_DISTANCE) {
                    // Coincident points: a fixed, index-based nudge keeps d > 0 and the result deterministic.
                    dx = (u - v) * MIN_DISTANCE
                    dy = MIN_DISTANCE
                    d2 = dx * dx + dy * dy
                }
                val d = sqrt(d2)
                val f = k2 / d / d // (k^2 / d) along the unit vector (dx / d)
                fx[u] += dx * f
                fy[u] += dy * f
                fx[v] -= dx * f
                fy[v] -= dy * f
            }
        }
        // Attraction along every edge.
        for (e in 0 until edgeCount) {
            val u = edgeU[e]
            val v = edgeV[e]
            if (u == v || u !in 0 until count || v !in 0 until count) continue
            val dx = xs[u] - xs[v]
            val dy = ys[u] - ys[v]
            val d = sqrt(dx * dx + dy * dy)
            if (d < MIN_DISTANCE) continue
            val f = d / k // (d^2 / k) along the unit vector (dx / d)
            fx[u] -= dx * f
            fy[u] -= dy * f
            fx[v] += dx * f
            fy[v] += dy * f
        }
        // Gravity toward the centre, then the capped move.
        val t = temperature
        for (i in 0 until count) {
            if (pinned[i]) continue
            val gx = fx[i] + (cx - xs[i]) * GRAVITY
            val gy = fy[i] + (cy - ys[i]) * GRAVITY
            val len = sqrt(gx * gx + gy * gy)
            if (len <= 0f || !len.isFinite()) continue
            val s = min(len, t) / len
            xs[i] = clampX(xs[i] + gx * s)
            ys[i] = clampY(ys[i] + gy * s)
        }
        temperature = t * COOLING
        ticks++
        return isAwake
    }

    /** Runs ticks until the layout sleeps or [maxTicks] have run; returns the ticks run. */
    fun settle(maxTicks: Int = SETTLE_TICKS): Int {
        var run = 0
        while (run < maxTicks && isAwake) {
            step()
            run++
        }
        return run
    }

    private fun resize(count: Int, keepPrefix: Boolean = false) {
        val old = n
        val nxs = FloatArray(count)
        val nys = FloatArray(count)
        val npin = BooleanArray(count)
        val keep = min(old, count)
        xs.copyInto(nxs, 0, 0, keep)
        ys.copyInto(nys, 0, 0, keep)
        pinned.copyInto(npin, 0, 0, keep)
        xs = nxs
        ys = nys
        pinned = npin
        fx = FloatArray(count)
        fy = FloatArray(count)
        n = count
        if (!keepPrefix) for (i in keep until count) placeOnCircle(i, count)
    }

    private fun placeOnCircle(i: Int, count: Int) {
        val cx = width / 2f
        val cy = height / 2f
        if (count <= 1) {
            xs[i] = clampX(cx)
            ys[i] = clampY(cy)
            return
        }
        val r = max(0f, min(width, height) / 2f - padding)
        val a = -PI / 2.0 + 2.0 * PI * i / count
        xs[i] = clampX(cx + r * cos(a).toFloat())
        ys[i] = clampY(cy + r * sin(a).toFloat())
    }

    private fun startTemperature(): Float = max(max(width, height) / 10f, 1f)

    // Inner bounds that never form an empty range, even when the canvas is smaller than twice the padding.
    private fun lo(size: Float): Float = min(padding, size / 2f)
    private fun hi(size: Float): Float = max(size - padding, lo(size))
    private fun clampX(x: Float): Float = clampTo(x, lo(width), hi(width))
    private fun clampY(y: Float): Float = clampTo(y, lo(height), hi(height))

    companion object {
        /** Graphs (and trees) above this many nodes are drawn view-only: no physics, no gestures. */
        const val MAX_INTERACTIVE_NODES = 64
        const val SLEEP_TEMPERATURE = 0.5f
        const val COOLING = 0.95f
        const val GRAVITY = 0.02f
        const val K_FACTOR = 0.9f
        const val SETTLE_TICKS = 600
        private const val MIN_K = 1f
        private const val MIN_DISTANCE = 0.01f

        private fun sanitize(v: Float): Float = if (v.isFinite() && v > 0f) v else 0f

        internal fun clampTo(v: Float, lo: Float, hi: Float): Float = when {
            !v.isFinite() -> lo
            v < lo -> lo
            v > hi -> hi
            else -> v
        }
    }
}
