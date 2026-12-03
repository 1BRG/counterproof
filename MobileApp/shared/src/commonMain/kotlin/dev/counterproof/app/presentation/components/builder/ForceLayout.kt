package dev.counterproof.app.presentation.components.builder

import dev.counterproof.app.engine.probe.EdgeV
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A live, overdamped force-directed layout: the graph stays organic (nodes glide when an edge appears, neighbours sway
 * behind a dragged node) but never explodes, bounces or resets.
 *
 * ```text
 * L = comfortable edge length, from the canvas area per node
 * each step (dt <= 1/60 s):
 *     for every pair (u, v):   push apart with C / max(d, 2.2 r), fading to zero at 3 L   (C = 0.5 k L^2)
 *     for every edge (u, v):   Hooke spring k (d - L)
 *     for every node:          soft pull toward the centre, soft push out of the padding band
 *     a = F / (1 + degree)     (hubs are heavier, so a star stays as calm as a pair)
 *     every force scaled by an energy that an edit raises to 1 and that decays by 0.991 per step
 *     v = (v + a dt) * 0.84^(60 dt), |v| <= maxSpeed;  x += v dt, clamped inside the padding (that axis' v zeroed)
 *     sleep after a dozen steps in which no node moved faster than a fraction of L per second, or once the energy
 *     is spent
 * ```
 *
 * With velocity retention 0.84 per 1/60 s the viscous damping is about 10.5 / s, against a spring stiffness of 14 / s²
 * per unit mass: every mode is overdamped, so nodes ease into place without overshoot. Edits never re-place surviving
 * nodes; only [reset] (a preset or a new puzzle) and the very first graph start from the ring, and those run
 * [WARMUP_TICKS] steps headless so the graph opens already spread out. Nodes start on a circle in index order and new
 * nodes go to the most open of a fixed set of candidate spots, so the layout uses no randomness: two instances fed the
 * same calls produce the same positions, step for step.
 *
 * Positions live in [xs] / [ys] (primitive arrays the canvas reads in its draw phase); they and the scratch arrays are
 * reallocated only when the node count changes, so a [step] allocates nothing. The loop is quadratic per step, which is
 * fine up to [MAX_INTERACTIVE_NODES]; larger graphs are drawn view-only and never laid out.
 *
 * Not thread-safe: the editor drives it from the main thread (composition side effects, the frame loop and pointer
 * handlers).
 */
class ForceLayout {
    /** The node count. */
    var n: Int = 0
        private set

    /** Node x positions, `0 until n` valid (the array may be read in the draw phase; never resized mid-step). */
    var xs: FloatArray = FloatArray(0)
        private set

    /** Node y positions, `0 until n` valid. */
    var ys: FloatArray = FloatArray(0)
        private set

    private var vx = FloatArray(0)
    private var vy = FloatArray(0)
    private var fx = FloatArray(0)
    private var fy = FloatArray(0)
    private var pinned = BooleanArray(0)
    private var degree = IntArray(0)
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

    /** Steps run since creation (for tests and the frame counter). */
    var ticks: Long = 0L
        private set

    /** The node held under the pointer by [drag] (-1: none): pinned, and it neither pushes nor is pushed. */
    var dragged: Int = -1
        private set

    private var awake = false
    private var calmSteps = 0

    /**
     * How lively the layout is, `0..1`: every force is scaled by it. An edit raises it back to 1 and it decays by
     * [ENERGY_DECAY] per 1/60 s, so even a crowded graph that can never fully relax comes to rest within
     * [SETTLE_TICKS] steps of the last edit (as d3-force's alpha), while a held node keeps it at [DRAG_ENERGY] or more.
     */
    var energy: Float = 0f
        private set

    // Nodes placed on the initial ring that still owe their headless warm-up (run once the canvas has a size).
    private var warmupPending = false

    /** True while the layout still moves; it sleeps once every node has (nearly) come to rest. */
    val isAwake: Boolean get() = awake && n > 0 && width > 0f && height > 0f

    /** The fastest node speed of the last step, in px / s (for tests). */
    var lastMaxSpeed: Float = 0f
        private set

