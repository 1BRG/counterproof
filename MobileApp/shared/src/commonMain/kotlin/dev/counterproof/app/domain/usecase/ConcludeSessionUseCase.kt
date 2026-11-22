package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.debrief.AttemptClassifier
import dev.counterproof.app.engine.debrief.AttemptFacts
import dev.counterproof.app.engine.debrief.Efficiency
import dev.counterproof.app.engine.debrief.GradedAttempt
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.rating.RatingBand
import dev.counterproof.app.engine.rating.RatingBands
import dev.counterproof.app.engine.rating.RatingState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.coroutines.cancellation.CancellationException

/** What a finished session amounted to: the Debrief's data. */
data class SessionConclusion(
    /** The session as stored after concluding. */
    val session: BenchSession,
    /** The outcome recorded: [SessionOutcome.WITNESS] whenever the session found a witness (see [ConcludeSessionUseCase]). */
    val outcome: SessionOutcome,
    /** Every committed probe with its grade, in ordinal order. */
    val grades: List<GradedAttempt>,
    /** 0..100; null when the session was closed without a probe. */
    val efficiency: Int?,
    /** The rating score in 0.0..1.0; null when the session was closed without a probe. */
    val score: Double?,
    /** True when this call changed the player's Rigor (and the case's Resilience). */
    val rated: Boolean,
    val ratingBefore: RatingSnapshot?,
    val ratingAfter: RatingSnapshot?,
    /** The band of [ratingAfter] (or of [ratingBefore] when nothing changed); null for a session that was not rated. */
    val band: RatingBand?,
    val resilienceBefore: RatingSnapshot?,
    val resilienceAfter: RatingSnapshot?,
    /** The session's best witness: the newest minimal one, else the newest. */
    val witness: Witness?,
    /** The session had already ended; nothing was written and nothing was re-rated. */
    val alreadyConcluded: Boolean = false,
)

/**
 * Ends a session and settles everything that depends on it (blueprint Sections 4.5 and 5.1):
 *
 * - **Idempotent.** A session that already has `endedAt` is summarised from what is stored; nothing is re-rated.
 * - **Grades.** [AttemptClassifier] re-runs over the session's attempts (a split attempt whose witness was reduced gets
 *   its `reducedSize`), and each changed grade is written back.
 * - **Outcome.** A session that found a witness (a split attempt or a stored witness) is concluded as
 *   [SessionOutcome.WITNESS] even when the caller passes `ABANDONED` (leaving a case after solving it is not giving up).
 * - **No probes, no rating.** A session with `probesTotal == 0` that found no witness finishes with null score and
 *   efficiency and changes no rating, so opening and leaving a case never costs Rigor.
 * - **Efficiency and score** follow [Efficiency], counting the probes up to and including the first witness. The
 *   reference size is the manifest's `referenceWitness`, else the session's minimal witness, else the first witness.
 * - **Ratings** (only the person on this device: [ActorKind.HUMAN] with [BenchSession.ACTOR_ME]): one Glicko-2 period
 *   on day `nowEpochMillis / 86 400 000`. Rigor updates with the score against the case (deviation floor 30); the
 *   case's Resilience updates with `1 - score` against the player's pre-session Rigor (floor 60 for bundled cases,
 *   30 otherwise). Both are persisted with a history row each (the case's under [RatingRepository.caseActorId]).
 * - **Closing.** The session is finished first (so a crash can never rate twice); then ratings; then a witness
 *   session of the player marks the case closed with its Efficiency (`bestEfficiency` keeps the larger value).
 *
 * - **Telemetry.** A newly concluded session logs `session.concluded` once (never an idempotent summary).
 *
 * Calls are serialised by a mutex, so register the use case as a single instance.
 */
