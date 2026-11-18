package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.proximity.DistanceMode
import dev.counterproof.app.engine.proximity.GateChain
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.Vm
import dev.counterproof.app.engine.vm.VmState

sealed interface ContractResult {
    data class Ok(val fuel: Long, val steps: Long, val atomStats: AtomStats?) : ContractResult

    /**
     * The contract rejected the probe at [siteId] (index into `Chunk.sites`, `-1` before the first statement).
     * [distance] is a positive branch distance towards satisfying the failing rule, measured at the evaluation that
     * failed, for the Proximity Gauge. [kind] is the trap: [TrapKind.ContractViolation] for a failing `require`.
     */
    data class Violation(
        val siteId: Int,
        val line: Int?,
        val message: String,
        val distance: Long,
        val fuel: Long,
        val atomStats: AtomStats?,
        val kind: TrapKind = TrapKind.ContractViolation,
    ) : ContractResult {
        /** A failing `require` / `check` with an authored message: a named rule (validator calibration, Section 3.1). */
        val isNamedRule: Boolean
            get() = (kind == TrapKind.ContractViolation || kind == TrapKind.CheckFailed) && message.isNotBlank() && message !in DEFAULT_MESSAGES
    }

    companion object {
        val DEFAULT_MESSAGES: Set<String> = setOf("Failed requirement.", "Check failed.")
    }
}

/**
 * Stage 3 of probe validation: runs a case's Kite `contract` function on a probe with [RunConfig.Contract].
 * Any trap — a failing `require`, running out of fuel, or a runtime fault — is a [ContractResult.Violation].
 *
 * [siteChains] maps each guard's compiled site to the gate chains that satisfy it (see
 * [dev.counterproof.app.engine.proximity.ChainTable.satisfyBySite]). The violation distance is the distance of the
 * first unmet gate of the nearest chain, read with [DistanceMode.Last]: a failing `require` inside a loop is measured
 * at the iteration that failed, not at an earlier one that passed.
 */
class ContractRunner(val contractChunk: Chunk, val siteChains: Map<Int, List<GateChain>> = emptyMap()) {
    private val vm = Vm(contractChunk)

    fun run(probe: Probe, state: VmState = VmState(), atoms: AtomStats? = null): ContractResult {
        val result = vm.run(probe, RunConfig.Contract, function = FUNCTION, state = state, atoms = atoms)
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
            kind = trap.kind,
        )
    }

    /**
     * The distance of the failing evaluation of [siteId]: over the site's satisfying chains, the smallest last-evaluation
     * distance of the first unmet gate. Without chains, the smallest non-zero last-evaluation `distTrue` among the site's
     * atoms. Always `>= 1`.
     */
    private fun distanceAt(siteId: Int, stats: AtomStats?): Long {
        if (stats == null || siteId < 0) return 1L
        var best = Long.MAX_VALUE
        val chains = siteChains[siteId]
        if (chains != null) {
            for (chain in chains) {
                val p = chain.progress(stats, DistanceMode.Last)
                if (!p.reached && p.distance in 1 until best) best = p.distance
            }
        } else {
            for (atom in contractChunk.atoms) {
                if (atom.siteId != siteId || atom.atomId !in 0 until stats.atomCount) continue
                val d = stats.lastTrue[atom.atomId]
                if (d in 1 until best) best = d
            }
        }
        return if (best == Long.MAX_VALUE) 1L else best
    }

    companion object {
        const val FUNCTION = "contract"

        fun run(contractChunk: Chunk, probe: Probe, state: VmState = VmState()): ContractResult = ContractRunner(contractChunk).run(probe, state)

        /** A runner with gate chains for a compiled contract, so violation distances follow the failing rule's logic. */
        fun of(compiled: CompileResult.Success): ContractRunner = ContractRunner(compiled.chunk, compiled.checked.chains.satisfyBySite(compiled.checked, compiled.chunk))
    }
}