    /**
     * Sets the canvas size and the inner padding nodes stay within. Positions scale with the canvas (or, when the
     * previous canvas was empty, are placed on the initial ring and warmed up) and the layout wakes. Returns false when
     * unchanged.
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
            for (i in 0 until n) placeOnRing(i, n)
            if (n > 0) warmupPending = true
        }
        wake()
        runPendingWarmup()
        return true
    }

    /**
     * Sets the graph. Surviving nodes `0 until min(old, new)` keep their positions, velocities and pins; new nodes go to
     * the most open spot on the canvas, at rest (or, into an empty layout, onto the initial ring). Edges are copied
     * into primitive arrays. Wakes the layout and returns true when anything changed; returns false (and allocates
     * nothing) when the graph is the same.
     */
    fun setGraph(n: Int, edges: List<EdgeV>): Boolean {
        val count = n.coerceAtLeast(0)
        var changed = false
        if (count != this.n) {
            resize(count)
            changed = true
        }
        if (copyEdges(edges)) changed = true
        if (changed) {
            recountDegrees()
            wake()
            runPendingWarmup()
        }
        return changed
    }

    /**
     * Replaces the whole graph (a preset, Clear, or another puzzle): every node goes back to the initial ring, unpinned
     * and at rest, and the layout runs its headless warm-up so the new graph opens already spread out.
     */
    fun reset(n: Int, edges: List<EdgeV>) {
        val count = n.coerceAtLeast(0)
        this.n = 0
        dragged = -1
        resize(count)
        copyEdges(edges)
        recountDegrees()
        wake()
        runPendingWarmup()
    }

    /** Appends one node at `(x, y)`, pinned there and at rest (a node the user placed by tapping). */
    fun appendNode(x: Float, y: Float) {
        resize(n + 1, keepPrefix = true)
        recountDegrees()
        pin(n - 1, x, y)
    }

    /** Removes [node]; the nodes after it shift down one index (as the graph renumbers them) and keep their places. */
    fun removeNode(node: Int) {
        if (node !in 0 until n) return
        for (i in node until n - 1) {
            xs[i] = xs[i + 1]
            ys[i] = ys[i + 1]
            vx[i] = vx[i + 1]
            vy[i] = vy[i + 1]
            pinned[i] = pinned[i + 1]
        }
        dragged = when {
            dragged == node -> -1
            dragged > node -> dragged - 1
            else -> dragged
        }
        resize(n - 1, keepPrefix = true)
        recountDegrees()
        wake()
    }

    /** Moves [node] to `(x, y)` (clamped inside the padding) at rest, without pinning it, and wakes the layout. */
    fun moveTo(node: Int, x: Float, y: Float) {
        if (node !in 0 until n) return
        if (dragged == node) dragged = -1
        xs[node] = clampX(x)
        ys[node] = clampY(y)
        vx[node] = 0f
        vy[node] = 0f
        wake()
    }

    /** Moves [node] to `(x, y)` and pins it there: steps never move a pinned node. */
    fun pin(node: Int, x: Float, y: Float) {
        if (node !in 0 until n) return
        moveTo(node, x, y)
        pinned[node] = true
    }

    /**
     * Holds [node] at `(x, y)` (clamped inside the padding) during a drag, 1:1 under the pointer. It is pinned while
     * held and keeps the layout awake, so its neighbours sway after it along their springs; it neither pushes nor is
     * pushed, so a drop target does not flee from it. End the hold with [pin], [release], [moveTo] or [unpin].
     */
    fun drag(node: Int, x: Float, y: Float) {
        if (node !in 0 until n) return
        xs[node] = clampX(x)
        ys[node] = clampY(y)
        vx[node] = 0f
        vy[node] = 0f
        pinned[node] = true
        dragged = node
        wake()
    }

    /** Lets go of [node] where it is, unpinned and at rest: the springs and repulsion ease it into place. */
    fun release(node: Int) {
        if (node !in 0 until n) return
        if (dragged == node) dragged = -1
        vx[node] = 0f
        vy[node] = 0f
        pinned[node] = false
        wake()
    }

    fun unpin(node: Int) {
        if (node !in 0 until n) return
        if (dragged == node) dragged = -1
        pinned[node] = false
        wake()
    }

    fun isPinned(node: Int): Boolean = node in 0 until n && pinned[node]

    /** Wakes the layout so the next steps move it again. */
    fun wake() {
        awake = true
        calmSteps = 0
        energy = 1f
    }

    /** The node nearest `(x, y)` within [radius], or -1. */
    fun nodeAt(x: Float, y: Float, radius: Float): Int = GraphEditorMath.nodeAt(xs, ys, n, x, y, radius)

