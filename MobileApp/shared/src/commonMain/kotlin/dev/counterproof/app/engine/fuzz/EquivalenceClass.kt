package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.Partition
import kotlinx.serialization.Serializable

/** Where a class stands with the judge: undecided, ruled (lanes struck), both acceptable, or no longer a disagreement. */
@Serializable
enum class ClassStatus { Open, Ruled, OpenClause, Closed }

/** Block [blockIndex] of a class's partition violates [guard] on the representative (majority-is-wrong evidence). */
@Serializable
data class GuardFlag(val blockIndex: Int, val guard: Guard)

/**
 * One kind of disagreement (blueprint Section 4.3): every disagreement whose reduced probe gives the same partition and
 * the same path signature. [key] is `"<partition signature>#<path signature hex>"`.
 *
 * [id] (beyond the blueprint) is stable for the class's life, even when a strike changes its partition and key; event
 * consumers key classes by it.
 */
@Serializable
data class EquivalenceClass(
    val id: Int,
    val key: String,
    val partition: Partition,
    val representative: Probe,
    val outputsByBlock: List<String>,
    val count: Int,
    val firstEpoch: Int,
    val guardFlags: List<GuardFlag>,
    val status: ClassStatus,
) {
    val isOpen: Boolean get() = status == ClassStatus.Open

    /** The flags on block [blockIndex]. */
    fun flagsOf(blockIndex: Int): List<GuardFlag> = guardFlags.filter { it.blockIndex == blockIndex }
}
