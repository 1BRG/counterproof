package dev.counterproof.app.engine.vm

import kotlinx.serialization.Serializable

/** How much of a run is recorded: nothing, a [dev.counterproof.app.engine.vm.trace.StepLog], or the forensic log. */
@Serializable
enum class RecordLevel { None, Steps, Forensic }

/** Limits and instrumentation of one run. A run traps with [TrapKind.OutOfFuel] as soon as fuel exceeds [fuelLimit]. */
@Serializable
data class RunConfig(val fuelLimit: Long, val trackAtoms: Boolean, val record: RecordLevel, val hash: Boolean) {
    companion object {
        val Gauge = RunConfig(200_000, trackAtoms = true, record = RecordLevel.None, hash = false)
        val Standard = RunConfig(2_000_000, trackAtoms = true, record = RecordLevel.Steps, hash = true)
        val Forensic = RunConfig(2_000_000, trackAtoms = true, record = RecordLevel.Forensic, hash = true)
        val Fuzz = RunConfig(500_000, trackAtoms = true, record = RecordLevel.None, hash = false)
        val Sweep = RunConfig(50_000_000, trackAtoms = false, record = RecordLevel.None, hash = false)
        val Contract = RunConfig(100_000, trackAtoms = true, record = RecordLevel.None, hash = false)
    }
}