    /** The comfortable edge length for the current canvas and node count, in px. */
    fun idealLength(): Float {
        val count = max(n, 1)
        val usableW = max(hi(width) - lo(width), 1f)
        val usableH = max(hi(height) - lo(height), 1f)
        val base = LENGTH_FACTOR * sqrt(usableW * usableH / count)
        val floor = nodeRadius() * MIN_LENGTH_RADII
        val ceiling = max(min(usableW, usableH) * MAX_LENGTH_SHARE, 1f)
        return max(min(max(base, floor), ceiling), 1f)
    }

    /**
     * One step of [dt] seconds (clamped to `0..`[MAX_DT], so a stalled frame never kicks the velocities). Returns
     * whether the layout is still awake afterwards. Allocates nothing.
     */
    fun step(dt: Float = FIXED_DT): Boolean {
        if (!isAwake) return false
        val h = if (dt.isFinite()) dt.coerceIn(0f, MAX_DT) else FIXED_DT
        if (h <= 0f) return true
        val count = n
        val held = dragged
        val len = idealLength()
        val r = nodeRadius()
        val floor = r * MIN_DISTANCE_RADII
        val cut = len * REPULSION_RANGE
        if (held >= 0) energy = max(energy, DRAG_ENERGY)
        val alpha = energy
        val repulsion = REPULSION_FACTOR * SPRING * len * len * alpha
        val spring = SPRING * alpha
        val gravity = GRAVITY * alpha
        val wall = WALL * alpha
        val cx = width / 2f
        val cy = height / 2f
        for (i in 0 until count) {
            fx[i] = 0f
            fy[i] = 0f
        }
        // Repulsion between every pair, inverse-distance with a floor, fading out at `cut`.
        for (u in 0 until count) {
            if (u == held) continue
            for (v in u + 1 until count) {
                if (v == held) continue
                var dx = xs[u] - xs[v]
                var dy = ys[u] - ys[v]
                var d2 = dx * dx + dy * dy
                if (d2 >= cut * cut) continue
                if (d2 < COINCIDENT * COINCIDENT) {
                    // Coincident points: a fixed, index-based direction keeps the push deterministic.
                    dx = (u - v).toFloat()
                    dy = 1f
                    d2 = dx * dx + dy * dy
                }
                val d = sqrt(d2)
                val fade = (1f - d / cut).let { it * it }
                val f = repulsion / max(d, floor) * fade / d // magnitude along the unit vector (dx / d)
                fx[u] += dx * f
                fy[u] += dy * f
                fx[v] -= dx * f
                fy[v] -= dy * f
            }
        }
        // A Hooke spring along every edge toward the comfortable length.
        for (e in 0 until edgeCount) {
            val u = edgeU[e]
            val v = edgeV[e]
            if (u == v || u !in 0 until count || v !in 0 until count) continue
            val dx = xs[v] - xs[u]
            val dy = ys[v] - ys[u]
            val d = sqrt(dx * dx + dy * dy)
            if (d < COINCIDENT) continue
            val f = spring * (d - len) / d
            fx[u] += dx * f
            fy[u] += dy * f
            fx[v] -= dx * f
            fy[v] -= dy * f
        }
        // Integrate: soft centring and margins, heavier hubs, viscous damping and a speed cap.
        val retain = DAMPING.pow(h * 60f)
        val maxSpeed = max(width, height) * MAX_SPEED_FACTOR
        val band = r * SOFT_BAND_RADII
        val left = lo(width)
        val right = hi(width)
        val top = lo(height)
        val bottom = hi(height)
        var fastest = 0f
        for (i in 0 until count) {
            if (pinned[i]) {
                vx[i] = 0f
                vy[i] = 0f
                continue
            }
            val mass = 1f + degree[i]
            var ax = fx[i] / mass + (cx - xs[i]) * gravity
            var ay = fy[i] / mass + (cy - ys[i]) * gravity
            ax += wall * (softPush(xs[i] - left, band) - softPush(right - xs[i], band))
            ay += wall * (softPush(ys[i] - top, band) - softPush(bottom - ys[i], band))
            var nvx = (vx[i] + ax * h) * retain
            var nvy = (vy[i] + ay * h) * retain
            if (!nvx.isFinite() || !nvy.isFinite()) {
                nvx = 0f
                nvy = 0f
            }
            val speed = sqrt(nvx * nvx + nvy * nvy)
            if (speed > maxSpeed) {
                val s = maxSpeed / speed
                nvx *= s
                nvy *= s
            }
            val nx = xs[i] + nvx * h
            val ny = ys[i] + nvy * h
            // Against a wall the node stops on that axis: no bounce.
            if (nx < left || nx > right) nvx = 0f
            if (ny < top || ny > bottom) nvy = 0f
            xs[i] = clampX(nx)
            ys[i] = clampY(ny)
            vx[i] = nvx
            vy[i] = nvy
            fastest = max(fastest, sqrt(nvx * nvx + nvy * nvy))
        }
        lastMaxSpeed = fastest
        ticks++
        energy *= ENERGY_DECAY.pow(h * 60f)
        // A held node keeps the layout awake: its neighbours must keep following the pointer.
        if (held >= 0) {
            calmSteps = 0
        } else if (fastest < len * SLEEP_SPEED_FACTOR) {
            calmSteps++
            if (calmSteps >= CALM_STEPS) awake = false
        } else {
            calmSteps = 0
        }
        if (held < 0 && energy < MIN_ENERGY) awake = false
        if (!awake) {
            for (i in 0 until count) {
                vx[i] = 0f
                vy[i] = 0f
            }
        }
        return isAwake
    }

