package dev.counterproof.app.presentation.components.rulings

import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.Ruling
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.presentation.screens.bench.ParamUi
import dev.counterproof.app.presentation.screens.bench.state.RunController

/**
 * One lane in the Rulings: its colour index, label, whether a ruling struck it, and (only once the case is closed)
 * whether the stored truth says it is correct.
 */
data class RulingLaneUi(
    val index: Int,
    val label: String,
    val struck: Boolean = false,
    /** Null until the case is closed: the stored truth is never shown before. */
    val truthCorrect: Boolean? = null,
)

/**
 * One answer block of a ruling card: the block's [output] (as printed), its lanes, whether it is the majority, and
 * the guards its first lane violates on the representative.
 */
data class AnswerBlockUi(
    val index: Int,
    val lanes: List<Int>,
    val output: String,
    val majority: Boolean,
    val violations: List<String> = emptyList(),
) {
    /** "Majority (5 options) violates Order-insensitive" / "Violates Idempotent"; null for a clean block. */
    val badge: String?
        get() = if (violations.isEmpty()) {
            null
        } else if (majority) {
            "Majority (${lanes.size} options) violates ${violations.joinToString(", ")}"
        } else {
            "Violates ${violations.joinToString(", ")}"
        }
}

/**
 * A ruling card for one open class: its representative (a read-only builder over [params], or [representativeText]
 * when the case has no parameters), one [AnswerBlockUi] per partition block, and the block to preselect (the clean
 * block when guards flag one or more of the others).
 */
data class RulingCardUi(
    val classId: Int,
    val representativeText: String,
    val params: List<ParamUi>,
    val blocks: List<AnswerBlockUi>,
    val preselected: Int? = null,
    /** How many disagreements fell into this class. */
    val hits: Int = 1,
) {
    val swipeable: Boolean get() = blocks.size == 2
}

/**
 * A row of the class list: a live class or a stored ruling whose class is gone. [classId] is null for stored rows,
 * which cannot be opened. [matchedTruth] is only ever set from a ruling revealed by `Ruling.revealedIf(caseClosed)`.
 */
data class ClassRowUi(
    val rowKey: String,
    val classId: Int?,
    val status: ClassStatus,
    val hits: Int,
    val representativeText: String,
    val partitionText: String,
    val guardTexts: List<String> = emptyList(),
    val decisionText: String? = null,
    val matchedTruth: Boolean? = null,
) {
    val canOpen: Boolean get() = classId != null && status == ClassStatus.Open

    val statusText: String
        get() = when (status) {
            ClassStatus.Open -> "Open"
            ClassStatus.Ruled -> "Voted"
            ClassStatus.OpenClause -> "Unresolved"
            ClassStatus.Closed -> "Closed"
        }
}

/**
 * A guard alert. With [lane] null it is a `GuardBroken` alert: every active lane agreed and every one broke [guard].
 * With [lane] set it is a complexity-guard strike: that lane was struck without a vote when the arbitration opened,
 * and [probeText] names the sweep recipe that exposed it ("sorted-up · n = 256").
 */
data class GuardAlertUi(val guard: String, val detail: String, val probeText: String, val lane: Int? = null) {
    /** The alert's one-line text. */
    val text: String
        get() = if (lane != null) {
            "Auto-Check: Option ${if (lane in 0..25) ('A' + lane).toString() else (lane + 1).toString()} failed $guard on $probeText and is ruled out ($detail)"
        } else {
            "Auto-Check: every remaining option breaks $guard on $probeText"
        }
}

/** The Arbitration Complete card: who survived and, on a closed case, what the stored truth says. */
data class ArbitrationSummaryUi(
    val survivors: List<Int>,
    val rulings: Int,
    val openClauses: Int,
    /** Set only on a closed case with stored truth: the lanes it marks correct. */
    val truthLanes: List<Int>? = null,
    val matched: Int = 0,
    val judged: Int = 0,
)

