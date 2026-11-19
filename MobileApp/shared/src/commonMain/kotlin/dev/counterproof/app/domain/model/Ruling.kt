package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.Partition

/** What the judge decided about one equivalence class (blueprint Section 4.3). Stored by name in `rulings.decision`. */
enum class RulingDecision {
    /** One block is right: every active lane outside it is struck. */
    BLOCK,

    /** Both (all) behaviours are acceptable: nothing is struck and Distill writes an open clause. */
    BOTH,

    /** No block is right: lanes whose output differs from the expected one (or every lane of the class) are struck. */
    NEITHER,
}

/** Block [blockIndex] of the ruled class violated [guard] on its representative. */
data class RulingGuardFlag(val blockIndex: Int, val guard: Guard)

/**
 * One Arbitrate ruling, as stored in `rulings`.
 *
 * [matchedTruth] is computed at ruling time for bundled cases (lanes with `truthCorrect`); it must never be shown
 * before the case is closed (see [revealedIf]).
 */
data class Ruling(
    val id: String,
    val caseId: String,
    val sessionId: String,
    val classKey: String,
    /** `"0,1|2"`: the class partition at ruling time (see [Partition.signature]). */
    val partitionSignature: String,
    val representative: Probe,
    /** The printable output of each block on [representative]. */
    val outputsByBlock: List<String>,
    val decision: RulingDecision,
    /** [RulingDecision.BLOCK]: the chosen block. */
    val chosenBlock: Int? = null,
    /** [RulingDecision.NEITHER]: the expected output the judge typed, if any. */
    val expected: String? = null,
    val majorityBlock: Int,
    val guardFlags: List<RulingGuardFlag> = emptyList(),
    /** Lane ordinals this ruling struck. */
    val struckLanes: List<Int> = emptyList(),
    val matchedTruth: Boolean? = null,
    val thinkMillis: Long,
    val decidedAt: Long,
) {
    /** The partition rebuilt from [partitionSignature]. */
    val partition: Partition get() = partitionOf(partitionSignature)

    /** This ruling with [matchedTruth] hidden unless [caseClosed]: the stored truth is only shown once a case is closed. */
    fun revealedIf(caseClosed: Boolean): Ruling = if (caseClosed || matchedTruth == null) this else copy(matchedTruth = null)

    companion object {
        /** Parses a [Partition.signature] (`"0,1|2"`); blank or malformed parts are skipped. */
        fun partitionOf(signature: String): Partition = Partition(
            signature.split('|').mapNotNull { block ->
                block.split(',').mapNotNull { it.trim().toIntOrNull() }.takeIf { it.isNotEmpty() }
            },
        )
    }
}