    /** Runs fixed steps until the layout sleeps or [maxTicks] have run; returns the steps run. */
    fun settle(maxTicks: Int = SETTLE_TICKS): Int {
        var run = 0
        while (run < maxTicks && isAwake) {
            step(FIXED_DT)
            run++
        }
        return run
    }

    private fun runPendingWarmup() {
        if (!warmupPending || n == 0 || width <= 0f || height <= 0f) return
        warmupPending = false
        var run = 0
        while (run < WARMUP_TICKS && isAwake) {
            step(FIXED_DT)
            run++
        }
    }

    private fun copyEdges(edges: List<EdgeV>): Boolean {
        var changed = false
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
        return changed
    }

    private fun recountDegrees() {
        if (degree.size != n) degree = IntArray(n) else degree.fill(0)
        for (e in 0 until edgeCount) {
            val u = edgeU[e]
            val v = edgeV[e]
            if (u == v || u !in 0 until n || v !in 0 until n) continue
            degree[u]++
            degree[v]++
        }
    }

    private fun resize(count: Int, keepPrefix: Boolean = false) {
        val old = n
        val keep = min(old, count)
        val nxs = FloatArray(count)
        val nys = FloatArray(count)
        val nvx = FloatArray(count)
        val nvy = FloatArray(count)
        val npin = BooleanArray(count)
        xs.copyInto(nxs, 0, 0, keep)
        ys.copyInto(nys, 0, 0, keep)
        vx.copyInto(nvx, 0, 0, keep)
        vy.copyInto(nvy, 0, 0, keep)
        pinned.copyInto(npin, 0, 0, keep)
        xs = nxs
        ys = nys
        vx = nvx
        vy = nvy
        pinned = npin
        fx = FloatArray(count)
        fy = FloatArray(count)
        degree = IntArray(count)
        n = count
        if (dragged >= count) dragged = -1
        if (keepPrefix) return
        if (old == 0) {
            // A fresh layout: the whole graph on the ring, warmed up as soon as the canvas has a size.
            for (i in 0 until count) placeOnRing(i, count)
            if (count > 0) warmupPending = true
        } else {
            for (i in keep until count) placeInOpenSpot(i)
        }
    }

