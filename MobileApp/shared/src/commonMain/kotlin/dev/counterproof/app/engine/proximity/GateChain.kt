package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.kite.CheckedProgram
import dev.counterproof.app.engine.kite.compile.Chunk
import kotlinx.serialization.Serializable

/** One gate on the way to a target: atom [atomId] must produce the outcome [wanted]. */
@Serializable
data class Gate(val atomId: Int, val wanted: Boolean)

/** An ordered list of gates, in the order execution meets them (blueprint Section 4.1). */
@Serializable
data class GateChain(val gates: List<Gate>) {
    val size: Int get() = gates.size

    operator fun plus(other: GateChain): GateChain = when {
        other.gates.isEmpty() -> this
        gates.isEmpty() -> other
        else -> GateChain(gates + other.gates)
    }

    /** How far [stats] got along this chain, measuring each gate with [mode]. */
    fun progress(stats: AtomStats, mode: DistanceMode = DistanceMode.Minimum): ChainProgress {
        for ((i, gate) in gates.withIndex()) {
            val d = stats.distance(gate.atomId, gate.wanted, mode)
            if (d != 0L) return ChainProgress(this, i, d)
        }
        return ChainProgress(this, gates.size, 0L)
    }

    companion object {
        val Empty = GateChain(emptyList())

        fun of(vararg gates: Gate) = GateChain(gates.toList())
    }
}

/**
 * The state of one chain on one run: [index] is the first gate whose wanted outcome has not happened ([GateChain.size]
 * when every gate passed) and [distance] its recorded distance ([Long.MAX_VALUE] when it was never evaluated).
 */
data class ChainProgress(val chain: GateChain, val index: Int, val distance: Long) {
    val reached: Boolean get() = index >= chain.size

    val gate: Gate? get() = chain.gates.getOrNull(index)
}

/**
 * Operations on sets of alternative chains. A set is never empty: "no condition" is the single empty chain. Every
 * result is deduplicated, ordered shortest first (stable, so ties keep construction order) and capped at
 * [MAX_ALTERNATIVES].
 */
object GateChains {
    const val MAX_ALTERNATIVES = 8

    /** The single empty chain: reached unconditionally. */
    val Unconditional: List<GateChain> = listOf(GateChain.Empty)

    fun single(gate: Gate): List<GateChain> = listOf(GateChain(listOf(gate)))

    /** Every chain of [first] followed by every chain of [second]. */
    fun then(first: List<GateChain>, second: List<GateChain>): List<GateChain> {
        if (second.size == 1 && second[0].gates.isEmpty()) return first
        if (first.size == 1 && first[0].gates.isEmpty()) return second
        val out = ArrayList<GateChain>(first.size * second.size)
        for (a in first) for (b in second) out += a + b
        return normalize(out)
    }

    /** Either alternative set. */
    fun either(a: List<GateChain>, b: List<GateChain>): List<GateChain> = normalize(a + b)

    fun normalize(chains: List<GateChain>): List<GateChain> {
        val seen = HashSet<GateChain>() // membership only
        val distinct = chains.filter { seen.add(it) }
        return distinct.sortedBy { it.size }.take(MAX_ALTERNATIVES)
    }
}

/**
 * The compile-time gate chains of one program (keys are AST node ids, see `GateAnalyzer`).
 *
 * - [statements]: the chains that reach each statement.
 * - [atomReach]: indexed by atom id, the chains that reach an evaluation of that atom (its own gate excluded).
 * - [satisfy]: for each `require` / `check` and `//@target` statement, the chains that reach it and make its
 *   condition true.
 *
 * Statements and atoms inside a helper function carry the shortest chain of any call site as a prefix, to a depth of
 * three calls.
 */
data class ChainTable(
    val statements: Map<Int, List<GateChain>>,
    val atomReach: List<List<GateChain>>,
    val satisfy: Map<Int, List<GateChain>>,
) {
    /** The chains that make atom [atomId] produce [outcome]. */
    fun toOutcome(atomId: Int, outcome: Boolean): List<GateChain> = GateChains.then(atomReach.getOrElse(atomId) { GateChains.Unconditional }, GateChains.single(Gate(atomId, outcome)))

    /**
     * [satisfy] re-keyed by the compiled site index (`Chunk.sites` / `TrapInfo.siteId`) of each guard or `//@target`.
     * A guard's condition always owns at least one atom, and the atom ids of [checked] and [chunk] coincide, so the
     * site is found through any atom whose AST site is the statement.
     */
    fun satisfyBySite(checked: CheckedProgram, chunk: Chunk): Map<Int, List<GateChain>> {
        val siteOfStatement = HashMap<Int, Int>() // lookup only
        for (atom in checked.atoms) {
            if (atom.siteId !in siteOfStatement) siteOfStatement[atom.siteId] = chunk.atoms[atom.atomId].siteId
        }
        val out = LinkedHashMap<Int, List<GateChain>>()
        for ((statement, chains) in satisfy) siteOfStatement[statement]?.let { out[it] = chains }
        return out
    }

    companion object {
        val Empty = ChainTable(emptyMap(), emptyList(), emptyMap())
    }
}
