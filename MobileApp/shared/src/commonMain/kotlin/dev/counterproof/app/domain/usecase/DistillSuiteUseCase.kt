@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RulingRepository
import dev.counterproof.app.data.repository.SuiteRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.DistilledSuite
import dev.counterproof.app.domain.model.Ruling
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.distill.DistillResult
import dev.counterproof.app.engine.distill.KillMatrix
import dev.counterproof.app.engine.distill.SetCoverDistiller
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.GuardFlag
import dev.counterproof.app.engine.fuzz.QueueEntry
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Live inputs from an open arbitration (all optional): its [classes] (with their statuses), the fuzzer [queueProbes],
 * the probes of `GuardBroken` events ([guardWitnesses]), its [seed] and [discriminatingProbes] (executions) for the
 * suite header, and [rulingNotes] (class key, live or as ruled, to a note that names the emitted test).
 */
data class DistillInputs(
    val classes: List<EquivalenceClass>? = null,
    val queueProbes: List<QueueEntry> = emptyList(),
    val guardWitnesses: List<Probe> = emptyList(),
    val seed: Long? = null,
    val discriminatingProbes: Long? = null,
    val rulingNotes: Map<String, String> = emptyMap(),
)

/**
 * A distilled and stored suite: the saved [suite], the [matrix] (rows = candidates, columns = obligations) and the
 * engine's [distilled] result (candidates, runs, greedy steps for `KillMatrixView`), plus the [kotlinSource].
 */
data class DistillSuiteResult(
    val suite: DistilledSuite,
    val matrix: KillMatrix,
    val distilled: DistillResult,
    val kotlinSource: String,
)

/**
 * Distill (blueprint Section 4.5): turns a case's witnesses and rulings into a minimal `kotlin.test` suite.
 *
 * Candidates come from [DistillInputs] when an arbitration is open, else from Room: the case's rulings (each ruled
 * class rebuilt from its stored representative, partition, outputs and decision) and its stored witnesses, plus the
 * manifest's reference witness. The accepted lane is the Reference (Refute), the last revision (Lineage) or the
 * lowest-numbered surviving lane (Arbitrate); struck or suspect lanes get Kill obligations. Classes ruled both
 * acceptable become `// OPEN CLAUSE` comments. The suite is saved through [SuiteRepository], and a saved suite logs
 * `suite.distilled` (a matrix rebuilt without saving logs nothing).
 */
