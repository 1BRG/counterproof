package dev.counterproof.app.engine.casefile

import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.sema.Diagnostic
import dev.counterproof.app.engine.probe.ContractRunner
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.proximity.ChainTable
import dev.counterproof.app.engine.proximity.GateChain
import dev.counterproof.app.engine.proximity.Target
import dev.counterproof.app.engine.vm.Vm

/**
 * One compiled lane. [chains] is the lane's gate-chain table (atom ids match [chunk]); [target] is its authored
 * `//@target`, if any. [vm] is stateless between runs and safe to share.
 */
class CompiledLane(
    val index: Int,
    val label: String,
    val role: LaneRole,
    val sealed: Boolean,
    val chunk: Chunk,
    val target: Target.Authored?,
    val chains: ChainTable,
) {
    val vm: Vm = Vm(chunk)

    /** Frontier targets: slot `2 * atomId + (outcome ? 1 : 0)` holds the chains that make that atom produce that outcome. */
    val outcomeChains: List<List<GateChain>> = List(chunk.atoms.size * 2) { chains.toOutcome(it / 2, it % 2 == 1) }

    /** Source line of atom [atomId] (its statement's line), or null. */
    fun lineOf(atomId: Int): Int? = chunk.atoms.getOrNull(atomId)?.let { chunk.sites.getOrNull(it.siteId)?.line }

    override fun toString(): String = "CompiledLane($index, $label, $role)"
}

/**
 * A case ready to run: the [spec], the compiled contract with the gate chains of each of its rules ([contractChains],
 * keyed by compiled site), the schema, the resolved claim, the guards and one [CompiledLane] per lane.
 */
class CompiledCase(
    val spec: CaseSpec,
    val contract: Chunk,
    val contractChains: Map<Int, List<GateChain>>,
    val schema: InputSchema,
    val claim: Claim,
    val guards: List<Guard>,
    val lanes: List<CompiledLane>,
) {
    val id: String get() = spec.manifest.id

    val manifest: CaseManifest get() = spec.manifest

    /** The distance bound `D` of the proximity formula. */
    val magnitude: Long get() = schema.magnitude

    val contractRunner: ContractRunner = ContractRunner(contract, contractChains)

    fun paramIndex(name: String): Int = schema.params.indexOfFirst { it.name == name }

    fun param(name: String): ParamSpec? = schema.params.firstOrNull { it.name == name }

    override fun toString(): String = "CompiledCase($id, ${claim.kind}, ${lanes.size} lanes)"
}

sealed interface CompileOutcome {
    data class Success(val case: CompiledCase) : CompileOutcome

    /** Every problem found, each attributed to a file of the case (`case.json`, `contract.kite`, `lane_0.kite`, ...). */
    data class Failure(val diagnostics: List<CaseDiagnostic>) : CompileOutcome
}

/** A [Diagnostic] located in one file of a case. */
data class CaseDiagnostic(val file: String, val diagnostic: Diagnostic) {
    override fun toString(): String = "$file:${diagnostic.span.line}:${diagnostic.span.column}: ${diagnostic.message}"
}
