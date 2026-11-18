package dev.counterproof.app.domain.model

/**
 * A distilled regression suite for one case: the chosen tests (as JSON, probes with expected values; its shape is
 * Epic 8's `DistillSuiteUseCase`), the set-cover counts and the emitted Kotlin test source.
 */
data class DistilledSuite(
    val id: String,
    val caseId: String,
    val testsJson: String,
    val candidateCount: Int,
    val obligationCount: Int,
    val uncoverableCount: Int,
    val kotlinSource: String,
    val createdAt: Long,
)