class DistillSuiteUseCase(
    private val engine: BenchEngine,
    private val cases: CaseRepository,
    private val witnesses: WitnessRepository,
    private val rulings: RulingRepository,
    private val suites: SuiteRepository,
    private val engineDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
    /** Keeps the newest saved results in memory, so a suite reopened from the Ledger shows its matrix at once. */
    private val cache: DistillResultCache? = null,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    /**
     * Distills [caseId]. With [save] false nothing is stored (the result's suite id is fresh and unsaved): the Distill
     * screen uses it to rebuild the matrix of a stored suite.
     */
    suspend operator fun invoke(caseId: String, inputs: DistillInputs = DistillInputs(), save: Boolean = true): Result<DistillSuiteResult> = try {
        Result.success(distill(caseId, inputs, save))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** The cached result of the stored suite [suiteId], if this process distilled it. */
    fun cached(suiteId: String): DistillSuiteResult? = cache?.get(suiteId)

    private suspend fun distill(caseId: String, inputs: DistillInputs, save: Boolean): DistillSuiteResult {
        val spec = cases.loadSpec(caseId).getOrThrow() ?: throw NoSuchElementException("No case $caseId")
        val case = withContext(engineDispatcher) {
            when (val compiled = engine.compile(spec)) {
                is CompileOutcome.Success -> compiled.case
                is CompileOutcome.Failure -> throw IllegalStateException("Case $caseId does not compile: ${compiled.diagnostics.firstOrNull()}")
            }
        }
        val lanes = cases.getLanes(caseId).getOrThrow()
        val active = lanes.filter { !it.isStruck }.map { it.ordinal }.toSet()
        val activeForClaim = if (case.claim is Claim.Arbitrate) active else null
        val accepted = SetCoverDistiller.acceptedLane(case.claim, activeForClaim)
        val killLanes = SetCoverDistiller.killLanes(case.claim, activeForClaim)

        val ruled = rulings.byCase(caseId).getOrThrow()
        val fromRulings = storedClasses(ruled)
        // A class ruled both acceptable stays an open clause even after a later strike closed or merged it in the
        // fuzzer; its representative is never asserted as a test.
        val openClauses = ((inputs.classes.orEmpty() + fromRulings).filter { it.status == ClassStatus.OpenClause }).distinctBy { it.representative }
        val clauseProbes = openClauses.map { it.representative }.toSet()
        val classes = (inputs.classes ?: fromRulings).filter { it.representative !in clauseProbes }
        val stored = witnesses.observeByCase(caseId).first()
        val sealed = (stored.map { it.minimalProbe } + listOfNotNull(spec.manifest.referenceWitness)).filter { it !in clauseProbes }.distinct()
        val candidates = SetCoverDistiller.candidates(classes, inputs.guardWitnesses, sealed, inputs.queueProbes)
            .filter { it.probe !in clauseProbes }
            .map { c ->
                // A strike re-keys a class, so a note also matches the key it had when it was ruled.
                val note = classes.firstOrNull { it.representative == c.probe }?.let { inputs.rulingNotes[it.key] }
                    ?: ruled.lastOrNull { it.representative == c.probe }?.let { inputs.rulingNotes[it.classKey] }
                if (note != null) c.copy(note = note) else c
            }
        val (result, source) = withContext(engineDispatcher) {
            val r = engine.distill(case, candidates, accepted, killLanes)
            r to engine.testSuite(case, r, openClauses, inputs.seed, inputs.discriminatingProbes ?: r.candidates.size.toLong())
        }
        val suite = DistilledSuite(
            id = newId(),
            caseId = caseId,
            testsJson = testsJson(result),
            candidateCount = result.candidates.size,
            obligationCount = result.matrix.obligations.size,
            uncoverableCount = result.set.uncoverable.size,
            kotlinSource = source,
            createdAt = clock(),
        )
        val out = DistillSuiteResult(suite, result.matrix, result, source)
        if (save) {
            suites.save(suite).getOrThrow()
            cache?.put(out)
            telemetry.log(TelemetryEvents.SUITE_DISTILLED, caseId = caseId) {
                put("candidates", suite.candidateCount)
                put("obligations", suite.obligationCount)
                put("selected", result.set.tests.size)
                put("uncoverable", suite.uncoverableCount)
            }
        }
        return out
    }

    companion object {
        /**
         * The classes behind stored rulings, newest ruling per class key: BOTH becomes [ClassStatus.OpenClause], the
         * others [ClassStatus.Ruled]. Ids are the ruling order.
         */
        fun storedClasses(rulings: List<Ruling>): List<EquivalenceClass> = rulings
            .associateBy { it.classKey }
            .values
            .mapIndexed { i, r ->
                EquivalenceClass(
                    id = i,
                    key = r.classKey,
                    partition = r.partition,
                    representative = r.representative,
                    outputsByBlock = r.outputsByBlock,
                    count = 1,
                    firstEpoch = 0,
                    guardFlags = r.guardFlags.map { GuardFlag(it.blockIndex, it.guard) },
                    status = if (r.decision == RulingDecision.BOTH) ClassStatus.OpenClause else ClassStatus.Ruled,
                )
            }

        /** How many tests a stored suite's [testsJson] holds (0 when it is not a JSON array). */
        fun storedTestCount(testsJson: String): Int = try {
            Json.parseToJsonElement(testsJson).jsonArray.size
        } catch (e: IllegalArgumentException) {
            0
        }

        /** The chosen tests as JSON:`[{ "probe": {...}, "origin": "...", "note"?, "result"? (hex), "text"?, "trap"? }]`. */
        fun testsJson(result: DistillResult): String = buildJsonArray {
            for (t in result.set.tests) {
                val candidate = result.candidates[t]
                val run = result.acceptedRun(t)
                add(
                    buildJsonObject {
                        put("probe", Json.parseToJsonElement(ProbeJson.encode(candidate.probe)))
                        put("origin", JsonPrimitive(candidate.origin.name))
                        candidate.note?.let { put("note", JsonPrimitive(it)) }
                        run?.result?.let {
                            put("result", JsonPrimitive(it.hex))
                            put("text", JsonPrimitive(it.text))
                        }
                        run?.trap?.let { put("trap", JsonPrimitive(it.kind.name)) }
                    },
                )
            }
        }.toString()
    }
}

/**
 * The newest [capacity] saved Distill results by suite id (a Koin single). Room keeps only the suite's source and
 * counts; the kill matrix and the greedy steps live here until the process ends.
 */
class DistillResultCache(private val capacity: Int = 8) {
    @Volatile private var entries: List<DistillSuiteResult> = emptyList()

    fun put(result: DistillSuiteResult) {
        entries = (listOf(result) + entries.filter { it.suite.id != result.suite.id }).take(capacity)
    }

    fun get(suiteId: String): DistillSuiteResult? = entries.firstOrNull { it.suite.id == suiteId }
}
