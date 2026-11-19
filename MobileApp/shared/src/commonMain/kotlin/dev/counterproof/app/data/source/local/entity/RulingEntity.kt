package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.Ruling
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.domain.model.RulingGuardFlag
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.fuzz.GuardFlag
import dev.counterproof.app.engine.probe.ProbeJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** One Arbitrate ruling; see [Ruling]. */
@Entity(tableName = "rulings", indices = [Index("caseId")])
data class RulingEntity(
    @PrimaryKey val id: String,
    val caseId: String,
    val sessionId: String,
    val classKey: String,
    val partitionSignature: String,
    val representativeJson: String,
    val outputsByBlockJson: String,
    /** BLOCK, BOTH, NEITHER */
    val decision: String,
    val chosenBlock: Int? = null,
    val expectedJson: String? = null,
    val majorityBlock: Int,
    val guardFlagsJson: String,
    val struckLanesJson: String,
    val matchedTruth: Boolean? = null,
    val thinkMillis: Long,
    val decidedAt: Long,
)

private val guardFlagList = ListSerializer(GuardFlag.serializer())
private val intList = ListSerializer(Int.serializer())

fun RulingEntity.toModel(): Ruling = Ruling(
    id = id,
    caseId = caseId,
    sessionId = sessionId,
    classKey = classKey,
    partitionSignature = partitionSignature,
    representative = ProbeJson.decode(representativeJson),
    outputsByBlock = Columns.decodeStrings(outputsByBlockJson),
    decision = Columns.enumOr(decision, RulingDecision.BLOCK),
    chosenBlock = chosenBlock,
    expected = expectedJson?.let { runCatching { CaseJson.json.decodeFromString(String.serializer(), it) }.getOrNull() },
    majorityBlock = majorityBlock,
    guardFlags = runCatching { CaseJson.json.decodeFromString(guardFlagList, guardFlagsJson) }.getOrDefault(emptyList()).map { RulingGuardFlag(it.blockIndex, it.guard) },
    struckLanes = runCatching { CaseJson.json.decodeFromString(intList, struckLanesJson) }.getOrDefault(emptyList()),
    matchedTruth = matchedTruth,
    thinkMillis = thinkMillis,
    decidedAt = decidedAt,
)

fun Ruling.toEntity(): RulingEntity = RulingEntity(
    id = id,
    caseId = caseId,
    sessionId = sessionId,
    classKey = classKey,
    partitionSignature = partitionSignature,
    representativeJson = ProbeJson.encode(representative),
    outputsByBlockJson = Columns.encodeStrings(outputsByBlock),
    decision = decision.name,
    chosenBlock = chosenBlock,
    expectedJson = expected?.let { CaseJson.json.encodeToString(String.serializer(), it) },
    majorityBlock = majorityBlock,
    guardFlagsJson = CaseJson.json.encodeToString(guardFlagList, guardFlags.map { GuardFlag(it.blockIndex, it.guard) }),
    struckLanesJson = CaseJson.json.encodeToString(intList, struckLanes),
    matchedTruth = matchedTruth,
    thinkMillis = thinkMillis,
    decidedAt = decidedAt,
)
