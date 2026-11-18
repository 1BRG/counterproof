package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.proximity.AtomSnapshot
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.RunResult
import dev.counterproof.app.engine.vm.TrapInfo
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.trace.StepLog
import dev.counterproof.app.engine.vm.trace.TraceHash

/** A lane's canonical result bytes ([ProbeCodec] form); equality by content. */
class Canon(val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean = other is Canon && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    /** The printable value: `3`, `[1, 2]`, `"ab"`, ... */
    val text: String get() = ProbeCodec.render(bytes)

    val hex: String get() = StableHash.hex(bytes)

    override fun toString(): String = text
}

/** What one lane did with one probe (blueprint Section 4.3). */
data class LaneRun(
    val lane: Int,
    val result: Canon?,
    val trap: TrapInfo?,
    val fuel: Long,
    val steps: Long,
    val atoms: AtomSnapshot?,
    val traceHash: TraceHash?,
    val log: StepLog?,
) {
    val trapped: Boolean get() = trap != null

    /** The rendered result, or `trap <Kind>`. */
    val valueText: String get() = result?.text ?: "trap ${trap?.kind}"

    /** True when the lane trapped with [kind]. */
    fun trappedWith(kind: TrapKind): Boolean = trap?.kind == kind

    companion object {
        /** Wraps a VM result; [keepAtoms] copies its atom stats into an [AtomSnapshot] (needed when they are reused). */
        fun of(lane: Int, r: RunResult, keepAtoms: Boolean = true): LaneRun = LaneRun(
            lane = lane,
            result = r.value?.let { Canon(it) },
            trap = r.trap,
            fuel = r.fuel,
            steps = r.steps,
            atoms = if (keepAtoms) r.atomStats?.let { AtomSnapshot.of(it) } else null,
            traceHash = r.traceHash,
            log = r.log,
        )
    }
}
