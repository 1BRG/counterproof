package dev.counterproof.app.presentation.screens.bench.state

import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.data.telemetry.putProbe
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SessionConclusion
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.debrief.AttemptClassifier
import dev.counterproof.app.engine.debrief.AttemptFacts
import dev.counterproof.app.engine.debrief.GradedAttempt
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.proximity.GaugeReading
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.HintBrush
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.shrink.ShrinkFrame
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.presentation.screens.bench.HapticKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * The Bench's run pipeline for one open case (blueprint Section 4.1, "The 60 fps path", and Section 7.1).
 *
 * - **Gauge.** [readings] maps the editor's in-progress probe with `mapLatest` onto a single-threaded view of the
 *   engine dispatcher, so stale requests are dropped between runs and the [GaugeSession][BenchEngine.session] (not
 *   thread-safe) is confined to one thread. Readings slower than [COARSE_THRESHOLD] for [COARSE_STREAK] in a row
 *   (after [WARM_UP] readings) halve the Gauge fuel once and raise [coarse].
 * - **Haptics.** A tick when the gate index rises, a confirm when a split appears, a reject when a committed probe is
 *   Out of Contract; delivered through [onHaptic] (possibly off the main thread).
 * - **Commits.** [commit] runs with [RunConfig.Standard] on the same thread, opens the Room session on the first commit,
 *   stores the attempt and regrades the whole session with [AttemptClassifier].
 * - **Lineage.** With a [lineagePair], the Gauge, commits and reductions split only on that pair of revisions.
 * - **Reduction.** [reduce] streams [ShrinkFrame]s for a committed witness; [recordWitness] stores the [Witness] and
 *   regrades (a witness that does not shrink becomes a Minimal Witness).
 * - **Telemetry.** Commits log `probe.committed` (and `witness.found` for the session's first split), Reveals
 *   `reveal.used`, and a reduction that ran to its end `reduce.completed` with the frames each pass accepted. The ghost
 *   replay never goes through this controller, so it records nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunController(
    private val engine: BenchEngine,
    val case: CompiledCase,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val concludeSession: ConcludeSessionUseCase,
    private val sessionSeed: Long,
    private val platform: String,
    private val engineDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val onHaptic: (HapticKind) -> Unit = {},
    /** The Lineage pair `(S_i, S_i+1)` this session separates; null = the first pair that separates. */
    val lineagePair: Int? = null,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    /** When the case opened here: `witness.found` reports the time to the first split from it. */
    private val openedAt = clock()
    private val gaugeDispatcher = engineDispatcher.limitedParallelism(1)
    private val gaugeSession = engine.session(case).also { it.lineagePair = lineagePair }

    // Confined to gaugeDispatcher.
    private var gaugeConfig = RunConfig.Gauge
    private var readingCount = 0
    private var slowStreak = 0
    private var lastReading: GaugeReading? = null

    private val _coarse = MutableStateFlow(false)

    /** The Gauge runs at half fuel because this device is too slow for the full budget. */
    val coarse: StateFlow<Boolean> = _coarse.asStateFlow()

    private val mutex = Mutex()
    private var sessionId: String? = null
    private val _attempts = ArrayList<ProbeAttempt>()
    private val facts = ArrayList<AttemptFacts>()
    private val splitOutcomes = HashMap<Int, RunOutcome>()
    private var brushCount = 0L
    private var witnessLogged = false

    /** Accepted reduction frames per pass name, per committed witness ordinal (the latest reduction of each). */
    private val acceptedByPass = HashMap<Int, LinkedHashMap<String, Int>>()

    /** The session's committed probes in order, with their current grades. */
    val attempts: List<ProbeAttempt> get() = _attempts.toList()

    var graded: List<GradedAttempt> = emptyList()
        private set

    /** The latest stored witness of this session. */
    var witness: Witness? = null
        private set

    /** The Room session id once the first probe was committed. */
    val currentSessionId: String? get() = sessionId

    fun initialProbe(): Probe = engine.initialProbe(case)

    fun brushes(param: Int) = engine.brushes(case, param)

    /** Applies a brush with an RNG derived from the session seed and the number of brushes applied so far. */
    fun applyBrush(probe: Probe, param: Int, brushId: String, size: Int): Probe? = engine.applyBrush(case, probe, param, brushId, size, Rng(sessionSeed).fork(brushCount++))

    /**
     * The Hint's one-tap brush for [param] of [probe] (see [BenchEngine.selectHintBrush]), previewed with the RNG the
     * next [applyBrush] will use, so applying it puts exactly the previewed probe on the Bench. Never changes the
     * coverage frontier; runs on the gauge dispatcher, which owns the session's VM state.
     */
    suspend fun selectHintBrush(probe: Probe, param: Int, size: Int): HintBrush? = withContext(gaugeDispatcher) {
        val next = brushCount
        engine.selectHintBrush(gaugeSession, probe, param, size) { Rng(sessionSeed).fork(next) }
    }

    /** Gauge readings for every probe [probes] publishes; stale ones are dropped. */
    fun readings(probes: Flow<Probe>): Flow<GaugeReading> = probes.mapLatest { gaugeNow(it) }.flowOn(gaugeDispatcher)

    /** One Gauge reading, e.g. after a Reveal changed what the gate shows. */
    suspend fun gauge(probe: Probe): GaugeReading = withContext(gaugeDispatcher) { gaugeNow(probe) }

    private fun gaugeNow(probe: Probe): GaugeReading {
        val mark = timeSource.markNow()
        val reading = engine.gauge(case, probe, gaugeSession, gaugeConfig)
        noteFrameTime(mark.elapsedNow())
        val previous = lastReading
        lastReading = reading
        if (previous != null) {
            when {
                reading.split && !previous.split -> onHaptic(HapticKind.SplitConfirm)
                reading.valid && previous.valid && reading.targetKind == previous.targetKind && reading.gateIndex > previous.gateIndex -> onHaptic(HapticKind.GateTick)
            }
        }
        return reading
    }

    private fun noteFrameTime(elapsed: Duration) {
        if (++readingCount <= WARM_UP || _coarse.value) return
        slowStreak = if (elapsed > COARSE_THRESHOLD) slowStreak + 1 else 0
        if (slowStreak >= COARSE_STREAK) {
            gaugeConfig = gaugeConfig.copy(fuelLimit = gaugeConfig.fuelLimit / 2)
            _coarse.value = true
        }
    }

    /** Marks a sealed lane's gate as revealed, counting the Reveal on the session. [gateIndex] is the gate shown. */
    suspend fun reveal(lane: Int, gateIndex: Int? = null) {
        withContext(gaugeDispatcher) { gaugeSession.reveal(lane) }
        mutex.withLock {
            val sid = ensureSession()
            sessions.bumpCounts(sid, reveals = 1)
            telemetry.log(TelemetryEvents.REVEAL_USED, sessionId = sid, caseId = case.id) { put("gateIndex", gateIndex) }
        }
    }

    /**
     * Runs, stores and grades a committed probe. [dragSamples] is how many builder edits led to it since the previous
     * commit (telemetry only).
     */
    suspend fun commit(probe: Probe, viaBrush: String?, thinkMillis: Long, dragSamples: Int = 0): Commit {
        val outcome = withContext(gaugeDispatcher) { engine.run(case, probe, RunConfig.Standard, gaugeSession) }
        return mutex.withLock {
            val sid = ensureSession()
            val ordinal = _attempts.size + 1
            val reading = outcome.reading
            val size = ProbeSize.of(probe)
            val split = outcome.split != null
            facts += AttemptFacts(ordinal, outcome.valid, split, reading.proximity, outcome.pathSignature, size)
            graded = AttemptClassifier.classify(facts)
            val attempt = ProbeAttempt(
                id = SessionRepository.attemptId(sid, ordinal),
                sessionId = sid,
                ordinal = ordinal,
                probe = probe,
                valid = outcome.valid,
                split = split,
                proximity = reading.proximity,
                gateIndex = reading.gateIndex,
                gateCount = reading.gateCount,
                pathSignature = outcome.pathSignature,
                elements = size.elements,
                grade = graded.last().grade.name,
                viaBrush = viaBrush,
                thinkMillis = thinkMillis,
                createdAt = clock(),
            )
            sessions.recordAttempt(attempt)
            _attempts += attempt
            if (split) splitOutcomes[ordinal] = outcome
            if (!outcome.valid) onHaptic(HapticKind.ContractReject)
            logCommit(attempt, reading.targetKind.name, dragSamples)
            if (split && outcome.valid && !witnessLogged) {
                witnessLogged = true
                telemetry.log(TelemetryEvents.WITNESS_FOUND, sessionId = sid, caseId = case.id) {
                    putProbe("probe", probe)
                    put("splitKind", splitKindOf(outcome.split).name)
                    put("probesTotal", ordinal)
                    put("probesValid", _attempts.count { it.valid })
                    put("elapsedMs", (clock() - openedAt).coerceAtLeast(0))
                }
            }
            Commit(outcome, attempt)
        }
    }

    /** The reduction of committed witness [ordinal], on the engine dispatcher; null when it did not split. */
    fun reduce(ordinal: Int): Flow<ShrinkFrame>? {
        val outcome = splitOutcomes[ordinal] ?: return null
        val frames = engine.reduce(case, outcome) ?: return null
        val counts = LinkedHashMap<String, Int>()
        acceptedByPass[ordinal] = counts
        // Counted in the collector's context (after flowOn): one reduction is collected by one coroutine.
        return frames.flowOn(engineDispatcher).onEach { f -> if (!f.done) counts[f.pass] = (counts[f.pass] ?: 0) + 1 }
    }

    private fun logCommit(attempt: ProbeAttempt, targetKind: String, dragSamples: Int) {
        telemetry.log(TelemetryEvents.PROBE_COMMITTED, sessionId = attempt.sessionId, caseId = case.id) {
            put("ordinal", attempt.ordinal)
            putProbe("probe", attempt.probe)
            put("valid", attempt.valid)
            put("split", attempt.split)
            put("proximity", attempt.proximity)
            put("gateIndex", attempt.gateIndex)
            put("gateCount", attempt.gateCount)
            put("targetKind", targetKind)
            put("pathSignature", StableHash.hex(attempt.pathSignature))
            put("elements", attempt.elements)
            put("thinkMs", attempt.thinkMillis)
            put("viaBrush", attempt.viaBrush)
            put("dragSamples", dragSamples)
        }
    }

    /** Stores the witness committed as [ordinal] with its reduction's [final] frame, and regrades the session. */
    suspend fun recordWitness(ordinal: Int, final: ShrinkFrame): Witness = mutex.withLock {
        val outcome = requireNotNull(splitOutcomes[ordinal]) { "Attempt $ordinal did not split" }
        val sid = ensureSession()
        val reduced = final.pass != BenchEngine.NOT_FAILING
        val minimalProbe = if (reduced) final.probe else outcome.probe
        if (reduced) facts[ordinal - 1] = facts[ordinal - 1].copy(reducedSize = ProbeSize.of(minimalProbe))
        val before = graded
        graded = AttemptClassifier.classify(facts)
        for ((i, g) in graded.withIndex()) {
            if (before.getOrNull(i)?.grade == g.grade) continue
            _attempts[i] = _attempts[i].copy(grade = g.grade.name)
            sessions.setGrade(_attempts[i].id, g.grade.name)
        }
        val stored = Witness(
            id = "$sid#w$ordinal",
            caseId = case.id,
            sessionId = sid,
            probe = outcome.probe,
            minimalProbe = minimalProbe,
            isMinimal = reduced && final.minimal,
            splitKind = splitKindOf(outcome.split),
            partitionSignature = outcome.partition.signature,
            splitText = splitText(outcome),
            reductionEvaluations = final.evaluations,
            createdAt = clock(),
        )
        witnesses.save(stored)
        witness = stored
        if (final.done) {
            telemetry.log(TelemetryEvents.REDUCE_COMPLETED, sessionId = sid, caseId = case.id) {
                put("fromElements", ProbeSize.of(outcome.probe).elements)
                put("toElements", ProbeSize.of(minimalProbe).elements)
                put("evaluations", final.evaluations)
                put("minimal", stored.isMinimal)
                putJsonObject("acceptedByPass") {
                    for ((pass, count) in acceptedByPass[ordinal].orEmpty()) put(pass, count)
                }
            }
        }
        stored
    }

    /**
     * Stores committed witness [ordinal] when its reduction was interrupted (the case was left mid-reduction): as far as
     * [reached] got if that frame still fails, else unreduced; never marked minimal. Null when [ordinal] did not split
     * or a witness is already stored for it.
     */
    suspend fun recordInterruptedWitness(ordinal: Int, reached: ShrinkFrame?): Witness? {
        val outcome = splitOutcomes[ordinal] ?: return null
        val stored = witness
        if (stored != null && stored.id == "${stored.sessionId}#w$ordinal") return null
        val size = ProbeSize.of(outcome.probe)
        val frame = reached?.takeIf { it.pass != BenchEngine.NOT_FAILING }?.copy(done = false, minimal = false)
            ?: ShrinkFrame(outcome.probe, BenchEngine.NOT_FAILING, reached?.evaluations ?: 0, size, size, done = false, minimal = false)
        return recordWitness(ordinal, frame)
    }

    /**
     * Concludes the Room session through [ConcludeSessionUseCase] (grades, Efficiency, Rigor and Resilience, closing
     * the case on a witness); null when no commit or Reveal ever opened one. Waits for an attempt or witness write in
     * progress (the controller's lock). The use case is idempotent, so a second call only summarises.
     */
    suspend fun conclude(outcome: SessionOutcome): Result<SessionConclusion>? {
        val sid = mutex.withLock { sessionId } ?: return null
        return concludeSession(sid, outcome, clock())
    }

    /** Ends the session as abandoned, if one was opened (a session that found a witness still concludes as one). */
    suspend fun abandon(): Result<SessionConclusion>? = conclude(SessionOutcome.ABANDONED)

    /** Opens the Room session on first use. Persistence failures are logged by the repository; the Bench keeps going. */
    private suspend fun ensureSession(): String {
        sessionId?.let { return it }
        val id = sessions.start(case.id, ActorKind.HUMAN, BenchSession.ACTOR_ME, sessionSeed, platform).getOrNull()?.id ?: "local-${clock()}"
        sessionId = id
        return id
    }

    private fun splitText(outcome: RunOutcome): String = when (val split = outcome.split) {
        is Split.Output -> outcome.lanes.joinToString(" · ") { "${case.lanes[it.lane].label} ${it.valueText}" }
        is Split.State -> "line ${split.line}: ${split.what}"
        is Split.Cost -> "${case.lanes[split.lane].label} spent ${split.fuel} of ${split.budget}"
        is Split.Guarded -> split.violation.detail
        null -> ""
    }

    /** A committed probe and its full outcome. */
    data class Commit(val outcome: RunOutcome, val attempt: ProbeAttempt)

    companion object {
        val COARSE_THRESHOLD: Duration = 12.milliseconds
        const val COARSE_STREAK = 3
        const val WARM_UP = 3

        /** A probe as Kotlin-like literals, one per parameter: `[0, 0]`, `3, 5L`. */
        fun probeText(probe: Probe): String = probe.values.joinToString(", ") { ProbeCodec.render(ProbeCodec.encode(it)) }

        /** The element count of one value (scalars 1, sequences their length). */
        fun elementsOf(value: ProbeValue): Int = ProbeSize.elementsOf(value)

        fun splitKindOf(split: Split?): SplitKind = when (split) {
            is Split.State -> SplitKind.STATE
            is Split.Cost -> SplitKind.COST
            is Split.Guarded -> SplitKind.GUARD
            is Split.Output, null -> SplitKind.OUTPUT
        }
    }
}
