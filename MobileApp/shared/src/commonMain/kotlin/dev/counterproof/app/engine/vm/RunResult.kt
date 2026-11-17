package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.vm.trace.StepLog
import dev.counterproof.app.engine.vm.trace.TraceHash

/**
 * The outcome of one run. Exactly one of [value] (canonical result bytes, see [ProbeCodec]) and [trap] is non-null.
 * [atomStats] is set when `trackAtoms`, [traceHash] when `hash`, [log] when `record != None`.
 */
class RunResult(
    val value: ByteArray?,
    val trap: TrapInfo?,
    val fuel: Long,
    val steps: Long,
    val atomStats: AtomStats?,
    val traceHash: TraceHash?,
    val log: StepLog?,
) {
    val trapped: Boolean get() = trap != null

    /** The rendered value (`3`, `[1, 2]`, ...) or `trap <Kind>`. */
    val valueText: String get() = value?.let { ProbeCodec.render(it) } ?: "trap ${trap?.kind}"

    /** Lanes agree when both return byte-equal values or both trap with the same kind. */
    fun sameOutcome(other: RunResult): Boolean {
        val t = trap
        val v = value
        return when {
            t != null -> other.trap?.kind == t.kind
            other.trap != null || v == null -> false
            else -> v.contentEquals(other.value)
        }
    }
}
