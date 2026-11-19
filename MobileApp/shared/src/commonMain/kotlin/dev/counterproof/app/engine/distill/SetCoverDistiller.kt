package dev.counterproof.app.engine.distill

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.QueueEntry
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.run.LaneRun

/** One greedy pick: candidate [picked] newly covered [newlyCovered] (ascending), leaving [remaining] obligations. */
data class DistillStep(val picked: Int, val newlyCovered: List<Int>, val remaining: Int)

/**
 * The distilled suite: [tests] (candidate indices, in pick order, after the reverse-delete pass), every greedy [steps]
 * (before pruning, for the kill-matrix animation) and the obligations no candidate covers ([uncoverable]).
 */
data class DistilledSet(val tests: List<Int>, val steps: List<DistillStep>, val uncoverable: List<Int>)

/** Where a distill candidate came from (blueprint Section 4.5, in candidate order). */
enum class CandidateOrigin { ClassRepresentative, GuardWitness, SealedWitness, QueueEntry }

/** One candidate test; [note] (a ruling note or fault-family tag) names the emitted test. */
data class DistillCandidate(val probe: Probe, val origin: CandidateOrigin, val note: String? = null)

/**
 * A finished distillation: the contract-valid [candidates] (matrix rows), each one's run of every lane ([runs]), the
 * [accepted] lane, the [matrix] and the chosen [set].
 */
data class DistillResult(
    val candidates: List<DistillCandidate>,
    val runs: List<List<LaneRun>>,
    val accepted: Int,
    val matrix: KillMatrix,
    val set: DistilledSet,
) {
    /** The accepted lane's run on candidate [test]. */
    fun acceptedRun(test: Int): LaneRun? = runs[test].firstOrNull { it.lane == accepted }
}

/**
 * Greedy set cover over a [KillMatrix] (blueprint Section 4.5):
 *
 * ```text
 * uncovered = every obligation that at least one candidate covers
 * while uncovered is not empty:
 *     t = the candidate covering the most uncovered obligations (ties: smaller ProbeSize, then lower index)
 *     chosen += t;  uncovered -= covers(t)
 * for t in chosen, last to first:      // reverse delete
 *     if every obligation t covers is covered by another chosen test: remove t
 * ```
 *
 * Within `ln(n) + 1` of optimal and fully deterministic.
 */
class SetCoverDistiller {
    fun distill(matrix: KillMatrix, sizes: List<ProbeSize> = matrix.tests.map { ProbeSize.of(it) }): DistilledSet {
        require(sizes.size == matrix.tests.size) { "${sizes.size} sizes for ${matrix.tests.size} tests" }
        val n = matrix.obligations.size
        val uncovered = BooleanArray(n) { matrix.coverable(it) }
        val uncoverable = (0 until n).filter { !uncovered[it] }
        var remaining = n - uncoverable.size
        val chosen = ArrayList<Int>()
        val steps = ArrayList<DistillStep>()
        while (remaining > 0) {
            var best = -1
            var bestGain = 0
            for (t in matrix.tests.indices) {
                var gain = 0
                for (o in 0 until n) if (uncovered[o] && matrix.covers(t, o)) gain++
                if (gain == 0) continue
                if (best < 0 || gain > bestGain || (gain == bestGain && sizes[t] < sizes[best])) {
                    best = t
                    bestGain = gain
                }
            }
            if (best < 0) break // unreachable: every uncovered obligation is coverable
            val newly = (0 until n).filter { uncovered[it] && matrix.covers(best, it) }
            for (o in newly) uncovered[o] = false
            remaining -= newly.size
            chosen += best
            steps += DistillStep(best, newly, remaining)
        }
        for (i in chosen.indices.reversed()) {
            val t = chosen[i]
            val redundant = matrix.coverOf(t).all { o -> chosen.any { it != t && matrix.covers(it, o) } }
            if (redundant) chosen.removeAt(i)
        }
        return DistilledSet(chosen.toList(), steps, uncoverable)
    }

    companion object {
        /** How many queue entries become candidates: those with the most coverage. */
        const val QUEUE_CANDIDATES = 64

        /**
         * The candidate list, deduplicated by probe (first occurrence wins), in this order: class representatives (class
         * order; classes ruled both acceptable are left out, Distill emits those as comments), guard witnesses, the case's
         * sealed witnesses, then the [queueLimit] queue entries with the most coverage (ties: smaller `ProbeSize`, then
         * queue order).
         */
        fun candidates(
            classes: List<EquivalenceClass>,
            guardWitnesses: List<Probe> = emptyList(),
            sealedWitnesses: List<Probe> = emptyList(),
            queue: List<QueueEntry> = emptyList(),
            queueLimit: Int = QUEUE_CANDIDATES,
        ): List<DistillCandidate> {
            val out = ArrayList<DistillCandidate>()
            val seen = HashSet<Probe>() // membership only
            fun add(probe: Probe, origin: CandidateOrigin) {
                if (seen.add(probe)) out += DistillCandidate(probe, origin)
            }
            for (c in classes) if (c.status != ClassStatus.OpenClause) add(c.representative, CandidateOrigin.ClassRepresentative)
            for (p in guardWitnesses) add(p, CandidateOrigin.GuardWitness)
            for (p in sealedWitnesses) add(p, CandidateOrigin.SealedWitness)
            val top = queue.withIndex()
                .sortedWith(compareByDescending<IndexedValue<QueueEntry>> { it.value.coverage }.thenBy { it.value.size }.thenBy { it.index })
                .take(queueLimit.coerceAtLeast(0))
            for (e in top) add(e.value.probe, CandidateOrigin.QueueEntry)
            return out
        }

        /**
         * The accepted behaviour: the Reference in Refute, the last revision in Lineage, the lowest-numbered surviving
         * lane in Arbitrate ([activeLanes], default every variant), and the first stressed lane in Stress.
         */
        fun acceptedLane(claim: Claim, activeLanes: Set<Int>? = null): Int = when (claim) {
            is Claim.Refute -> claim.reference
            is Claim.Lineage -> claim.revisions.last()
            is Claim.Arbitrate -> claim.variants.filter { activeLanes == null || it in activeLanes }.minOrNull() ?: claim.variants.min()
            is Claim.Stress -> claim.stressed.first()
        }

        /** The lanes that get a Kill obligation: the Suspect, the struck variants, or every revision before the last. */
        fun killLanes(claim: Claim, activeLanes: Set<Int>? = null): List<Int> = when (claim) {
            is Claim.Refute -> listOf(claim.suspect)
            is Claim.Lineage -> claim.revisions.dropLast(1)
            is Claim.Arbitrate -> claim.variants.filter { activeLanes != null && it !in activeLanes }
            is Claim.Stress -> emptyList()
        }
    }
}
