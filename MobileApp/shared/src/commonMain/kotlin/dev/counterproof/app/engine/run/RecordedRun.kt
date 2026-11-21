package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.slice.BackwardSlicer
import dev.counterproof.app.engine.slice.DependenceGraph
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.engine.slice.WatchRef
import dev.counterproof.app.engine.util.Bits
import dev.counterproof.app.engine.vm.HeapObject
import dev.counterproof.app.engine.vm.trace.ChunkFlow
import dev.counterproof.app.engine.vm.trace.DepRecorder
import dev.counterproof.app.engine.vm.trace.ForensicTrace
import dev.counterproof.app.engine.vm.trace.KeyframeRing
import dev.counterproof.app.engine.vm.trace.LaneTrace
import dev.counterproof.app.engine.vm.trace.RecordedWrite
import dev.counterproof.app.engine.vm.trace.StepLog
import dev.counterproof.app.engine.vm.trace.StepSnapshot
import dev.counterproof.app.engine.vm.trace.ValueFormat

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

    /**
     * The last [limit] writes (ascending by step, at most one per step: the step's final write) to the location [label]
     * names at the end of [upToStep]: a local of that step's frame (`mid`; writes by other calls of the same function,
     * recursive or sibling, never count) or an array, list or `IntMap` cell
     * (`a[3]`, `a[i]`, `m[7]`), each as `(step, value written)`. A bulk change of the cell's container (`sort`, `fill`,
     * `reverse`, `clear`, `removeLast`) counts as a write of the cell's value after that step (`(removed)` when the cell
     * no longer exists). Empty when the run is not scrubbable, [label] names nothing writable there, or nothing wrote it.
     *
     * Read-only: it seeks the recording and never runs the VM past it, so fuel, steps and trace hashes are untouched.
     */
    fun recentWrites(label: String, upToStep: Long, limit: Int = 5): List<Pair<Long, String>> {
        val forensic = trace.forensic ?: return emptyList()
        if (limit <= 0 || upToStep < 1) return emptyList()
        val upTo = upToStep.coerceAtMost(steps).toInt()
        if (upTo < 1) return emptyList()
        val paused = trace.pause(upTo.toLong()) ?: return emptyList()
        val flow = trace.flow
        val snapshot = StepSnapshot.of(paused.step, chunk, flow, paused.state, forensic, paused.trap, paused.pc)
        val ref = snapshot.resolve(label) ?: return emptyList()
        val fn = chunk.functions.indexOfFirst { it.name == snapshot.functionName }
        val heap = paused.state.heap
        val boolCells = ref is WatchRef.HeapCell && ref.handle in 0 until heap.size && heap[ref.handle] is HeapObject.Bools
        // A local belongs to one frame: only that frame's own steps (from its entry, at its depth) may have written it.
        // Other calls of the same function (callees, callers, earlier siblings) share its slot but not its storage.
        val depth = forensic.depthAt[upTo - 1]
        val firstStep = if (ref is WatchRef.Local) frameEntry(forensic, upTo) else 1
        val out = ArrayList<Pair<Long, String>>(limit)
        var k = upTo
        while (k >= firstStep && out.size < limit) {
            if (ref is WatchRef.Local && forensic.depthAt[k - 1] != depth) {
                k--
                continue
            }
            val writes = forensic.writesOf(k)
            for (i in writes.indices.reversed()) {
                val w = writes[i]
                val value = when (ref) {
                    is WatchRef.Local -> localWrite(w, ref, fn, flow, k)
                    is WatchRef.HeapCell -> cellWrite(w, ref, k, boolCells)
                } ?: continue
                out += k.toLong() to value
                break
            }
            k--
        }
        out.reverse()
        return out
    }

    /**
     * The first step of the frame that runs step [step]: walking back while steps stay at that frame's depth or deeper,
     * stopping after a shallower step (the caller) or after a same-depth step that returned (an earlier frame, such as
     * the first `go` of `go(a) + go(b)`, which ends with a return write attributed to its last step).
     */
    private fun frameEntry(forensic: ForensicTrace, step: Int): Int {
        val depth = forensic.depthAt[step - 1]
        var k = step
        while (k > 1) {
            val before = forensic.depthAt[k - 2]
            if (before < depth) break
            if (before == depth && forensic.writesOf(k - 1).any { it.location == DepRecorder.LOC_RETURN }) break
            k--
        }
        return k
    }

    private fun localWrite(w: RecordedWrite, ref: WatchRef.Local, fn: Int, flow: ChunkFlow, step: Int): String? {
        if (w.locationClass != LOCAL_CLASS || w.pc < 0 || w.slot != ref.slot || fn < 0) return null
        if (flow.functionOf(w.pc) != fn) return null
        val info = flow.localStoredAt(fn, w.slot, w.pc) ?: return null
        if (info.name != ref.name) return null
        val type = info.type
        if (type == null || type in StepSnapshot.PRIMITIVES) return primitiveText(type, w.value)
        val state = trace.pause(step.toLong())?.state ?: return w.value.toString()
        return ValueFormat.format(type, w.value, state)
    }

    private fun cellWrite(w: RecordedWrite, ref: WatchRef.HeapCell, step: Int, boolCells: Boolean): String? {
        val cls = w.locationClass.toLong()
        if (cls == LOCAL_CLASS.toLong() || w.location == DepRecorder.LOC_RETURN || w.handle != ref.handle) return null
        return when (cls) {
            DepRecorder.LOC_MAP -> if (Bits.hi(w.value) == ref.index) Bits.lo(w.value).toString() else null

            DepRecorder.LOC_ARRAY, DepRecorder.LOC_LIST -> when {
                w.index != (ref.index and 0xFFFFFF) -> null
                boolCells -> (w.value != 0L).toString()
                else -> w.value.toString()
            }

            DepRecorder.LOC_BULK -> cellAfter(ref, step)

            else -> null
        }
    }

    /** The cell's value at the end of [step] (after a bulk change of its container). */
    private fun cellAfter(ref: WatchRef.HeapCell, step: Int): String? {
        val heap = trace.pause(step.toLong())?.state?.heap ?: return null
        if (ref.handle !in 0 until heap.size) return null
        return when (val obj = heap[ref.handle]) {
            is HeapObject.Ints -> obj.a.getOrNull(ref.index)?.toString() ?: REMOVED
            is HeapObject.Longs -> obj.a.getOrNull(ref.index)?.toString() ?: REMOVED
            is HeapObject.Bools -> obj.a.getOrNull(ref.index)?.toString() ?: REMOVED
            is HeapObject.ListObj -> if (ref.index in 0 until obj.size) obj.data[ref.index].toString() else REMOVED
            is HeapObject.IntMapObj -> if (obj.map.containsKey(ref.index)) obj.map.get(ref.index, 0).toString() else REMOVED
            else -> null
        }
    }

    internal fun withCriterion(step: Int): RecordedLane = RecordedLane(lane, run, trace, lineHeat, step)

    override fun toString(): String = "RecordedLane($lane, ${run.valueText}, steps=$steps, scrubbable=$scrubbable)"

    internal companion object {
        private val LOCAL_CLASS = (DepRecorder.LOC_LOCAL ushr 56).toInt()
        private const val REMOVED = "(removed)"

        /** A primitive slot value as `ValueFormat` prints it: `3`, `true`, `'c'`. */
        private fun primitiveText(type: KiteType?, raw: Long): String = when (type) {
            KiteType.Boolean -> (raw != 0L).toString()
            KiteType.Char -> "'${raw.toInt().toChar()}'"
            KiteType.Unit -> "Unit"
            else -> raw.toString()
        }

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
