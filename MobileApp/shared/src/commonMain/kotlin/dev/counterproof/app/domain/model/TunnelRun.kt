package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.SweepPoint

/**
 * One stored Wind Tunnel sweep: lane [laneOrdinal] of case [caseId] on brush [family] with [seed], its measured
 * [points], the fitted growth class (null with fewer than four usable points) and, for Stress cases, the smallest size
 * that broke the budget.
 */
data class TunnelRun(
    val id: String,
    val caseId: String,
    val laneOrdinal: Int,
    val family: String,
    val seed: Long,
    val points: List<SweepPoint>,
    val fittedClass: ComplexityClass?,
    val runnerUpClass: ComplexityClass?,
    val confident: Boolean,
    val exponent: Double?,
    val r2: Double?,
    val overBudgetAtN: Int?,
    val createdAt: Long,
)