class ConcludeSessionUseCase(
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val cases: CaseRepository,
    private val ratings: RatingRepository,
    private val classifier: AttemptClassifier = AttemptClassifier,
    private val glicko: Glicko2 = Glicko2(),
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    private val mutex = Mutex()

    suspend operator fun invoke(sessionId: String, outcome: SessionOutcome, nowEpochMillis: Long): Result<SessionConclusion> = mutex.withLock {
        try {
            Result.success(conclude(sessionId, outcome, nowEpochMillis).also { if (!it.alreadyConcluded) logConcluded(it) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun conclude(sessionId: String, requested: SessionOutcome, now: Long): SessionConclusion {
        val session = sessions.get(sessionId).getOrThrow() ?: throw NoSuchElementException("No session $sessionId")
        val attempts = sessions.attempts(sessionId).getOrThrow()
        val found = witnesses.bySession(sessionId).getOrThrow()
        val graded = classifier.classify(attempts.map { it.facts(found) })
        val best = bestWitness(found)
        if (session.isFinished) return summary(session, graded, best)

        val byOrdinal = attempts.associateBy { it.ordinal }
        for (g in graded) {
            val attempt = byOrdinal[g.facts.ordinal] ?: continue
            if (attempt.grade != g.grade.name) sessions.setGrade(attempt.id, g.grade.name).getOrThrow()
        }

        val firstSplit = graded.firstOrNull { it.facts.valid && it.facts.split }
        val witnessFound = firstSplit != null || found.isNotEmpty() || requested == SessionOutcome.WITNESS
        val outcome = if (witnessFound) SessionOutcome.WITNESS else requested
        if (session.probesTotal == 0 && !witnessFound) {
            sessions.finish(sessionId, outcome, endedAt = now).getOrThrow()
            return SessionConclusion(
                session = sessions.get(sessionId).getOrThrow() ?: session,
                outcome = outcome,
                grades = graded,
                efficiency = null,
                score = null,
                rated = false,
                ratingBefore = null,
                ratingAfter = null,
                band = null,
                resilienceBefore = null,
                resilienceAfter = null,
                witness = best,
            )
        }

        val case = cases.getCase(session.caseId).getOrThrow() ?: throw NoSuchElementException("No case ${session.caseId}")
        val manifest = cases.loadSpec(session.caseId).getOrThrow()?.manifest
        val par = (manifest?.parProbes ?: case.parProbes).coerceAtLeast(1)

        // Counts up to and including the first witness; the session's counters when attempts are not stored.
        val (valid, total) = if (firstSplit != null) {
            val upTo = attempts.filter { it.ordinal <= firstSplit.facts.ordinal }
            upTo.count { it.valid } to upTo.size
        } else if (attempts.isNotEmpty()) {
            attempts.count { it.valid } to attempts.size
        } else {
            session.probesValid to session.probesTotal
        }
        val earliestWitness = found.minByOrNull { it.createdAt }
        val firstElements = firstSplit?.facts?.size?.elements ?: earliestWitness?.let { elementsOf(it.probe) }
        val referenceElements = manifest?.referenceWitness?.let { ProbeSize.of(it).elements }
            ?: found.filter { it.isMinimal }.minOfOrNull { elementsOf(it.minimalProbe) }
            ?: firstElements
            ?: 0
        val efficiency = if (witnessFound) Efficiency.of(firstElements ?: referenceElements, referenceElements, valid, total, par) else 0
        val score = Efficiency.ratingScore(witnessFound, valid, par, session.revealsUsed)

        val isPlayer = session.actorKind == ActorKind.HUMAN && session.actorId == BenchSession.ACTOR_ME
        val today = now.floorDiv(MILLIS_PER_DAY)
        val update = if (isPlayer) rate(case, score, today) else null

        sessions.finish(sessionId, outcome, score, efficiency, update?.rigorBefore?.rating, update?.rigorAfter?.rating, endedAt = now).getOrThrow()
        if (update != null) {
            ratings.recordRating(BenchSession.ACTOR_ME, update.rigorAfter, sessionId, now, update.rigorLastDay).getOrThrow()
            cases.updateResilience(case.id, update.resilienceAfter).getOrThrow()
            ratings.recordRating(RatingRepository.caseActorId(case.id), update.resilienceAfter, sessionId, now, today).getOrThrow()
            if (outcome == SessionOutcome.WITNESS) cases.markClosed(case.id, now, efficiency).getOrThrow()
        }

        return SessionConclusion(
            session = sessions.get(sessionId).getOrThrow() ?: session,
            outcome = outcome,
            grades = graded,
            efficiency = efficiency,
            score = score,
            rated = update != null,
            ratingBefore = update?.rigorBefore,
            ratingAfter = update?.rigorAfter,
            band = update?.let { RatingBands.of(it.rigorAfter.rating) },
            resilienceBefore = update?.let { case.resilience },
            resilienceAfter = update?.resilienceAfter,
            witness = best,
        )
    }

    private fun logConcluded(c: SessionConclusion) {
        telemetry.log(TelemetryEvents.SESSION_CONCLUDED, sessionId = c.session.id, caseId = c.session.caseId) {
            put("outcome", c.outcome.name)
            put("score", c.score)
            put("efficiency", c.efficiency)
            putJsonObject("gradeCounts") {
                for ((grade, count) in c.grades.groupingBy { it.grade.name }.eachCount().toSortedMap()) put(grade, count)
            }
            put("ratingBefore", c.ratingBefore?.rating)
            put("ratingAfter", c.ratingAfter?.rating)
            put("resilienceBefore", c.resilienceBefore?.rating)
            put("resilienceAfter", c.resilienceAfter?.rating)
        }
    }

    /** [rigorLastDay] is Glicko-2's `lastPlayedDay`: never earlier than the stored one, even if the clock went back. */
    private class RatingUpdate(val rigorBefore: RatingSnapshot, val rigorAfter: RatingSnapshot, val rigorLastDay: Long, val resilienceAfter: RatingSnapshot)

    /** One Glicko-2 period for the player against [case] and for the case against the player's pre-session Rigor. */
    private suspend fun rate(case: CaseSummary, score: Double, today: Long): RatingUpdate {
        val before = ratings.currentRigor()
        val lastDay = ratings.rigorLastDay()
        // Day 0 means "never rated": no inactivity growth for a brand-new player.
        val player = before.toState(if (lastDay > 0) lastDay else today)
        // Cases do not store a last-played day; their deviation grows only through the player's games.
        val opponent = case.resilience.toState(today)
        val caseFloor = if (case.source == CaseSource.BUNDLED) Glicko2.BUNDLED_CASE_MIN_DEVIATION else Glicko2.MIN_DEVIATION
        val rigor = glicko.update(player, opponent, score, today, Glicko2.MIN_DEVIATION)
        return RatingUpdate(
            rigorBefore = before,
            rigorAfter = rigor.toSnapshot(),
            rigorLastDay = rigor.lastPlayedDay,
            resilienceAfter = glicko.update(opponent, player, 1.0 - score, today, caseFloor).toSnapshot(),
        )
    }

    /**
     * The summary of an already finished session, from what is stored: the full rating triples come from the history
     * rows this session appended (the row before it is the "before" value).
     */
    private suspend fun summary(session: BenchSession, graded: List<GradedAttempt>, best: Witness?): SessionConclusion {
        // Every Rigor change appends a row, so a first row was rated from the default triple.
        val (rigorBefore, rigorAfter) = historyAround(BenchSession.ACTOR_ME, session.id, firstBefore = RatingSnapshot.Default)
        val (resilienceBefore, resilienceAfter) = historyAround(RatingRepository.caseActorId(session.caseId), session.id, firstBefore = null)
        return SessionConclusion(
            session = session,
            outcome = session.outcome ?: SessionOutcome.ABANDONED,
            grades = graded,
            efficiency = session.efficiency,
            score = session.score,
            rated = false,
            ratingBefore = rigorBefore,
            ratingAfter = rigorAfter,
            band = (rigorAfter?.rating ?: session.ratingAfter)?.let { RatingBands.of(it) },
            resilienceBefore = resilienceBefore,
            resilienceAfter = resilienceAfter,
            witness = best,
            alreadyConcluded = true,
        )
    }

    /**
     * The triple [actorId] had before and after [sessionId], from its history; nulls when the session was not rated.
     * [firstBefore] is the "before" of the actor's very first row.
     */
    private suspend fun historyAround(actorId: String, sessionId: String, firstBefore: RatingSnapshot?): Pair<RatingSnapshot?, RatingSnapshot?> {
        val history = ratings.observeHistory(actorId).first()
        val index = history.indexOfLast { it.sessionId == sessionId }
        if (index < 0) return null to null
        val before = if (index > 0) history[index - 1].rating else firstBefore
        return before to history[index].rating
    }

    private fun ProbeAttempt.facts(found: List<Witness>): AttemptFacts {
        val size = ProbeSize.of(probe)
        val witness = if (split) found.filter { it.probe == probe }.maxByOrNull { it.createdAt } else null
        val reduced = witness?.takeIf { it.isMinimal || it.minimalProbe != it.probe }?.let { ProbeSize.of(it.minimalProbe) }
        return AttemptFacts(ordinal, valid, split, proximity, pathSignature, size, reduced)
    }

    companion object {
        const val MILLIS_PER_DAY: Long = 86_400_000L

        private fun bestWitness(found: List<Witness>): Witness? = found.filter { it.isMinimal }.maxByOrNull { it.createdAt } ?: found.maxByOrNull { it.createdAt }

        private fun elementsOf(probe: Probe): Int = ProbeSize.of(probe).elements

        private fun RatingSnapshot.toState(lastPlayedDay: Long) = RatingState(rating, deviation, volatility, lastPlayedDay)

        private fun RatingState.toSnapshot() = RatingSnapshot(rating, deviation, volatility)
    }
}
