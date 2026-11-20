package dev.counterproof.app.presentation.screens.bout

import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData

/** Bout states for previews and headless UI tests, on top of [BenchPreviewData]. */
object BoutPreviewData {
    private val opponent = BoutOpponentUi(
        proberId = "gradient",
        displayName = "Gradient",
        rigor = 1500,
        revealedProbes = 7,
        totalProbes = 19,
        bestProximity = 0.72f,
        lastNote = "climb a[1] +1",
    )

    val loading = BoutUiState()

    /** Mid-race: the person's Gauge at 0.88, the prober seven probes in. */
    val live = BoutUiState(loading = false, bench = BenchPreviewData.gauge, opponent = opponent)

    val won = BoutUiState(
        loading = false,
        bench = BenchPreviewData.split,
        opponent = opponent.copy(done = true),
        result = BoutResultUi(BoutWinner.Human, humanProbes = 3, proberProbes = 7, ratingBefore = 1500, ratingAfter = 1611),
        sessionId = "s1",
    )

    val lost = BoutUiState(
        loading = false,
        bench = BenchPreviewData.gauge,
        opponent = opponent.copy(revealedProbes = 19, bestProximity = 1f, split = true, done = true, lastNote = "climb a[2] -1"),
        result = BoutResultUi(BoutWinner.Prober, humanProbes = 5, proberProbes = 19, ratingBefore = 1500, ratingAfter = 1452),
        sessionId = "s1",
    )
}
