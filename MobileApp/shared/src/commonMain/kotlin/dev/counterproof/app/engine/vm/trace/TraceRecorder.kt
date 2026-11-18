package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.vm.RecordLevel
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.RunResult
import dev.counterproof.app.engine.vm.SeekStop
import dev.counterproof.app.engine.vm.TrapInfo
import dev.counterproof.app.engine.vm.Vm
import dev.counterproof.app.engine.vm.VmObserver
import dev.counterproof.app.engine.vm.VmState

/**
 * Scrubbability limits (blueprint Section 3.2). A forensic run is **scrubbable** while it stays within
 * [MAX_SCRUB_STEPS] statement steps and [MAX_SCRUB_HEAP_CELLS] heap cells; past either limit the recording drops its
 * keyframes and dependence graph and finishes the run with line heat and totals only.
 */
object ScrubLimits {
    const val MAX_SCRUB_STEPS = 200_000L
    const val MAX_SCRUB_HEAP_CELLS = 16_384L
}

/**
 * The forensic observer of one lane run: per-site execution counts (always), and while the run is scrubbable a
 * [KeyframeRing] and a [DepRecorder]. Taking a keyframe or recording a dependence never touches the VM, so the run's
 * fuel, steps, result and trace hash are those of the same run without recording.
 */
internal class TraceRecorder(private val chunk: Chunk, private val flow: ChunkFlow) : VmObserver {
    val siteCounts = LongArray(chunk.sites.size)

    var scrubbable = true
        private set

    var ring: KeyframeRing? = KeyframeRing()
        private set

    private var dep: DepRecorder? = null
    private var frames: FrameSites? = null
    private var heapCache: HeapCopyCache? = HeapCopyCache()

    override fun started(st: VmState, function: Int, probe: Probe) {
        val f = FrameSites(st.maxDepth)
        frames = f
        dep = DepRecorder(chunk, flow, f, st.stack.size, st.maxDepth).also { it.started(st, function, probe) }
    }

    override fun instruction(st: VmState, pc: Int, op: Int, a: Int, b: Int) {
        if (op == Op.STEP) siteCounts[a]++
        if (scrubbable) {
            if (st.heap.cells > ScrubLimits.MAX_SCRUB_HEAP_CELLS || (op == Op.STEP && st.steps >= ScrubLimits.MAX_SCRUB_STEPS)) {
                downgrade()
            } else {
                val ring = ring!!
                val frames = frames!!
                val cache = heapCache!!
                if (st.steps >= ring.nextStep && frames.isBoundary(flow, pc, op, st.depth)) {
                    ring.add(Keyframe.capture(st, frames, cache.frozen(st.heap)))
                }
                cache.observe(st, op, a)
                dep!!.instruction(st, pc, op, a, b)
            }
        }
        frames?.after(op, a, st.depth)
    }

    /** The dependence recording, or null when the run is not scrubbable. */
    fun finish(result: RunResult): ForensicTrace? {
        val r = ring
        if (!scrubbable || r == null || r.size == 0) return null
        return dep?.build(result.trapped)
    }

    private fun downgrade() {
        scrubbable = false
        ring = null
        dep = null
        heapCache = null
    }

    companion object {
        /** Runs [vm] on [probe] with forensic recording ([config] defaults to [RunConfig.Forensic]). */
        fun record(vm: Vm, probe: Probe, config: RunConfig = RunConfig.Forensic): LaneTrace {
            val flow = ChunkFlow(vm.chunk)
            val recorder = TraceRecorder(vm.chunk, flow)
            val result = vm.runObserved(probe, config, recorder)
            val forensic = recorder.finish(result)
            return LaneTrace(vm, flow, probe, result, if (forensic != null) recorder.ring else null, forensic, recorder.siteCounts, config.fuelLimit)
        }
    }
}

/** A seek's paused state: [state] at the end of [step] (or at the trap), [pc] the instruction it is paused before. */
internal class Paused(val step: Long, val state: VmState, val trap: TrapInfo?, val pc: Int)

/**
 * One lane's forensic recording. [log] is the forensic step log when the run is scrubbable (same `siteAt` as the VM's
 * log; `eventHashAt` from [ForensicTrace]), else the VM's own (possibly truncated) log. Immutable and thread-safe:
 * every seek restores a keyframe into a fresh [VmState].
 */
internal class LaneTrace(
    val vm: Vm,
    val flow: ChunkFlow,
    val probe: Probe,
    val result: RunResult,
    val ring: KeyframeRing?,
    val forensic: ForensicTrace?,
    private val siteCounts: LongArray,
    val fuelLimit: Long,
) {
    val chunk: Chunk get() = vm.chunk
    val scrubbable: Boolean get() = ring != null && forensic != null
    val steps: Long get() = result.steps

    val log: StepLog = forensic?.let { StepLog(it.siteAt, it.eventHashAt, false) } ?: result.log ?: StepLog(IntArray(0), LongArray(0), false)

    /** Executions per source line of every statement (ghost `//@target` lines excluded), in line order. */
    val lineCounts: Map<Int, Int> = run {
        val byLine = HashMap<Int, Long>() // lookup only; the result is built in line order below
        for (site in chunk.sites) {
            if (site.kind == "target") continue
            byLine[site.line] = (byLine[site.line] ?: 0L) + siteCounts[site.siteId]
        }
        val lines = byLine.keys.toIntArray().also { it.sort() }
        val out = LinkedHashMap<Int, Int>()
        for (line in lines) out[line] = byLine.getValue(line).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        out
    }

    /**
     * Restores the latest keyframe at or before [step] (clamped to `0..steps`) into a fresh state and executes forward,
     * without recording or hashing, to the end of [step]: at most one keyframe interval of statements. Null when the
     * run is not scrubbable.
     */
    fun pause(step: Long): Paused? {
        val ring = ring ?: return null
        if (forensic == null) return null
        val s = step.coerceIn(0L, steps)
        val keyframe = ring.floor(s) ?: return null
        val state = VmState()
        keyframe.restoreInto(state)
        val frames = FrameSites(state.maxDepth)
        keyframe.frameSitesInto(frames)
        val config = RunConfig(fuelLimit, trackAtoms = false, record = RecordLevel.None, hash = false)
        return try {
            val r = vm.resume(state, config, SeekObserver(flow, s, frames))
            Paused(s, state, r.trap, if (r.trap != null) state.pc - Op.WIDTH else state.pc)
        } catch (e: SeekStop) {
            Paused(s, state, null, state.pc)
        }
    }

    /** The [StepSnapshot] of [step], or null when the run is not scrubbable. */
    fun snapshot(step: Long): StepSnapshot? {
        val p = pause(step) ?: return null
        return StepSnapshot.of(p.step, chunk, flow, p.state, forensic!!, p.trap, p.pc)
    }
}

/** Pauses a resumed run at the first step boundary where `steps == target` (the same boundary keyframes use). */
private class SeekObserver(private val flow: ChunkFlow, private val target: Long, private val frames: FrameSites) : VmObserver {
    override fun instruction(st: VmState, pc: Int, op: Int, a: Int, b: Int) {
        if (st.steps == target && frames.isBoundary(flow, pc, op, st.depth)) throw SeekStop
        frames.after(op, a, st.depth)
    }
}
