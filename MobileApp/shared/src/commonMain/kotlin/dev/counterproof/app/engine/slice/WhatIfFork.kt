package dev.counterproof.app.engine.slice

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BehaviourSignature
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.vm.HeapObject
import dev.counterproof.app.engine.vm.RecordLevel
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.trace.StepLog

/** A location a what-if fork (or a watch) can name. */
sealed interface WatchRef {
    /** A local [slot] of the frame running the chosen step. */
    data class Local(val slot: Int, val name: String) : WatchRef

    /** Element [index] of an array or list, or key [index] of an `IntMap`, at heap [handle]. */
    data class HeapCell(val handle: Int, val index: Int, val label: String) : WatchRef
}

data class ForkRequest(val lane: Int, val step: Long, val location: WatchRef, val newValue: Long)

/** The forked continuation: [run] (with [log] = the recorded steps up to the fork, then the fork's own). */
data class ForkResult(val run: LaneRun, val log: StepLog, val outcomeChanged: Boolean)

/**
 * What-if forks (blueprint Section 4.4, P1): seek a recorded lane to the end of a step, overwrite one local or heap
 * cell, and run to completion at `RecordLevel.Steps` with `RunConfig.Standard`'s fuel. A fork is never hashed, sealed
 * or rated; it shows whether that one value decides the lane's outcome.
 */
object WhatIfFork {
    fun run(case: CompiledCase, probe: Probe, recorded: RecordedLane, request: ForkRequest): ForkResult {
        require(request.lane == recorded.lane) { "The request is for lane ${request.lane}, the recording is lane ${recorded.lane}" }
        require(case.lanes.getOrNull(recorded.lane)?.chunk === recorded.chunk) { "Lane ${recorded.lane} was not recorded from case ${case.id}" }
        require(probe == recorded.trace.probe) { "The probe differs from the recorded one" }
        val trace = recorded.trace
        val forensic = trace.forensic
        val paused = trace.pause(request.step)
        check(paused != null && forensic != null) { "Lane ${recorded.lane} is not scrubbable; reduce the witness first" }
        val emptyLog = StepLog(IntArray(0), LongArray(0), false)
        if (paused.trap != null) return ForkResult(recorded.run, recorded.run.log ?: emptyLog, outcomeChanged = false)
        val st = paused.state
        val k = paused.step.toInt()
        val depth = (if (k >= 1) forensic.depthAt[k - 1] else 1).coerceAtMost(st.depth)
        check(depth >= 1) { "No frame is live at step $k" }
        when (val loc = request.location) {
            is WatchRef.Local -> {
                val fn = st.frameFunction[depth]
                val framePc = if (depth == st.depth) paused.pc else st.frameReturnPc[depth + 1] - Op.WIDTH
                val info = trace.flow.localsAt(fn, framePc).firstOrNull { it.slot == loc.slot }
                require(info != null) { "No local in slot ${loc.slot} at step $k" }
                st.stack[st.frameBase[depth] + loc.slot] = when (info.type) {
                    KiteType.Int -> request.newValue.toInt().toLong()
                    KiteType.Long, null -> request.newValue
                    KiteType.Boolean -> if (request.newValue != 0L) 1L else 0L
                    KiteType.Char -> request.newValue.toInt().toChar().code.toLong()
                    else -> throw IllegalArgumentException("${info.name} holds a ${info.type}; forks write numbers, booleans and chars only")
                }
            }

            is WatchRef.HeapCell -> {
                require(loc.handle in 0 until st.heap.size) { "No heap object ${loc.handle}" }
                when (val obj = st.heap[loc.handle]) {
                    is HeapObject.Ints -> obj.a[checkIndex(loc.index, obj.a.size)] = request.newValue.toInt()

                    is HeapObject.Longs -> obj.a[checkIndex(loc.index, obj.a.size)] = request.newValue

                    is HeapObject.Bools -> obj.a[checkIndex(loc.index, obj.a.size)] = request.newValue != 0L

                    is HeapObject.ListObj -> obj.data[checkIndex(loc.index, obj.size)] = request.newValue

                    is HeapObject.IntMapObj -> {
                        if (!obj.map.containsKey(loc.index)) st.heap.charge(2)
                        obj.map.put(loc.index, request.newValue.toInt())
                    }

                    else -> throw IllegalArgumentException("Heap object ${loc.handle} has no writable cells")
                }
            }
        }
        val config = RunConfig(RunConfig.Standard.fuelLimit, trackAtoms = false, record = RecordLevel.Steps, hash = false)
        val result = trace.vm.resume(st, config, observer = null)
        val prefix = recorded.run.log
        val tail = result.log ?: emptyLog
        val keep = if (prefix != null) minOf(k, prefix.size) else 0
        val log = StepLog(
            (prefix?.siteAt?.copyOf(keep) ?: IntArray(0)) + tail.siteAt,
            (prefix?.eventHashAt?.copyOf(keep) ?: LongArray(0)) + tail.eventHashAt,
            (prefix?.truncated ?: false) || tail.truncated,
        )
        val run = LaneRun.of(recorded.lane, result, keepAtoms = false).copy(log = log)
        return ForkResult(run, log, outcomeChanged = !BehaviourSignature.same(run, recorded.run))
    }

    private fun checkIndex(i: Int, size: Int): Int {
        require(i in 0 until size) { "Index $i out of bounds for length $size" }
        return i
    }
}
