package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.casefile.ClaimKind

/** Where a case came from. Stored by name in `cases.source`. */
enum class CaseSource { BUNDLED, IMPORTED, FOUNDRY, FORGED }

/**
 * One case as the Docket, the Ledger and the Bench header see it. The full manifest and sources stay in Room and are
 * rebuilt into an engine `CaseSpec` by `CaseRepository.loadSpec`.
 */
data class CaseSummary(
    val id: String,
    val title: String,
    val claim: ClaimKind,
    val family: String,
    val tags: List<String>,
    val source: CaseSource,
    /** The case's Glicko-2 Resilience triple. */
    val resilience: RatingSnapshot,
    val parProbes: Int,
    val sortOrder: Int,
    val corpusVersion: Int,
    val createdAt: Long,
    val closedAt: Long? = null,
    val bestEfficiency: Int? = null,
) {
    val isClosed: Boolean get() = closedAt != null
}
