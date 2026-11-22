@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RulingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.data.telemetry.putGuard
import dev.counterproof.app.data.telemetry.putProbe
import dev.counterproof.app.data.telemetry.putRecipe
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.domain.model.Ruling
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.domain.model.RulingGuardFlag
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.DifferentialFuzzer
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.FuzzConfig
import dev.counterproof.app.engine.fuzz.FuzzEvent
import dev.counterproof.app.engine.fuzz.QueueEntry
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A judge's answer to one equivalence class (blueprint Section 4.3, "Applying a ruling"). */
sealed interface ArbitrateDecision {
    /** Block [index] of the class partition is right: every active lane outside it is struck. */
    data class Block(val index: Int) : ArbitrateDecision

    /** Every behaviour is acceptable: nothing is struck, the class becomes an open clause. */
    data object BothAcceptable : ArbitrateDecision

    /**
     * No block is right. With a non-blank [expected] output, lanes of the class whose printed output differs from it
     * are struck; without one, every lane of the class is struck.
     */
    data class Neither(val expected: String? = null) : ArbitrateDecision
}

/**
 * What a ruling did. [ruling] is the stored row with `matchedTruth` hidden unless this ruling [closed] the case;
 * [events] are the class events the status change and the strike caused (the event flow does not repeat them).
 */
data class RulingOutcome(
    val ruling: Ruling,
    val struckLanes: List<Int>,
    val activeLanes: Set<Int>,
    val events: List<FuzzEvent>,
    val closed: Boolean,
)

/**
 * Arbitrate (blueprint Sections 4.3 and 7.1, Rulings): coordinates the [BenchEngine]'s resumable fuzzer with the case,
 * ruling, session and witness repositories.
 *
 * [open] starts an [ArbitrationSession] on the case's non-struck lanes. The Room session is started lazily, on the
 * first ruling. Engine work runs on [engineDispatcher]. Rulings log `ruling.decided` and every guard strike (complexity
 * strikes on [open], `GuardBroken` while fuzzing) logs `guard.violation`.
 */
