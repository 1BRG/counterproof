package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.SchemaValidator

/** One reduction strategy (blueprint Section 4.4). */
interface ShrinkPass {
    val name: String

    /** Lazily yields candidates strictly smaller than [probe] by ProbeSize, most aggressive first. */
    fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe>
}

/** The cap on predicate evaluations of one reduction. */
data class ShrinkBudget(val maxEvaluations: Int = 2_000) {
    companion object {
        val Default = ShrinkBudget()
    }
}

/** The passes, coarse to fine, in the order of blueprint Section 4.4. */
object ShrinkPasses {
    val default: List<ShrinkPass> = listOf(
        DropChunks,
        DropEdges,
        DropNodes,
        ContractTree,
        ScalarToTarget,
        ElementToSimple,
        CharToFirst,
        ShiftAndRank,
        Relabel,
    )
}

/** [this] with parameter [index] replaced by [value]. */
internal fun Probe.with(index: Int, value: ProbeValue): Probe = Probe(values.toMutableList().also { it[index] = value })

/**
 * Keeps the candidates that are schema valid and strictly smaller than [probe] by [ProbeSize], each once. Every pass
 * funnels its raw candidates through this, so no pass can yield an equal or larger probe (which keeps reduction
 * well-founded) and invalid ones never cost a predicate evaluation.
 */
internal fun Sequence<Probe>.admissible(probe: Probe, schema: InputSchema): Sequence<Probe> {
    val size = ProbeSize.of(probe)
    val seen = HashSet<ProbeSize>() // membership only
    return filter { candidate ->
        if (!SchemaValidator.isValid(candidate, schema)) return@filter false
        val s = ProbeSize.of(candidate)
        s < size && seen.add(s)
    }
}

/** The value of `[lo, hi]` nearest zero: the simplest legal value. */
internal fun nearZero(lo: Long, hi: Long): Long = if (lo > hi) lo else 0L.coerceIn(lo, hi)

/**
 * The binary search from [x] toward [target]: `x - (x - target) / 2^k` for `k = 1, 2, ...` until the step is zero,
 * most aggressive first. [x] and [target] lie in one range that contains [target]'s side of zero, so `x - target`
 * never overflows.
 */
internal fun halvingSteps(x: Long, target: Long): List<Long> {
    val diff = x - target
    if (diff == 0L) return emptyList()
    val out = ArrayList<Long>()
    for (k in 1..62) {
        val step = diff / (1L shl k)
        if (step == 0L) break
        out += x - step
    }
    val unit = if (diff > 0) x - 1 else x + 1 // the final unit step toward the target
    if (out.lastOrNull() != unit) out += unit
    return out.distinct()
}
