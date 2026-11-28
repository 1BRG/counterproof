package dev.counterproof.app.presentation.screens.bench

import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.presentation.audio.StudioCue

/**
 * Turns the Bench's state transitions into its sound cues, so the view model stays silent and testable:
 * - a newly committed attempt: Bug Found ([StudioCue.CounterexampleLock], with the glint when it is already minimal)
 *   when it splits, else its closeness ([StudioCue.TestCloseness]);
 * - each accepted reduction frame: a [StudioCue.ShrinkStep] climbing with the reduction's progress, and the
 *   [StudioCue.ShrinkOptimalLock] when the reduction ends on a minimal witness.
 *
 * Opening a case (or the first state seen) only syncs: nothing already on screen replays. The ghost's replay is silent.
 */
class BenchSoundTracker {
    private var synced = false
    private var caseId: String? = null
    private var lastOrdinal = 0
    private var lastFrame = 0

    fun next(state: BenchUiState): List<StudioCue> {
        val id = state.case?.id
        val latest = state.history.maxByOrNull { it.ordinal }
        val reduction = state.reduction
        if (!synced || id != caseId || state.ghost != null) {
            synced = true
            caseId = id
            lastOrdinal = latest?.ordinal ?: 0
            lastFrame = reduction?.frame ?: 0
            return emptyList()
        }
        val cues = ArrayList<StudioCue>(2)
        if (latest != null && latest.ordinal > lastOrdinal) {
            val found = state.split != null || latest.grade == AttemptGrade.Witness || latest.grade == AttemptGrade.MinimalWitness
            cues += if (found) {
                StudioCue.CounterexampleLock(underPar = latest.grade == AttemptGrade.MinimalWitness)
            } else {
                StudioCue.testCloseness(latest.proximity)
            }
        }
        lastOrdinal = latest?.ordinal ?: 0

        if (reduction == null) {
            lastFrame = 0
        } else {
            if (reduction.frame > lastFrame) {
                if (!reduction.done) {
                    val shrinkable = (reduction.fromElements - 1).coerceAtLeast(1)
                    cues += StudioCue.shrinkStep((reduction.fromElements - reduction.toElements).toFloat() / shrinkable)
                } else if (reduction.minimal) {
                    cues += StudioCue.ShrinkOptimalLock
                }
            }
            lastFrame = reduction.frame
        }
        return cues
    }
}
