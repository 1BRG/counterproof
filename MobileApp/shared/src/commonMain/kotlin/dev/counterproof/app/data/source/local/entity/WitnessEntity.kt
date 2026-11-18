package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.tunnel.ProbeRecipe

@Entity(tableName = "witnesses", indices = [Index("caseId"), Index("sessionId")])
data class WitnessEntity(
    @PrimaryKey val id: String,
    val caseId: String,
    val sessionId: String?,
    /** As found. */
    val probeJson: String,
    val minimalProbeJson: String,
    /** Stress witnesses. */
    val recipeJson: String? = null,
    val isMinimal: Boolean,
    /** OUTPUT, STATE, COST, GUARD */
    val splitKind: String,
    val partitionSignature: String,
    val classKey: String? = null,
    val splitStep: Long? = null,
    val splitLine: Int? = null,
    val splitText: String? = null,
    val reductionEvaluations: Int,
    val createdAt: Long,
)

fun WitnessEntity.toModel(): Witness = Witness(
    id = id,
    caseId = caseId,
    sessionId = sessionId,
    probe = ProbeJson.decode(probeJson),
    minimalProbe = ProbeJson.decode(minimalProbeJson),
    recipe = recipeJson?.let { ProbeJson.json.decodeFromString(ProbeRecipe.serializer(), it) },
    isMinimal = isMinimal,
    splitKind = Columns.enumOr(splitKind, SplitKind.OUTPUT),
    partitionSignature = partitionSignature,
    classKey = classKey,
    splitStep = splitStep,
    splitLine = splitLine,
    splitText = splitText,
    reductionEvaluations = reductionEvaluations,
    createdAt = createdAt,
)

fun Witness.toEntity(): WitnessEntity = WitnessEntity(
    id = id,
    caseId = caseId,
    sessionId = sessionId,
    probeJson = ProbeJson.encode(probe),
    minimalProbeJson = ProbeJson.encode(minimalProbe),
    recipeJson = recipe?.let { ProbeJson.json.encodeToString(ProbeRecipe.serializer(), it) },
    isMinimal = isMinimal,
    splitKind = splitKind.name,
    partitionSignature = partitionSignature,
    classKey = classKey,
    splitStep = splitStep,
    splitLine = splitLine,
    splitText = splitText,
    reductionEvaluations = reductionEvaluations,
    createdAt = createdAt,
)
