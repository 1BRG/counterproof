package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** A distilled regression suite. Its domain model and mappers arrive with `SuiteRepository` (Epic 8). */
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