/** Names and mappings shared by the Rulings, the Debrief and their previews. */
object RulingText {
    fun guardLabel(guard: Guard): String = when (guard) {
        Guard.Idempotent -> "Idempotent"
        is Guard.OrderInsensitive -> "Order-insensitive"
        is Guard.LengthPreserving -> "Length-preserving"
        is Guard.ComplexityBounded -> "Complexity-bounded"
        Guard.SortedOutput -> "Sorted output"
        is Guard.PermutationOfInput -> "Permutation of input"
    }

    /** "0,1 | 2": blocks of lane indices. */
    fun partitionText(blocks: List<List<Int>>): String = blocks.joinToString(" | ") { it.joinToString(",") }

    /** "Kept block 1", "Both acceptable", "Neither (expected 3)". */
    fun decisionText(ruling: Ruling): String = when (ruling.decision) {
        RulingDecision.BLOCK -> "Kept block ${(ruling.chosenBlock ?: 0) + 1}"
        RulingDecision.BOTH -> "Both acceptable"
        RulingDecision.NEITHER -> ruling.expected?.let { "Neither (expected $it)" } ?: "Neither"
    }

    /** "Block 2 violates Order-insensitive" for each flag. */
    fun guardTexts(flags: List<Pair<Int, Guard>>): List<String> = flags.map { (block, guard) -> "Block ${block + 1} violates ${guardLabel(guard)}" }

    /**
     * The card of [cls]: one block per partition block (majority = the partition's largest), the guard violations of
     * each, and the preselected block (the first clean one) when a guard flags another block.
     */
    fun cardOf(cls: EquivalenceClass, schema: InputSchema): RulingCardUi {
        val blocks = cls.partition.blocks
        val majority = cls.partition.majority()
        val answers = blocks.mapIndexed { i, lanes ->
            AnswerBlockUi(
                index = i,
                lanes = lanes,
                output = cls.outputsByBlock.getOrElse(i) { "" },
                majority = lanes == majority && blocks.size > 1,
                violations = cls.flagsOf(i).map { guardLabel(it.guard) }.distinct(),
            )
        }
        val flagged = answers.any { it.violations.isNotEmpty() }
        val clean = answers.firstOrNull { it.violations.isEmpty() }
        return RulingCardUi(
            classId = cls.id,
            representativeText = RunController.probeText(cls.representative),
            params = schema.params.mapIndexedNotNull { i, p -> cls.representative.values.getOrNull(i)?.let { ParamUi(p.name, p.type, it) } },
            blocks = answers,
            preselected = if (flagged) clean?.index else null,
            hits = cls.count,
        )
    }

    /** A live class's row; [ruling] (already masked by the caller) adds its decision and revealed truth. */
    fun rowOf(cls: EquivalenceClass, ruling: Ruling?): ClassRowUi = ClassRowUi(
        rowKey = "c${cls.id}",
        classId = cls.id,
        status = cls.status,
        hits = cls.count,
        representativeText = RunController.probeText(cls.representative),
        partitionText = partitionText(cls.partition.blocks),
        guardTexts = guardTexts(cls.guardFlags.map { it.blockIndex to it.guard }),
        decisionText = ruling?.let(::decisionText),
        matchedTruth = ruling?.matchedTruth,
    )

    /** A stored ruling whose class is no longer live. */
    fun rowOf(ruling: Ruling): ClassRowUi = ClassRowUi(
        rowKey = "r${ruling.id}",
        classId = null,
        status = if (ruling.decision == RulingDecision.BOTH) ClassStatus.OpenClause else ClassStatus.Ruled,
        hits = 1,
        representativeText = RunController.probeText(ruling.representative),
        partitionText = partitionText(ruling.partition.blocks),
        guardTexts = guardTexts(ruling.guardFlags.map { it.blockIndex to it.guard }),
        decisionText = decisionText(ruling),
        matchedTruth = ruling.matchedTruth,
    )

    /** The lanes as the Rulings show them; truth only when [closed]. */
    fun lanesOf(lanes: List<LaneInfo>, active: Set<Int>, closed: Boolean): List<RulingLaneUi> = lanes.sortedBy { it.ordinal }.map {
        RulingLaneUi(it.ordinal, it.label, struck = it.ordinal !in active, truthCorrect = if (closed) it.truthCorrect else null)
    }
}
