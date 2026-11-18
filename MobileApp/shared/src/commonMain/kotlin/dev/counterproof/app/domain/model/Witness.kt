package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.tunnel.ProbeRecipe

/** What kind of disagreement a witness exposes. Stored by name in `witnesses.splitKind`. */
enum class SplitKind { OUTPUT, STATE, COST, GUARD }

/** A probe that splits the lanes of a case, as found and after reduction. */
data class Witness(
    val id: String,
    val caseId: String,
    val sessionId: String?,
    /** The witness as found. */
    val probe: Probe,
    /** The reduced witness; equal to [probe] before any reduction. */
    val minimalProbe: Probe,
    /** Stress witnesses: the size recipe that blows the budget. */
    val recipe: ProbeRecipe? = null,
    val isMinimal: Boolean,
    val splitKind: SplitKind,
    val partitionSignature: String,
    val classKey: String? = null,
    val splitStep: Long? = null,
    val splitLine: Int? = null,
    val splitText: String? = null,
    val reductionEvaluations: Int,
    val createdAt: Long,
)
