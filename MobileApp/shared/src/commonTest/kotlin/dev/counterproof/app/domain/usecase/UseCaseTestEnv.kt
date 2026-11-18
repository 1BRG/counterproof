package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlin.coroutines.CoroutineContext

/**
 * The real repositories over [FakeBenchDatabase], the real engine and the real bundled `longest-run` case, for the
 * Epic 7 use-case tests.
 */
class UseCaseTestEnv private constructor(val context: CoroutineContext, val settings: SettingsRepository, val spec: CaseSpec) {
    val db = FakeBenchDatabase()
    val engine = BenchEngine()
    val case: CompiledCase = CaseFixtures.compile(spec)
    private var ids = 0
    var now = DAY_100 + 1_000L

    val cases = db.caseRepository(context)
    val sessions = db.sessionRepository(context, clock = { now }, newId = { "s${++ids}" })
    val witnesses = db.witnessRepository(context)
    val ratings = db.ratingRepository(context, settings)
    val capsules = db.capsuleRepository(context)

    suspend fun install(spec: CaseSpec = this.spec, source: CaseSource = CaseSource.BUNDLED) {
        cases.install(spec, source, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
    }

    suspend fun start(actorKind: ActorKind = ActorKind.HUMAN, actorId: String = BenchSession.ACTOR_ME): String = sessions.start(CASE_ID, actorKind, actorId, seed = 42, platform = "desktop-jvm").getOrThrow().id

    /** Runs [probe] on the real engine and stores it as attempt [ordinal] of [sessionId], as the Bench does. */
    suspend fun attempt(sessionId: String, ordinal: Int, probe: Probe): ProbeAttempt {
        val outcome = engine.run(case, probe)
        val attempt = ProbeAttempt(
            id = "$sessionId#$ordinal",
            sessionId = sessionId,
            ordinal = ordinal,
            probe = probe,
            valid = outcome.valid,
            split = outcome.split != null,
            proximity = outcome.reading.proximity,
            gateIndex = outcome.reading.gateIndex,
            gateCount = outcome.reading.gateCount,
            pathSignature = outcome.pathSignature,
            elements = ProbeSize.of(probe).elements,
            thinkMillis = 0,
            createdAt = now,
        )
        sessions.recordAttempt(attempt).getOrThrow()
        return attempt
    }

    suspend fun witness(sessionId: String?, probe: Probe, minimal: Probe = probe, isMinimal: Boolean = false, id: String = "w${++ids}"): Witness {
        val w = Witness(
            id = id,
            caseId = CASE_ID,
            sessionId = sessionId,
            probe = probe,
            minimalProbe = minimal,
            isMinimal = isMinimal,
            splitKind = SplitKind.OUTPUT,
            partitionSignature = "0|1",
            reductionEvaluations = 0,
            createdAt = now,
        )
        witnesses.save(w).getOrThrow()
        return w
    }

    companion object {
        const val CASE_ID = "longest-run"
        const val DAY_100 = 100L * 86_400_000L

        fun ints(vararg xs: Int) = Probe(ProbeValue.IntArrV(xs.toList()))

        val RAW = ints(7, 3, 3, 9, 4, 4, 8, 1, 6)
        val MINIMAL = ints(0, 0)

        suspend fun TestScope.useCaseEnv(context: CoroutineContext, install: Boolean = true): UseCaseTestEnv {
            val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
            runCurrent()
            val env = UseCaseTestEnv(context, settings, CaseFixtures.loadSpec(CASE_ID))
            if (install) env.install()
            return env
        }
    }
}