    private fun placeOnRing(i: Int, count: Int) {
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

    /**
     * Puts node [i] at rest on the candidate spot farthest from nodes `0 until i`: the centre first, then rings of
     * [SPAWN_ANGLES] spots at growing radii (a fixed order, so the choice is deterministic). Stops early at a spot a
     * comfortable edge length clear of every node.
     */
    private fun placeInOpenSpot(i: Int) {
        val cx = width / 2f
        val cy = height / 2f
        val len = idealLength()
        var bestX = clampX(cx)
        var bestY = clampY(cy)
        var bestGap = gapAt(bestX, bestY, i)
        if (bestGap < len) {
            val reach = max(width, height)
            var ring = 1
            search@ while (ring <= SPAWN_RINGS) {
                val radius = reach * ring / (2f * SPAWN_RINGS)
                for (k in 0 until SPAWN_ANGLES) {
                    // Each ring is turned half a step from the last, so the candidates do not line up.
                    val a = -PI / 2.0 + 2.0 * PI * (k + 0.5 * (ring % 2)) / SPAWN_ANGLES
                    val x = clampX(cx + radius * cos(a).toFloat())
                    val y = clampY(cy + radius * sin(a).toFloat())
                    val gap = gapAt(x, y, i)
                    if (gap > bestGap) {
                        bestGap = gap
                        bestX = x
                        bestY = y
                        if (gap >= len) break@search
                    }
                }
                ring++
            }
        }
        xs[i] = bestX
        ys[i] = bestY
        vx[i] = 0f
        vy[i] = 0f
        pinned[i] = false
    }

    /** The distance from `(x, y)` to the nearest of nodes `0 until upTo` (infinite when there are none). */
    private fun gapAt(x: Float, y: Float, upTo: Int): Float {
        var best = Float.POSITIVE_INFINITY
        for (j in 0 until upTo) {
            val dx = xs[j] - x
            val dy = ys[j] - y
            best = min(best, sqrt(dx * dx + dy * dy))
        }
        return best
    }

    private fun nodeRadius(): Float = padding * NODE_RADIUS_PER_PADDING

    // Inner bounds that never form an empty range, even when the canvas is smaller than twice the padding.
    private fun lo(size: Float): Float = min(padding, size / 2f)
    private fun hi(size: Float): Float = max(size - padding, lo(size))
    private fun clampX(x: Float): Float = clampTo(x, lo(width), hi(width))
    private fun clampY(y: Float): Float = clampTo(y, lo(height), hi(height))

    companion object {
        /** Graphs (and trees) above this many nodes are drawn view-only: no physics, no gestures. */
        const val MAX_INTERACTIVE_NODES = 64

        /** The fixed step [settle] and the warm-up use, and the most any one [step] advances. */
        const val FIXED_DT = 1f / 60f
        const val MAX_DT = 0.02f

        /** Velocity kept per 1/60 s step: strong viscous damping, so every mode is overdamped. */
        const val DAMPING = 0.84f

        /** Edge spring stiffness, per second squared per unit mass. */
        const val SPRING = 14f

        /** Pair repulsion `C = REPULSION_FACTOR * SPRING * L^2`, so a lone edge rests a little longer than `L`. */
        const val REPULSION_FACTOR = 0.5f

        /** Repulsion fades to nothing at this many edge lengths. */
        const val REPULSION_RANGE = 3f

        /** The soft pull toward the canvas centre, per second squared. */
        const val GRAVITY = 1.2f

        /** The soft push out of the band just inside the padding, per second squared. */
        const val WALL = 24f

        /** Energy kept per 1/60 s step (a half-life of about 1.3 s), the floor under which it sleeps, and a drag's. */
        const val ENERGY_DECAY = 0.991f
        const val MIN_ENERGY = 0.005f
        const val DRAG_ENERGY = 0.3f

        const val SETTLE_TICKS = 600
        const val WARMUP_TICKS = 110
        const val CALM_STEPS = 12

        /** Asleep once no node moves faster than this many edge lengths per second (for [CALM_STEPS] steps). */
        const val SLEEP_SPEED_FACTOR = 0.02f
        const val MAX_SPEED_FACTOR = 1.2f

        /** A node's radius as a share of the padding (13 dp nodes in 24 dp padding). */
        const val NODE_RADIUS_PER_PADDING = 13f / 24f
        private const val MIN_DISTANCE_RADII = 2.2f
        private const val MIN_LENGTH_RADII = 2.6f
        private const val MAX_LENGTH_SHARE = 0.45f
        private const val LENGTH_FACTOR = 0.7f
        private const val SOFT_BAND_RADII = 1.5f
        private const val COINCIDENT = 0.01f
        private const val SPAWN_RINGS = 4
        private const val SPAWN_ANGLES = 12

        private fun sanitize(v: Float): Float = if (v.isFinite() && v > 0f) v else 0f

        /** How far a node sits inside the soft band of width [band] at [inset] from the wall (0 outside the band). */
        private fun softPush(inset: Float, band: Float): Float = if (band <= 0f || inset >= band) 0f else band - max(inset, 0f)

        internal fun clampTo(v: Float, lo: Float, hi: Float): Float = when {
            !v.isFinite() -> lo
            v < lo -> lo
            v > hi -> hi
            else -> v
        }
    }
}
