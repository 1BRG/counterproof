package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.probe.Probe

/**
 * A read-only window onto a running [Machine], used by forensic recording and seeking (`vm/trace/`).
 *
 * The interpreter calls [instruction] before executing every instruction outside ghost mode (`//@target`
 * conditions are invisible), with the state as it is before the instruction runs. An observer must never write to
 * the [VmState] or the heap: fuel, steps, results and trace hashes are identical with and without one. The only
 * permitted side effect on the run is throwing [SeekStop] to pause it (used by seeking, never by recording).
 */
internal interface VmObserver {
    /** The probe is marshalled and the entry function's frame is open; no instruction has run yet. */
    fun started(st: VmState, function: Int, probe: Probe) {}

    /** About to execute the instruction at code offset [pc] (`op`, `a`, `b` as in `Chunk.code`). */
    fun instruction(st: VmState, pc: Int, op: Int, a: Int, b: Int)
}

/** Thrown by an observer to pause a resumed run before the instruction it was shown; the state is left intact. */
internal object SeekStop : RuntimeException("seek stop")
