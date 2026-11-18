package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.engine.casefile.LaneRole

@Entity(tableName = "lanes", indices = [Index("caseId")])
data class LaneEntity(
    /** `"<caseId>#<ordinal>"` */
    @PrimaryKey val id: String,
    val caseId: String,
    val ordinal: Int,
    val label: String,
    /** SUSPECT, REFERENCE, VARIANT, REVISION */
    val role: String,
    val sealed: Boolean,
    val sourceText: String,
    /** AUTHORED, AGENT:<model>, MUTANT:<operator>, IMPORTED */
    val origin: String,
    /** ACTIVE, STRUCK */
    val status: String,
    val struckByRulingId: String? = null,
    /** Bundled Arbitrate cases; never shown before the case is closed. */
    val truthCorrect: Boolean? = null,
)

fun LaneEntity.toModel(): LaneInfo = LaneInfo(
    id = id,
    caseId = caseId,
    ordinal = ordinal,
    label = label,
    role = Columns.enumOr(role, LaneRole.VARIANT),
    sealed = sealed,
    sourceText = sourceText,
    origin = origin,
    status = Columns.enumOr(status, LaneStatus.ACTIVE),
    struckByRulingId = struckByRulingId,
    truthCorrect = truthCorrect,
)

fun LaneInfo.toEntity(): LaneEntity = LaneEntity(
    id = id,
    caseId = caseId,
    ordinal = ordinal,
    label = label,
    role = role.name,
    sealed = sealed,
    sourceText = sourceText,
    origin = origin,
    status = status.name,
    struckByRulingId = struckByRulingId,
    truthCorrect = truthCorrect,
)
