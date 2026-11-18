package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.slice.BackwardSlicer
import dev.counterproof.app.engine.slice.DependenceGraph
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.engine.vm.trace.DepRecorder
import dev.counterproof.app.engine.vm.trace.KeyframeRing
import dev.counterproof.app.engine.vm.trace.LaneTrace
import dev.counterproof.app.engine.vm.trace.StepLog
import dev.counterproof.app.engine.vm.trace.StepSnapshot

/**
 * One lane recorded at `RecordLevel.Forensic` (blueprint Sections 3.2 and 4.4).
 *
 * - [run]: the lane's result, identical (fuel, steps, value, trace hash) to an unrecorded run with the same fuel.
 * - [log]: the forensic step log while [scrubbable] (each event hash mixes the statement fingerprint with what the
 *   statement wrote, see `FirstDivergence`), else the VM's own, possibly truncated, log.
 * - [ring], [graph], [defaultSlice]: keyframes, dependence graph and the slice from [criterion]; null when the run is
 *   not scrubbable (over 200,000 steps or 16,384 heap cells: the UI suggests reducing the witness first).
 * - [lineCounts]: executions per statement line (always recorded); [lineHeat]: the same scaled to `0..1` by the
 *   busiest line, one entry per source line (`lineHeat[line - 1]`).
 *
 * Immutable and safe to share across threads: [seek] restores a keyframe into a fresh state each time.
 */
class RecordedLane internal constructor(
    val lane: Int,
    val run: LaneRun,
    internal val trace: LaneTrace,
    val lineHeat: List<Float>,
    /**
     * The step [defaultSlice] starts from: the trapping step of a trapped run, else the lane's first diverging step of a
     * `Split.State`, else the step that produced `solve`'s return value.
     */
    val criterion: Int,
) {
    val chunk: Chunk get() = trace.chunk
    val log: StepLog get() = trace.log
    val ring: KeyframeRing? get() = trace.ring
    val graph: DependenceGraph? get() = trace.forensic?.graph
    val lineCounts: Map<Int, Int> get() = trace.lineCounts
    val scrubbable: Boolean get() = trace.scrubbable
    val steps: Long get() = run.steps

    val defaultSlice: Slice? = graph?.let { BackwardSlicer.slice(it, trace.log, chunk.sites, criterion) }

    /** The state at the end of [step] (clamped to `0..steps`); null when the run is not scrubbable. */
    fun seek(step: Long): StepSnapshot? = trace.snapshot(step)

    /** The backward slice from [criterion] (a 1-based step); null when not scrubbable or out of range. */
    fun slice(criterion: Int): Slice? {
        val g = graph ?: return null
        if (criterion < 1 || criterion > g.steps) return null
        return BackwardSlicer.slice(g, trace.log, chunk.sites, criterion)
    }

    /**
     * The 1-based steps (ascending) whose attributed writes store to a local named [name] in any frame; empty when the
     * run is not scrubbable. Feeds the timeline's write markers for a hovered variable.
     */
    fun localWriteSteps(name: String): LongArray {
        val forensic = trace.forensic ?: return LongArray(0)
        val flow = trace.flow
        val out = ArrayList<Long>()
        for (k in 1..forensic.steps) {
            for (w in forensic.writesOf(k)) {
                if (w.locationClass != LOCAL_CLASS || w.pc < 0) continue
                if (flow.localStoredAt(flow.functionOf(w.pc), w.slot, w.pc)?.name == name) {
                    out += k.toLong()
                    break
                }
            }
        }
        return out.toLongArray()
    }

    internal fun withCriterion(step: Int): RecordedLane = RecordedLane(lane, run, trace, lineHeat, step)

    override fun toString(): String = "RecordedLane($lane, ${run.valueText}, steps=$steps, scrubbable=$scrubbable)"

    internal companion object {
        private val LOCAL_CLASS = (DepRecorder.LOC_LOCAL ushr 56).toInt()

        fun of(lane: Int, trace: LaneTrace, sourceLines: Int): RecordedLane {
            val counts = trace.lineCounts
            val max = counts.values.maxOrNull() ?: 0
            val size = maxOf(sourceLines, counts.keys.maxOrNull() ?: 0)
            val heat = List(size) { i -> if (max == 0) 0f else (counts[i + 1] ?: 0).toFloat() / max }
            return RecordedLane(lane, LaneRun.of(lane, trace.result), trace, heat, trace.forensic?.graph?.defaultCriterion ?: 0)
        }
    }
}

/**
 * A probe recorded forensically on some lanes ([BenchEngine.record]).
 *
 * - [contract]: the admission verdict; on a violation, [lanes] is empty.
 * - [alignedPairs]: every pair `(a, b)` with `a < b` of recorded lanes whose statements are similar enough to compare
 *   step by step (`TraceAlignment`).
 * - [firstDivergence]: where the claim's pair of lanes (Refute: Suspect and Reference; Lineage and Arbitrate: the
 *   first aligned pair that separates, else the first aligned pair) first wrote different values or took different
 *   branches; null when that pair is unaligned, unscrubbable, or never diverges.
 * - [split]: the split of the recorded lanes as `BenchEngine.run` would detect it.
 */
class RecordedRun(
    val case: CompiledCase,
    val probe: Probe,
    val contract: ContractResult,
    val lanes: List<RecordedLane>,
    val alignedPairs: Set<Pair<Int, Int>>,
    val firstDivergence: Split.State?,
    val split: Split?,
) {
    val valid: Boolean get() = contract is ContractResult.Ok

    fun lane(index: Int): RecordedLane? = lanes.firstOrNull { it.lane == index }
}
