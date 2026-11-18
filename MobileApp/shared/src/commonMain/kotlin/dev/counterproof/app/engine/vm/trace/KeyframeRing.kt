package dev.counterproof.app.engine.vm.trace

/**
 * At most [capacity] keyframes (blueprint Section 3.2). Recording starts with one keyframe every [interval] = 64 steps,
 * beginning with step 0; when the ring fills, every second keyframe is dropped (indices 0, 2, 4, ... are kept) and the
 * interval doubles. The result depends only on the step count, never exceeds [capacity] copies, and keeps the
 * keyframes evenly spaced, so a seek replays at most one interval of statements.
 */
class KeyframeRing(val capacity: Int = MAX_KEYFRAMES, initialInterval: Long = INITIAL_INTERVAL) {
    init {
        require(capacity >= 2) { "capacity must be at least 2" }
        require(initialInterval >= 1) { "interval must be positive" }
    }

    private val frames = ArrayList<Keyframe>()

    var interval: Long = initialInterval
        private set

    /** The step of the next keyframe wanted. */
    var nextStep: Long = 0
        private set

    val size: Int get() = frames.size

    val keyframes: List<Keyframe> get() = frames

    operator fun get(index: Int): Keyframe = frames[index]

    /** Appends [keyframe] (steps must increase); decimates when the ring is full. */
    fun add(keyframe: Keyframe) {
        require(frames.isEmpty() || keyframe.step > frames.last().step) { "Keyframes must be added in step order" }
        frames += keyframe
        if (frames.size >= capacity) {
            var w = 0
            for (r in frames.indices step 2) frames[w++] = frames[r]
            while (frames.size > w) frames.removeAt(frames.size - 1)
            interval *= 2
        }
        nextStep = (keyframe.step / interval + 1) * interval
    }

    /** The latest keyframe with `step <= targetStep`, or null. */
    fun floor(targetStep: Long): Keyframe? {
        var lo = 0
        var hi = frames.size - 1
        var best: Keyframe? = null
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].step <= targetStep) {
                best = frames[mid]
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return best
    }

    companion object {
        const val MAX_KEYFRAMES = 256
        const val INITIAL_INTERVAL = 64L
    }
}
