package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.DistilledSuite

/** A distilled regression suite; see [DistilledSuite]. */
@Entity(tableName = "distilled_suites", indices = [Index("caseId")])
data class DistilledSuiteEntity(
    @PrimaryKey val id: String,
    val caseId: String,
    /** Probes with expected values. */
    val testsJson: String,
    val candidateCount: Int,
    val obligationCount: Int,
    val uncoverableCount: Int,
    val kotlinSource: String,
    val createdAt: Long,
)

fun DistilledSuiteEntity.toModel(): DistilledSuite = DistilledSuite(
    id = id,
    caseId = caseId,
    testsJson = testsJson,
    candidateCount = candidateCount,
    obligationCount = obligationCount,
    uncoverableCount = uncoverableCount,
    kotlinSource = kotlinSource,
    createdAt = createdAt,
)

fun DistilledSuite.toEntity(): DistilledSuiteEntity = DistilledSuiteEntity(
    id = id,
    caseId = caseId,
    testsJson = testsJson,
    candidateCount = candidateCount,
    obligationCount = obligationCount,
    uncoverableCount = uncoverableCount,
    kotlinSource = kotlinSource,
    createdAt = createdAt,
)
