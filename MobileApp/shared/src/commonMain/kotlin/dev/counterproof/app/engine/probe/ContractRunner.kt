package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.Vm
import dev.counterproof.app.engine.vm.VmState

sealed interface ContractResult {
    data class Ok(val fuel: Long, val steps: Long, val atomStats: AtomStats?) : ContractResult

    /**
     * The contract rejected the probe at [siteId] (index into `Chunk.sites`, `-1` before the first statement).
     * [distance] is a positive branch distance towards satisfying the failing site, for the Proximity Gauge.
     */
    data class Violation(
        val siteId: Int,
        val line: Int?,
        val message: String,
        val distance: Long,
        val fuel: Long,
        val atomStats: AtomStats?,
    ) : ContractResult
}

/**
 * Stage 3 of probe validation: runs a case's Kite `contract` function on a probe with [RunConfig.Contract].
 * Any trap — a failing `require`, running out of fuel, or a runtime fault — is a [ContractResult.Violation].
 */
class ContractRunner(val contractChunk: Chunk) {
    private val vm = Vm(contractChunk)

    fun run(probe: Probe, state: VmState = VmState()): ContractResult {
        val result = vm.run(probe, RunConfig.Contract, function = FUNCTION, state = state)
        val trap = result.trap
        if (!result.trapped || trap == null) return ContractResult.Ok(result.fuel, result.steps, result.atomStats)
        val message = trap.message ?: when (trap.kind) {
            TrapKind.OutOfFuel -> "Contract exceeded fuel limit"
            else -> trap.kind.name
        }
        return ContractResult.Violation(
            siteId = trap.siteId,
            line = contractChunk.sites.getOrNull(trap.siteId)?.line,
            message = message,
            distance = distanceAt(trap.siteId, result.atomStats),
            fuel = result.fuel,
            atomStats = result.atomStats,
        )
    }

    /** The smallest non-zero `minTrue` among the atoms of [siteId]; `1` when none was recorded. */
    private fun distanceAt(siteId: Int, stats: AtomStats?): Long {
        if (stats == null || siteId < 0) return 1L
        var best = Long.MAX_VALUE
        for (atom in contractChunk.atoms) {
            if (atom.siteId != siteId || atom.atomId !in 0 until stats.atomCount) continue
            val d = stats.minTrue[atom.atomId]
            if (d in 1 until best) best = d
        }
        return if (best == Long.MAX_VALUE) 1L else best
    }

    companion object {
        const val FUNCTION = "contract"

        fun run(contractChunk: Chunk, probe: Probe, state: VmState = VmState()): ContractResult = ContractRunner(contractChunk).run(probe, state)
    }
}
