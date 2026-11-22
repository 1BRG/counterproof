package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.BoutConclusion
import dev.counterproof.app.domain.model.BoutStep
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.domain.model.PreparedBout
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.engine.bots.Prober
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/**
 * Bouts (blueprint Section 6.1): the person and a local prober race on one case.
 *
 * - [prepare] compiles the case and computes the prober's whole session up front on [engineDispatcher] (so the
 *   Bout only reveals it, one step every [PreparedBout.paceMs]).
 * - [conclude] settles it: the person's session is concluded through [ConcludeSessionUseCase] as usual (rated against
 *   the case, the case closed on a witness), then **one extra Glicko-2 result** is recorded for
 *   [BenchSession.ACTOR_ME] against the prober's shipped rigor with the Bout score (1 win, 0 loss, 0.5 draw), starting
 *   from the post-session Rigor so both updates compose. The extra history row is keyed `"<sessionId>#bout"` (or the
 *   Bout's id when the person never committed a probe), which keeps the session's own Debrief rows intact and makes a
 *   second [conclude] a summary with no writes.
 *
 * A newly settled Bout logs `prober.session` (the opponent's precomputed session) and `bout.finished`; an idempotent
 * second [conclude] logs nothing.
 *
 * Calls to [conclude] are serialised by a mutex: register the use case as a single instance.
 */
class RunBoutUseCase(
    private val cases: CaseRepository,
    private val engine: BenchEngine,
    private val roster: List<Prober>,
    private val sessions: SessionRepository,
    private val ratings: RatingRepository,
    private val concludeSession: ConcludeSessionUseCase,
    private val glicko: Glicko2,
    private val engineDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = ::nowEpochMillis,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    private val mutex = Mutex()
    private var prepared = 0L

    /** The prober [id] of the roster, or null. */
    fun prober(id: String): Prober? = roster.firstOrNull { it.id == id }

    /**
     * Compiles [caseId] and runs [proberId]'s whole session with [seed]. Fails for an unknown case or prober, a case
     * that does not compile, and an Arbitrate case (probers do not play them).
     */
    suspend fun prepare(caseId: String, proberId: String, seed: Long): Result<PreparedBout> = attempt {
        val prober = prober(proberId) ?: throw IllegalArgumentException("Unknown prober $proberId")
        val spec = cases.loadSpec(caseId).getOrThrow() ?: throw NoSuchElementException("Case $caseId is not installed")
        if (spec.manifest.claim == ClaimKind.ARBITRATE) throw IllegalArgumentException("Probers do not play Arbitrate cases")
        withContext(engineDispatcher) {
            val case = when (val r = engine.compile(spec)) {
                is CompileOutcome.Success -> r.case
                is CompileOutcome.Failure -> throw IllegalStateException("Case $caseId does not compile")
            }
            val session = prober.open(case, engine, seed)
            val steps = ArrayList<BoutStep>()
            while (true) {
                ensureActive()
                val step = session.next() ?: break
                steps += BoutStep(steps.size + 1, step.probe, step.outcome.reading.proximity, step.outcome.split != null, step.note)
            }
            PreparedBout(
                id = "bout:$caseId:$proberId:$seed:${clock()}:${++prepared}",
                case = case,
                prober = prober,
                steps = steps,
                paceMs = paceMs(prober),
                seed = seed,
            )
        }
    }

    /**
     * Settles [bout] for [winner]. [sessionId] is the person's Bench session on the case (null when they committed
     * nothing); it is concluded as a witness when the person won, as abandoned otherwise. [proberProbes] is how many of
     * the prober's steps were revealed when the Bout ended. Idempotent per session (or per Bout without one).
     */
    suspend fun conclude(bout: PreparedBout, sessionId: String?, winner: BoutWinner, proberProbes: Int, nowEpochMillis: Long = clock()): Result<BoutConclusion> = mutex.withLock {
        attempt {
            val key = historyKey(bout, sessionId)
            val outcome = if (winner == BoutWinner.Human) SessionOutcome.WITNESS else SessionOutcome.ABANDONED
            val caseConclusion = sessionId?.let { concludeSession(it, outcome, nowEpochMillis).getOrThrow() }
            val humanProbes = sessionId?.let { sessions.get(it).getOrThrow()?.probesTotal } ?: 0

            val history = ratings.observeHistory(BenchSession.ACTOR_ME).first()
            val index = history.indexOfLast { it.sessionId == key }
            if (index >= 0) {
                val before = caseConclusion?.ratingBefore ?: history.getOrNull(index - 1)?.rating ?: RatingSnapshot.Default
                return@attempt BoutConclusion(winner, humanProbes, proberProbes, winner.score, before, history[index].rating, caseConclusion, alreadyConcluded = true)
            }

            val start = ratings.currentRigor()
            val lastDay = ratings.rigorLastDay()
            val today = nowEpochMillis.floorDiv(ConcludeSessionUseCase.MILLIS_PER_DAY)
            val player = RatingState(start.rating, start.deviation, start.volatility, if (lastDay > 0) lastDay else today)
            val after = glicko.update(player, bout.prober.rigor, winner.score, today, Glicko2.MIN_DEVIATION)
            val snapshot = RatingSnapshot(after.rating, after.deviation, after.volatility)
            ratings.recordRating(BenchSession.ACTOR_ME, snapshot, key, nowEpochMillis, after.lastPlayedDay).getOrThrow()

            val before = caseConclusion?.ratingBefore?.takeIf { caseConclusion.rated } ?: start
            logSettled(bout, sessionId, winner, humanProbes, proberProbes)
            BoutConclusion(winner, humanProbes, proberProbes, winner.score, before, snapshot, caseConclusion)
        }
    }

    private fun logSettled(bout: PreparedBout, sessionId: String?, winner: BoutWinner, humanProbes: Int, proberProbes: Int) {
        val prober = bout.prober
        val caseId = bout.case.id
        telemetry.log(TelemetryEvents.PROBER_SESSION, sessionId = sessionId, caseId = caseId) {
            put("prober", prober.id)
            put("seed", bout.seed)
            put("probes", bout.probesUsed)
            put("found", bout.foundSplit)
            put("witnessElements", bout.splitStep?.let { ProbeSize.of(it.probe).elements })
        }
        telemetry.log(TelemetryEvents.BOUT_FINISHED, sessionId = sessionId, caseId = caseId) {
            put("opponent", prober.id)
            put("opponentRating", prober.rigor.rating)
            put("humanProbes", humanProbes)
            put("opponentProbes", proberProbes)
            put("winner", winner.name)
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        /** The fastest a Bout reveals the prober's steps. */
        const val MIN_PACE_MS = 50L

        /** One step every `1000 / probesPerSecond` ms, at least [MIN_PACE_MS]. */
        fun paceMs(prober: Prober): Long = (1000.0 / prober.probesPerSecond).toLong().coerceAtLeast(MIN_PACE_MS)

        /** The rating-history session id of [bout]'s extra result. */
        fun historyKey(bout: PreparedBout, sessionId: String?): String = sessionId?.let { "$it$BOUT_SUFFIX" } ?: bout.id

        const val BOUT_SUFFIX = "#bout"

        /**
         * The opponent a Debrief suggests: the prober whose shipped rigor is closest to [rating] (ties go to the lower
         * rigor). Null for an empty roster.
         */
        fun suggestOpponent(roster: List<Prober>, rating: Double): Prober? = roster.minWithOrNull(compareBy<Prober> { abs(it.rigor.rating - rating) }.thenBy { it.rigor.rating })
    }
}