class ArbitrateUseCase(
    private val engine: BenchEngine,
    private val cases: CaseRepository,
    private val rulings: RulingRepository,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val engineDispatcher: CoroutineDispatcher,
    private val platform: String = capsulePlatformName(),
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    /**
     * Opens arbitration on [caseId] with every lane not yet struck. [configure] adjusts the [FuzzConfig] (batch sizes,
     * epochs) before the fuzzer is built; the seed, active lanes and guards come from the case.
     */
    suspend fun open(
        caseId: String,
        seed: Long = clock(),
        actorKind: ActorKind = ActorKind.HUMAN,
        actorId: String = BenchSession.ACTOR_ME,
        configure: (FuzzConfig) -> FuzzConfig = { it },
    ): Result<ArbitrationSession> = attempt {
        val spec = cases.loadSpec(caseId).getOrThrow() ?: throw NoSuchElementException("No case $caseId")
        val case = withContext(engineDispatcher) {
            when (val compiled = engine.compile(spec)) {
                is CompileOutcome.Success -> compiled.case
                is CompileOutcome.Failure -> throw IllegalStateException("Case $caseId does not compile: ${compiled.diagnostics.firstOrNull()}")
            }
        }
        val claim = case.claim as? Claim.Arbitrate ?: throw IllegalArgumentException("Case $caseId is not an Arbitrate case")
        val stored = cases.getLanes(caseId).getOrThrow()
        val open = stored.filter { !it.isStruck && it.ordinal in claim.variants }.map { it.ordinal }.toSet()
        val complexity = strikeComplexityViolations(case, open)
        for (v in complexity) logGuardViolation(telemetry, caseId, sessionId = null, v)
        val active = open - complexity.map { it.lane }.toSet()
        val lanes = if (complexity.isEmpty()) stored else cases.getLanes(caseId).getOrThrow()
        val config = configure(FuzzConfig(seed = seed, activeLanes = active, guards = case.guards)).copy(activeLanes = active, guards = case.guards)
        val summary = cases.getCase(caseId).getOrThrow()
        val revealed = revealsTruth(summary?.closedAt, rulings.byCase(caseId).getOrThrow(), sessions)
        val session = ArbitrationSession(
            case = case,
            lanes = lanes,
            fuzzer = engine.fuzzer(case, config),
            seed = seed,
            alreadyClosed = summary?.isClosed == true,
            truthRevealedAtOpen = revealed,
            actorKind = actorKind,
            actorId = actorId,
            deps = Deps(cases, rulings, sessions, witnesses, engineDispatcher, platform, clock, newId, telemetry),
            initialGuardWitnesses = complexity,
            workers = engine.parallelism,
        )
        // The guard may leave a single lane: arbitration is then over before any ruling.
        if (complexity.isNotEmpty() && active.size <= 1) session.concludeIfDone()
        session
    }

    /**
     * The `ComplexityBounded` guards of [case] judged on each lane of [lanes] (a Wind Tunnel sweep per lane, on
     * [engineDispatcher]): every violating lane is struck in Room with no ruling, and its guard witness (the recipe of
     * the size that exposed it) is stored once per lane and recipe. Returns the violations, one per struck lane, in lane order.
     * Free for cases without a complexity guard.
     */
    private suspend fun strikeComplexityViolations(case: CompiledCase, lanes: Set<Int>): List<GuardViolation> {
        val guards = case.guards.filterIsInstance<Guard.ComplexityBounded>()
        if (guards.isEmpty() || lanes.isEmpty()) return emptyList()
        val violations = withContext(engineDispatcher) {
            val context = currentCoroutineContext()
            lanes.sorted().mapNotNull { lane ->
                guards.firstNotNullOfOrNull { guard -> engine.checkComplexity(case, guard, lane) { context.ensureActive() } }
            }
        }
        if (violations.isEmpty()) return violations
        // Keyed by lane and recipe: two lanes struck by one recipe (A06's bubble and quicksort on sorted-up) each keep a witness.
        val known = witnesses.observeByCase(case.id).first().filter { it.splitKind == SplitKind.GUARD }.mapNotNull { w -> w.recipe?.let { w.partitionSignature to it } }.toMutableSet()
        val now = clock()
        for (v in violations) {
            cases.setLaneStatus(LaneInfo.idOf(case.id, v.lane), LaneStatus.STRUCK, rulingId = null).getOrThrow()
            val recipe = v.recipe
            if (recipe != null && !known.add(v.lane.toString() to recipe)) continue
            witnesses.save(
                Witness(
                    id = newId(),
                    caseId = case.id,
                    sessionId = null,
                    probe = v.probe,
                    minimalProbe = v.probe,
                    recipe = recipe,
                    isMinimal = false,
                    splitKind = SplitKind.GUARD,
                    partitionSignature = v.lane.toString(),
                    splitText = v.detail,
                    reductionEvaluations = 0,
                    createdAt = now,
                ),
            ).getOrThrow()
        }
        return violations
    }

    /**
     * Clears the case's arbitration so it can be re-run: deletes its rulings and restores every lane to ACTIVE. A
     * closed case stays closed (Docket and Ledger keep counting it as solved), but its stored truth is hidden again
     * until the re-run completes (see [truthRevealed]).
     */
    suspend fun reset(caseId: String): Result<Unit> = attempt {
        rulings.deleteByCase(caseId).getOrThrow()
        cases.resetLaneStatuses(caseId).getOrThrow()
    }

    internal class Deps(
        val cases: CaseRepository,
        val rulings: RulingRepository,
        val sessions: SessionRepository,
        val witnesses: WitnessRepository,
        val engineDispatcher: CoroutineDispatcher,
        val platform: String,
        val clock: () -> Long,
        val newId: () -> String,
        val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
    )

    companion object {
        /**
         * Whether a ruling agrees with the stored truth (null when no lane of the case carries `truthCorrect`, and for
         * [RulingDecision.BOTH]). The truth set is the class's lanes with `truthCorrect == true`. A ruling is right when
         * the lanes of the class it keeps contain that whole set (a block may also hold wrong lanes this probe does not
         * expose), or, when no truth lane is in the class, when it keeps none.
         */
        fun matchedTruth(lanes: List<LaneInfo>, partition: List<List<Int>>, decision: RulingDecision, kept: Set<Int>): Boolean? {
            if (decision == RulingDecision.BOTH || lanes.none { it.truthCorrect != null }) return null
            val classLanes = partition.flatten().toSet()
            val truth = lanes.filter { it.truthCorrect == true && it.ordinal in classLanes }.map { it.ordinal }
            return if (truth.isEmpty()) kept.isEmpty() else kept.containsAll(truth)
        }

        /**
         * Whether the stored Arbitrate truth (`LaneInfo.truthCorrect`, `Ruling.matchedTruth`) may be shown for a case
         * first closed at [closedAt] (null while open) that stores [rulings]. Closing alone is not enough, because a
         * reset deletes the rulings and restores the lanes but keeps the case closed: the stored rulings must belong to
         * a concluded arbitration, so at least one was decided by the time the case was first closed (`closedAt` never
         * moves) or was made in a Room session that completion finished ([finishedSessions]). The rulings of an
         * arbitration re-run after a reset postdate `closedAt` and sit in unfinished sessions until it completes; a
         * closed case with no ruling stored (as right after a reset) reveals nothing.
         */
        fun truthRevealed(closedAt: Long?, rulings: List<Ruling>, finishedSessions: Set<String> = emptySet()): Boolean = closedAt != null && rulings.any { it.decidedAt <= closedAt || it.sessionId in finishedSessions }

        /** [truthRevealed], looking up only the sessions it needs in [sessions]. */
        suspend fun revealsTruth(closedAt: Long?, rulings: List<Ruling>, sessions: SessionRepository): Boolean {
            if (closedAt == null || rulings.isEmpty()) return false
            if (truthRevealed(closedAt, rulings)) return true
            val finished = rulings.map { it.sessionId }.distinct().filterTo(HashSet()) { sessions.get(it).getOrNull()?.isFinished == true }
            return truthRevealed(closedAt, rulings, finished)
        }

        /** Logs `guard.violation`: the guard, the lane, and the recipe (complexity guards) or the probe. */
        internal fun logGuardViolation(telemetry: TelemetryLogger, caseId: String, sessionId: String?, v: GuardViolation) {
            telemetry.log(TelemetryEvents.GUARD_VIOLATION, sessionId = sessionId, caseId = caseId) {
                putGuard("guard", v.guard)
                put("lane", v.lane)
                val recipe = v.recipe
                if (recipe != null) putRecipe("recipe", recipe) else putProbe("probe", v.probe)
            }
        }

        private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/**
 * One open arbitration of one case: a resumable [DifferentialFuzzer] plus the rulings made on it.
 *
 * - [events] runs epochs until the fuzzer finishes; cancel the collector to pause, collect again to resume. The
 *   session tracks classes, guard witnesses and completion from every event it passes on.
 * - [rule] applies a decision to an open class: persists the [Ruling], strikes lanes in Room and in the fuzzer, stores
 *   the class representative as a [Witness], and completes the arbitration when at most one lane survives or the
 *   fuzzer has finished with no open class left.
 * - Completion finishes the Room session (if one was started) and marks the case closed, after which stored truth may
 *   be shown ([isTruthRevealed]).
 */
class ArbitrationSession internal constructor(
    val case: CompiledCase,
    /** The case's lanes when the session opened (with `truthCorrect`; never show it unless [isTruthRevealed]). */
    val lanes: List<LaneInfo>,
    private val fuzzer: DifferentialFuzzer,
    val seed: Long,
    alreadyClosed: Boolean,
    private val truthRevealedAtOpen: Boolean,
    private val actorKind: ActorKind,
    private val actorId: String,
    private val deps: ArbitrateUseCase.Deps,
    initialGuardWitnesses: List<GuardViolation> = emptyList(),
    /** How many fuzz workers the engine runs (`BenchEngine.parallelism`). */
    val workers: Int = 1,
) {
    private val mutex = Mutex()

    @Volatile private var classMap: Map<Int, EquivalenceClass> = emptyMap()

    @Volatile private var active: Set<Int> = fuzzer.activeLanes

    @Volatile private var guardBreaks: List<GuardViolation> = initialGuardWitnesses

    @Volatile private var made: List<Ruling> = emptyList()

    @Volatile private var completed = false

    @Volatile private var closedCase = alreadyClosed

    @Volatile private var roomSessionId: String? = null

    val caseId: String get() = case.id

    /** The Room session id, once the first ruling started it. */
    val sessionId: String? get() = roomSessionId

    /** The classes seen so far, ascending id (a snapshot built from the events this session passed on). */
    val classes: List<EquivalenceClass> get() = classMap.values.sortedBy { it.id }

    val openClasses: List<EquivalenceClass> get() = classes.filter { it.isOpen }

    val activeLanes: Set<Int> get() = active

    /**
     * Guard witnesses: the complexity-guard violations that struck lanes when the session opened, then probes on which
     * every active lane agreed and broke a guard (`FuzzEvent.GuardBroken`).
     */
    val guardWitnesses: List<GuardViolation> get() = guardBreaks

    /** The rulings made in this session, oldest first, as stored (with `matchedTruth`; see [Ruling.revealedIf]). */
    val rulings: List<Ruling> get() = made

    val finishedReason: StopReason? get() = fuzzer.finished

    val executions: Long get() = fuzzer.executions

    /** True once arbitration completed in this session. */
    val isComplete: Boolean get() = completed

    /**
     * True when the case is closed (before or by this session). A case closed before a reset stays closed, so this
     * alone never decides whether truth shows: use [isTruthRevealed].
     */
    val isClosed: Boolean get() = closedCase

    /**
     * True when stored truth may be shown: this session completed the arbitration, or it opened on a concluded one
     * ([ArbitrateUseCase.truthRevealed]). False throughout an arbitration re-run after a reset until it completes.
     */
    val isTruthRevealed: Boolean get() = completed || truthRevealedAtOpen

    /** The fuzzer queue (Distill takes its best-covering entries as candidates). */
    fun queue(): List<QueueEntry> = fuzzer.queue()

    /** Epochs until the fuzzer finishes. Cold and resumable: each collection continues from the current epoch. */
    val events: Flow<FuzzEvent> = flow { emitAll(fuzzer.events()) }
        .onEach { observe(it) }
        .flowOn(deps.engineDispatcher)

    /** Runs one epoch and returns its events (tests and step-by-step drivers). */
    suspend fun runEpoch(): List<FuzzEvent> {
        val events = withContext(deps.engineDispatcher) { fuzzer.runEpoch() }
        for (e in events) observe(e)
        return events
    }

    /** Asks the fuzzer to finish (`StopReason.Cancelled`) at the next epoch boundary. Does not complete the case. */
    fun stop() = fuzzer.stop()

    /**
     * Applies [decision] to the open class [classId] (blueprint Section 4.3):
     *
     * | Decision | Strike | Status |
     * | --- | --- | --- |
     * | `Block(i)` | every active lane outside block i | Ruled |
     * | `BothAcceptable` | none | OpenClause |
     * | `Neither(expected)` | lanes of the class whose output differs from a non-blank `expected`; else every lane of the class | Ruled |
     */
    suspend fun rule(classId: Int, decision: ArbitrateDecision, thinkMillis: Long = 0): Result<RulingOutcome> = try {
        Result.success(mutex.withLock { applyRuling(classId, decision, thinkMillis) })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * Completes the arbitration now if it is over (at most one active lane, or the fuzzer finished with no open class).
     * Returns whether it is complete.
     */
    suspend fun concludeIfDone(): Boolean = mutex.withLock { maybeComplete() }

    private suspend fun applyRuling(classId: Int, decision: ArbitrateDecision, thinkMillis: Long): RulingOutcome {
        check(!completed) { "The arbitration of $caseId is complete" }
        val cls = classMap[classId] ?: throw NoSuchElementException("No class $classId")
        check(cls.status == ClassStatus.Open) { "Class $classId is already ${cls.status}" }
        val blocks = cls.partition.blocks
        val live = active
        val kind: RulingDecision
        var chosen: Int? = null
        var expected: String? = null
        val struck: List<Int>
        when (decision) {
            is ArbitrateDecision.Block -> {
                require(decision.index in blocks.indices) { "Block ${decision.index} is not in 0..${blocks.lastIndex}" }
                kind = RulingDecision.BLOCK
                chosen = decision.index
                struck = live.filter { it !in blocks[decision.index] }.sorted()
            }

            ArbitrateDecision.BothAcceptable -> {
                kind = RulingDecision.BOTH
                struck = emptyList()
            }

            is ArbitrateDecision.Neither -> {
                kind = RulingDecision.NEITHER
                expected = decision.expected?.trim()?.takeIf { it.isNotEmpty() }
                val wrong = if (expected == null) {
                    blocks.flatten()
                } else {
                    blocks.indices.filter { cls.outputsByBlock.getOrNull(it)?.trim() != expected }.flatMap { blocks[it] }
                }
                struck = wrong.filter { it in live }.sorted()
            }
        }
        val kept = blocks.flatten().filter { it !in struck }.toSet()
        val majority = cls.partition.majority()
        val sessionId = ensureSession()
        val now = deps.clock()
        val ruling = Ruling(
            id = deps.newId(),
            caseId = caseId,
            sessionId = sessionId,
            classKey = cls.key,
            partitionSignature = cls.partition.signature,
            representative = cls.representative,
            outputsByBlock = cls.outputsByBlock,
            decision = kind,
            chosenBlock = chosen,
            expected = expected,
            majorityBlock = blocks.indexOf(majority).coerceAtLeast(0),
            guardFlags = cls.guardFlags.map { RulingGuardFlag(it.blockIndex, it.guard) },
            struckLanes = struck,
            matchedTruth = ArbitrateUseCase.matchedTruth(lanes, blocks, kind, kept),
            thinkMillis = thinkMillis,
            decidedAt = now,
        )
        deps.rulings.save(ruling).getOrThrow()
        for (lane in struck) deps.cases.setLaneStatus(LaneInfo.idOf(caseId, lane), LaneStatus.STRUCK, ruling.id).getOrThrow()
        deps.witnesses.save(
            Witness(
                id = deps.newId(),
                caseId = caseId,
                sessionId = sessionId,
                probe = cls.representative,
                minimalProbe = cls.representative,
                isMinimal = false,
                splitKind = SplitKind.OUTPUT,
                partitionSignature = cls.partition.signature,
                classKey = cls.key,
                reductionEvaluations = 0,
                createdAt = now,
            ),
        ).getOrThrow()
        made = made + ruling
        logRuling(ruling, cls.partition.signature, chosen, kind)

        val status = if (kind == RulingDecision.BOTH) ClassStatus.OpenClause else ClassStatus.Ruled
        val survivors = live - struck.toSet()
        val events = withContext(deps.engineDispatcher) {
            val out = ArrayList(fuzzer.setStatus(cls.id, status))
            if (struck.isNotEmpty()) out += fuzzer.applyStrike(survivors)
            out
        }
        active = survivors
        for (e in events) track(e)
        val closed = maybeComplete()
        return RulingOutcome(ruling.revealedIf(closed), struck, survivors, events, closed)
    }

    private fun logRuling(ruling: Ruling, partition: String, chosen: Int?, kind: RulingDecision) {
        deps.telemetry.log(TelemetryEvents.RULING_DECIDED, sessionId = ruling.sessionId, caseId = caseId) {
            put("questionIndex", made.size)
            put("classKey", ruling.classKey)
            put("partition", partition)
            putProbe("representative", ruling.representative)
            put("decision", kind.name)
            put("chosenBlock", chosen)
            put("majorityBlock", ruling.majorityBlock)
            put("agreedWithMajority", kind == RulingDecision.BLOCK && chosen == ruling.majorityBlock)
            putJsonArray("guardFlags") {
                for (flag in ruling.guardFlags) {
                    addJsonObject {
                        put("block", flag.blockIndex)
                        putGuard("guard", flag.guard)
                    }
                }
            }
            put("matchedTruth", ruling.matchedTruth)
            put("thinkMs", ruling.thinkMillis)
            // Additive (Audit of Epic 12): the lanes this ruling struck, so a NEITHER with an expected output is exact.
            putJsonArray("struckLanes") { for (lane in ruling.struckLanes) add(lane) }
        }
    }

    private suspend fun ensureSession(): String = roomSessionId ?: deps.sessions.start(caseId, actorKind, actorId, seed, deps.platform).getOrThrow().id.also { roomSessionId = it }

    private suspend fun observe(event: FuzzEvent) {
        track(event)
        if (event is FuzzEvent.Finished) mutex.withLock { maybeComplete() }
    }

    private fun track(event: FuzzEvent) {
        when (event) {
            is FuzzEvent.ClassFound -> classMap = classMap + (event.cls.id to event.cls)

            is FuzzEvent.ClassUpdated -> classMap = classMap + (event.cls.id to event.cls)

            is FuzzEvent.ClassDropped -> classMap = classMap - event.id

            is FuzzEvent.GuardBroken -> {
                guardBreaks = guardBreaks + event.violation
                ArbitrateUseCase.logGuardViolation(deps.telemetry, caseId, roomSessionId, event.violation)
            }

            is FuzzEvent.Progress, is FuzzEvent.Finished -> Unit
        }
    }

    private suspend fun maybeComplete(): Boolean {
        if (completed) return true
        val finished = fuzzer.finished
        val over = active.size <= 1 || (finished != null && finished != StopReason.Cancelled && classMap.values.none { it.isOpen })
        if (!over) return false
        completed = true
        fuzzer.stop()
        roomSessionId?.let { deps.sessions.finish(it, SessionOutcome.WITNESS, endedAt = deps.clock()).getOrThrow() }
        deps.cases.markClosed(caseId, deps.clock(), efficiency = null).getOrThrow()
        closedCase = true
        roomSessionId?.let(::logConcluded)
        return true
    }

    /**
     * `session.concluded` for the Room session this arbitration finished (once: [completed] guards it). An arbitration
     * is never rated and has no graded probes, so only the outcome is set.
     */
    private fun logConcluded(sessionId: String) {
        deps.telemetry.log(TelemetryEvents.SESSION_CONCLUDED, sessionId = sessionId, caseId = caseId) {
            put("outcome", SessionOutcome.WITNESS.name)
            put("score", null as Double?)
            put("efficiency", null as Int?)
            putJsonObject("gradeCounts") {}
            put("ratingBefore", null as Double?)
            put("ratingAfter", null as Double?)
            put("resilienceBefore", null as Double?)
            put("resilienceAfter", null as Double?)
        }
    }
}
