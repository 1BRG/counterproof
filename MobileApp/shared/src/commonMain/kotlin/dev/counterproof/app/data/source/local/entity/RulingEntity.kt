package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** One Arbitrate ruling. Its domain model and mappers arrive with `RulingRepository` (Epic 8). */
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
