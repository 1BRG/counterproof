package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.util.StableHash

/**
 * Per-step record of a run: `siteAt[k]` is the site of step `k` and `eventHashAt[k]` mixes that statement's
 * fingerprint with every location and value written during the step. [truncated] is true when the run exceeded
 * [StepLogRecorder.DEFAULT_LIMIT] steps and later steps were not recorded.
 */
class StepLog(val siteAt: IntArray, val eventHashAt: LongArray, val truncated: Boolean) {
    val size: Int get() = siteAt.size
}

/** Builds a [StepLog] while the VM runs (amortised growth, no per-step allocation). */
class StepLogRecorder(private val limit: Int = DEFAULT_LIMIT) {
    private var sites = IntArray(256)
    private var events = LongArray(256)
    private var count = 0
    private var open = false
    private var truncated = false

    fun step(siteId: Int, fingerprint: Long) {
        if (count >= limit) {
            truncated = true
            open = false
            return
        }
        if (count == sites.size) {
            sites = sites.copyOf(count * 2)
            events = events.copyOf(count * 2)
        }
        sites[count] = siteId
        events[count] = fingerprint
        count++
        open = true
    }

    fun write(location: Long, value: Long) {
        if (!open) return
        val i = count - 1
        events[i] = mix(mix(events[i], location), value)
    }

    fun build(): StepLog = StepLog(sites.copyOf(count), events.copyOf(count), truncated)

    companion object {
        const val DEFAULT_LIMIT = 200_000

        private fun mix(h: Long, x: Long): Long {
            val z = (h xor x) * StableHash.PRIME
            return z xor (z ushr 29)
        }
    }
}
