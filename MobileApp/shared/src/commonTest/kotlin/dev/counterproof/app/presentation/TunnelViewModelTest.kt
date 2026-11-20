@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.CurveFitter
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.presentation.components.tunnel.TunnelHoverUi
import dev.counterproof.app.presentation.components.tunnel.TunnelPlotMath
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.tunnel.TunnelEffect
import dev.counterproof.app.presentation.screens.tunnel.TunnelUiEvent
import dev.counterproof.app.presentation.screens.tunnel.TunnelUiState
import dev.counterproof.app.presentation.screens.tunnel.TunnelViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * The Wind Tunnel on the bundled S01 `quicksort-first-pivot` (budget 64·n log n): real sweeps on the real engine,
 * the real repositories over in-memory DAOs, the real conclude and seal use cases.
 */
class TunnelViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val settings: SettingsRepository, val dispatcher: TestDispatcher) {
        val db = FakeBenchDatabase()
        var now = 100L * 86_400_000L
        private var ids = 0
        val engine = BenchEngine()
        val cases = db.caseRepository(dispatcher)
        val sessions = db.sessionRepository(dispatcher, clock = { now }, newId = { "s${++ids}" })
        val witnesses = db.witnessRepository(dispatcher)
        val tunnels = db.tunnelRepository(dispatcher)
        val ratings = db.ratingRepository(dispatcher, settings)
        val capsules = db.capsuleRepository(dispatcher)
        val conclude = ConcludeSessionUseCase(sessions, witnesses, cases, ratings)
        val seal = SealWitnessUseCase(
            cases = cases,
            witnesses = witnesses,
            capsules = capsules,
            engine = engine,
            engineDispatcher = dispatcher,
            platform = "desktop-jvm",
            clock = { now },
            newId = { "cap${++ids}" },
        )

        fun viewModel(caseId: String = S01) = TunnelViewModel(
            caseId = caseId,
            cases = cases,
            engine = engine,
            tunnels = tunnels,
            sessions = sessions,
            witnesses = witnesses,
            concludeSession = conclude,
            sealWitness = seal,
            settings = settings,
            engineDispatcher = dispatcher,
            clock = { now++ },
            newId = { "w${++ids}" },
            platform = "desktop",
        )
    }

    private suspend fun TestScope.env(caseId: String = S01): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val e = Env(settings, main)
        e.cases.install(CaseFixtures.loadSpec(caseId), CaseSource.BUNDLED, corpusVersion = 4, sortOrder = 0, createdAt = 0).getOrThrow()
        return e
    }

    private suspend fun TestScope.opened(e: Env, caseId: String = S01): TunnelViewModel = e.viewModel(caseId).also { advanceUntilIdle() }

    private val TunnelViewModel.state: TunnelUiState get() = uiState.value

    private fun TestScope.sweep(vm: TunnelViewModel, family: String) {
        vm.onUiEvent(TunnelUiEvent.RunFamily(family))
        advanceUntilIdle()
    }

    @Test
    fun `opens S01 with its budget, sizes, sweepable families and a default selection`() = runTest {
        val e = env()
        val vm = opened(e)
        val s = vm.state
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals("Quicksort, first pivot", s.caseTitle)
        assertEquals(ClaimKind.STRESS, s.claim)
        assertTrue(s.isStress)
        assertEquals("a", s.sizeParam)
        assertEquals(listOf(16, 32, 64, 128, 256, 512, 1024), s.sizes)
        assertEquals("64·n log n", s.budget?.label)
        val ids = s.families.map { it.id }
        assertTrue("sorted-up" in ids && "random" in ids, "$ids")
        assertTrue(ids.none { it in setOf("single", "empty") }, "fixed-size families are not swept: $ids")
        assertEquals(setOf("sorted-up", "sorted-down", "random"), s.selectedFamilies.map { it.id }.toSet())
        assertTrue(s.canRun)
        assertTrue(s.series.isEmpty())
        assertNull(s.verdict)
        assertFalse(s.closed)
    }

    @Test
    fun `random stays within budget, fits n log n and is stored without a witness or a session`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        sweep(vm, "random")

        val s = vm.state
        assertFalse(s.running)
        val series = s.series.single()
        assertEquals("0:random", series.key)
        assertEquals(7, series.points.size)
        assertTrue(series.points.none { it.overBudget })
        assertEquals(ComplexityClass.N_LOG_N, series.fit?.best)
        val verdict = assertNotNull(s.verdict)
        assertTrue(verdict.withinBudget)
        assertFalse(verdict.failed)
        assertNull(verdict.witnessId)
        assertTrue(s.families.first { it.id == "random" }.swept)

        val runs = e.tunnels.observeByCase(S01).first()
        val run = runs.single()
        assertEquals("random", run.family)
        assertEquals(ComplexityClass.N_LOG_N, run.fittedClass)
        assertNull(run.overBudgetAtN)
        assertEquals(series.points.map { it.fuel }, run.points.map { it.fuel })
        assertTrue(e.witnesses.observeByCase(S01).first().isEmpty())
        assertTrue(e.sessions.observeByCase(S01).first().isEmpty())
        assertFalse(assertNotNull(e.cases.getCase(S01).getOrThrow()).isClosed)
    }

    @Test
    fun `sorted-up breaks the budget at 64, stores its recipe witness, concludes a session and closes the case`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        sweep(vm, "sorted-up")

        val s = vm.state
        val series = s.series.single()
        assertEquals(listOf(16, 32), series.points.filter { !it.overBudget }.map { it.n })
        assertEquals(ComplexityClass.N_SQUARED, series.fit?.best)
        val verdict = assertNotNull(s.verdict)
        assertTrue(verdict.failed)
        assertEquals(64, verdict.overBudgetAtN)
        assertEquals("Sorted ↑", verdict.failingFamily, "the verdict names the brush by its label")
        assertEquals(0, verdict.failingLane)
        assertEquals(35_362, verdict.fuelAtBreak)
        assertEquals(s.budget?.at(64), verdict.budgetAtBreak)
        assertEquals("n^2", verdict.fittedLabel)
        assertTrue(verdict.classExceeded)
        assertTrue(verdict.hasRecipe)
        assertTrue(s.canSeal)
        assertTrue(s.families.first { it.id == "sorted-up" }.overBudget)

        val witness = e.witnesses.observeByCase(S01).first().single()
        assertEquals(verdict.witnessId, witness.id)
        assertEquals(SplitKind.COST, witness.splitKind)
        assertTrue(witness.isMinimal)
        val recipe = assertNotNull(witness.recipe)
        assertEquals(ProbeRecipe("sorted-up", 64, 42L, recipe.defaults), recipe)
        assertEquals(witness.probe, witness.minimalProbe)

        val session = e.sessions.observeByCase(S01).first().single()
        assertEquals(ActorKind.HUMAN, session.actorKind)
        assertEquals(BenchSession.ACTOR_ME, session.actorId)
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertNotNull(session.efficiency)
        assertEquals(witness.sessionId, session.id)
        val attempt = e.sessions.attempts(session.id).getOrThrow().single()
        assertTrue(attempt.valid && attempt.split)
        assertEquals("sorted-up", attempt.viaBrush)
        assertTrue(assertNotNull(e.cases.getCase(S01).getOrThrow()).isClosed)
        assertTrue(s.closed)
        assertEquals(1, e.tunnels.observeByCase(S01).first().size)

        // Sweeping it again replaces the stored run and neither stores a second witness nor re-rates.
        sweep(vm, "sorted-up")
        assertEquals(1, e.tunnels.observeByCase(S01).first().size)
        assertEquals(1, e.witnesses.observeByCase(S01).first().size)
        assertEquals(1, e.sessions.observeByCase(S01).first().size)
    }

    @Test
    fun `seal recipe seals a verified cost capsule and asks to open it`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        val effects = mutableListOf<TunnelEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        sweep(vm, "sorted-up")

        vm.onUiEvent(TunnelUiEvent.SealRecipe)
        assertTrue(vm.state.sealing)
        assertFalse(vm.state.canSeal)
        advanceUntilIdle()

        assertFalse(vm.state.sealing)
        val open = effects.filterIsInstance<TunnelEffect.OpenCapsule>().single()
        val capsule = assertNotNull(e.capsules.get(open.capsuleId).getOrThrow())
        assertEquals(S01, capsule.caseId)
        assertTrue(capsule.verifiedHere, capsule.verifyDetail)
        assertEquals(vm.state.verdict?.witnessId, capsule.witnessId)
    }

    @Test
    fun `family selection, series visibility, guide selection and hover`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)

        vm.onUiEvent(TunnelUiEvent.FamilyToggled("sorted-up"))
        assertFalse(vm.state.families.first { it.id == "sorted-up" }.selected)
        vm.onUiEvent(TunnelUiEvent.FamilyToggled("sorted-up"))
        assertTrue(vm.state.families.first { it.id == "sorted-up" }.selected)
        val before = vm.state
        vm.onUiEvent(TunnelUiEvent.FamilyToggled("no-such-family"))
        assertEquals(before, vm.state, "unknown families change nothing")

        sweep(vm, "random")
        sweep(vm, "sorted-up")
        var s = vm.state
        assertEquals(listOf("0:sorted-up", "0:random"), s.series.map { it.key }, "series follow the family order")
        assertEquals("0:sorted-up", s.selectedSeriesKey, "the failing series carries the guide lines")
        assertTrue(s.series.map { it.marker }.distinct().size == 2 && s.series.map { it.hue }.distinct().size == 2)

        vm.onUiEvent(TunnelUiEvent.SeriesVisibilityToggled("0:random"))
        assertFalse(vm.state.series.first { it.key == "0:random" }.visible)
        assertEquals("1 series · Sorted ↑ n^2 · over budget at n = 64", TunnelPlotMath.stateDescription(vm.state.series, vm.state.budget))
        vm.onUiEvent(TunnelUiEvent.SeriesVisibilityToggled("0:random"))
        assertTrue(vm.state.series.all { it.visible })

        vm.onUiEvent(TunnelUiEvent.SeriesSelected("0:random"))
        assertEquals("0:random", vm.state.selectedSeriesKey)
        vm.onUiEvent(TunnelUiEvent.SeriesSelected("9:nothing"))
        assertEquals("0:random", vm.state.selectedSeriesKey)

        s = vm.state
        val point = s.series.first().points[2]
        val hover = TunnelHoverUi.of(s.series.first(), point, s.budget)
        vm.onUiEvent(TunnelUiEvent.PointHovered(hover))
        assertEquals(hover, vm.state.hovered)
        assertTrue(hover.text.contains("n = 64") && hover.text.contains("fit n^2"), hover.text)
        vm.onUiEvent(TunnelUiEvent.PointHovered(null))
        assertNull(vm.state.hovered)
    }

    @Test
    fun `run sweep runs every selected family`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        vm.onUiEvent(TunnelUiEvent.FamilyToggled("sorted-down"))
        vm.onUiEvent(TunnelUiEvent.RunSweep)
        assertTrue(vm.state.running)
        assertFalse(vm.state.canRun)
        advanceUntilIdle()

        val s = vm.state
        assertFalse(s.running)
        assertEquals(setOf("0:sorted-up", "0:random"), s.series.map { it.key }.toSet())
        assertEquals(setOf("sorted-up", "random"), e.tunnels.observeByCase(S01).first().map { it.family }.toSet())
        assertEquals(64, s.verdict?.overBudgetAtN)
        assertTrue(s.families.filter { it.selected }.all { it.swept })
    }

    @Test
    fun `reopening restores the stored sweeps with their full fit and verdict`() = runTest(timeout = 3.minutes) {
        val e = env()
        val first = opened(e)
        sweep(first, "sorted-up")
        sweep(first, "random")
        val swept = first.state

        val again = opened(e)
        val s = again.state
        assertEquals(swept.series.map { it.key }.toSet(), s.series.map { it.key }.toSet())
        for (restored in s.series) {
            val original = swept.series.first { it.key == restored.key }
            assertEquals(original.points, restored.points)
            val fit = assertNotNull(restored.fit)
            assertEquals(original.fit, fit, "constant, truncation and label come back from the stored points")
            assertEquals(CurveFitter().fit(e.tunnels.observeByCase(S01).first().first { it.family == restored.family }.points), fit)
        }
        val verdict = assertNotNull(s.verdict)
        assertEquals(swept.verdict, verdict)
        assertEquals(64, verdict.overBudgetAtN)
        assertNotNull(verdict.witnessId)
        assertTrue(s.closed)
        assertFalse(s.running)
    }

    @Test
    fun `cancel sweep stops between runs and stores nothing`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        // Cancel as soon as the second point is published (an unconfined collector runs inside the update).
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.first { s -> s.series.any { it.points.size >= 2 } }
            vm.cancelSweep()
        }
        vm.onUiEvent(TunnelUiEvent.RunFamily("sorted-up"))
        advanceUntilIdle()

        var s = vm.state
        assertFalse(s.running)
        val partial = s.series.single()
        assertFalse(partial.running)
        assertEquals(listOf(16, 32), partial.points.map { it.n }, "the sweep stopped before the third size")
        assertTrue(s.families.none { it.running })
        assertTrue(e.tunnels.observeByCase(S01).first().isEmpty(), "a cancelled sweep is not stored")
        assertTrue(e.witnesses.observeByCase(S01).first().isEmpty())
        assertTrue(e.sessions.observeByCase(S01).first().isEmpty())

        // StopSweep with nothing running is harmless, and the next sweep runs to the end.
        vm.onUiEvent(TunnelUiEvent.StopSweep)
        sweep(vm, "sorted-up")
        s = vm.state
        assertEquals(64, s.verdict?.overBudgetAtN)
        assertEquals(1, e.tunnels.observeByCase(S01).first().size)
    }

    // ── Audit of Epic 9 ──────────────────────────────────────────────────────

    @Test
    fun `a breach after the Tunnel closed the case stores its witness but never opens or rates a second session`() = runTest(timeout = 3.minutes) {
        val e = env()
        sweep(opened(e), "sorted-up")
        val history = e.ratings.observeHistory(BenchSession.ACTOR_ME).first()
        assertEquals(1, history.size)
        val resilience = assertNotNull(e.cases.getCase(S01).getOrThrow()).resilience

        // Reopened, a different family breaks the budget with a different recipe.
        val again = opened(e)
        assertTrue(again.state.closed)
        sweep(again, "sorted-down")

        assertEquals(64, again.state.verdict?.overBudgetAtN)
        val stored = e.witnesses.observeByCase(S01).first()
        assertEquals(setOf("sorted-up", "sorted-down"), stored.mapNotNull { it.recipe?.family }.toSet())
        assertNull(stored.first { it.recipe?.family == "sorted-down" }.sessionId, "the later witness belongs to no session")
        assertEquals(1, e.sessions.observeByCase(S01).first().size, "no second player session")
        assertEquals(history, e.ratings.observeHistory(BenchSession.ACTOR_ME).first(), "Rigor is not rated again")
        assertEquals(resilience, assertNotNull(e.cases.getCase(S01).getOrThrow()).resilience, "nor is the case's Resilience")
    }

    @Test
    fun `one run over two breaching families concludes one session that owns only the witness it recorded`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        vm.onUiEvent(TunnelUiEvent.FamilyToggled("random"))
        assertEquals(setOf("sorted-up", "sorted-down"), vm.state.selectedFamilies.map { it.id }.toSet())
        vm.onUiEvent(TunnelUiEvent.RunSweep)
        advanceUntilIdle()

        assertEquals(2, e.witnesses.observeByCase(S01).first().size)
        val session = e.sessions.observeByCase(S01).first().single()
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        val attempt = e.sessions.attempts(session.id).getOrThrow().single()
        val owned = e.witnesses.bySession(session.id).getOrThrow()
        assertEquals(listOf(attempt.viaBrush), owned.map { it.recipe?.family }, "the session's Debrief shows the witness it committed")
        assertEquals(1, e.ratings.observeHistory(BenchSession.ACTOR_ME).first().size)
    }

    @Test
    fun `a run requested while a stopped sweep is still finishing is refused, so sweeps never overlap`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        val states = mutableListOf<TunnelUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.toList(states) }
        // Stop and immediately run another family as soon as the first point is published: the stopped sweep has
        // not completed yet (its collector still has to unwind).
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.first { s -> s.series.any { it.points.isNotEmpty() } }
            vm.onUiEvent(TunnelUiEvent.StopSweep)
            vm.onUiEvent(TunnelUiEvent.RunFamily("random"))
        }
        vm.onUiEvent(TunnelUiEvent.RunFamily("sorted-up"))
        advanceUntilIdle()

        val s = vm.state
        assertTrue(s.series.none { it.family == "random" }, "the second run was refused: ${s.series.map { it.key }}")
        assertTrue(e.tunnels.observeByCase(S01).first().isEmpty())
        assertTrue(states.none { st -> !st.running && st.series.any { it.running } }, "the Tunnel never reports idle while a series streams")
        assertFalse(s.running)
        assertTrue(s.series.none { it.running })

        // Once the stopped sweep completed, runs are accepted again.
        sweep(vm, "random")
        assertEquals(listOf("random"), e.tunnels.observeByCase(S01).first().map { it.family })
    }

    @Test
    fun `a cancel while a finished breach is being recorded still concludes its session`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        // The panel leaves the screen right after the breach's session is opened.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            e.sessions.observeByCase(S01).first { it.isNotEmpty() }
            vm.cancelSweep()
        }
        sweep(vm, "sorted-up")

        val session = e.sessions.observeByCase(S01).first().single()
        assertEquals(SessionOutcome.WITNESS, session.outcome, "the session is not left open")
        assertEquals(1, e.sessions.attempts(session.id).getOrThrow().size)
        assertEquals(session.id, e.witnesses.observeByCase(S01).first().single().sessionId)
        assertTrue(assertNotNull(e.cases.getCase(S01).getOrThrow()).isClosed)
        assertEquals(1, e.tunnels.observeByCase(S01).first().size, "the finished sweep is stored")
        assertFalse(vm.state.running)
    }

    @Test
    fun `S03 bamboo traps at 2048, concludes its session, seals the recipe and debriefs cleanly`() = runTest(timeout = 3.minutes) {
        val e = env(S03)
        val vm = opened(e, S03)
        val effects = mutableListOf<TunnelEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        sweep(vm, "bamboo")

        val verdict = assertNotNull(vm.state.verdict)
        assertEquals(2048, verdict.overBudgetAtN)
        assertEquals("stack limit", verdict.trapLabel)
        assertEquals("at least n", verdict.fittedLabel)
        val witness = e.witnesses.observeByCase(S03).first().single()
        assertEquals(SplitKind.COST, witness.splitKind)
        assertEquals(ProbeRecipe("bamboo", 2048, 42L, assertNotNull(witness.recipe).defaults), witness.recipe)
        val session = e.sessions.observeByCase(S03).first().single()
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertTrue(vm.state.closed)

        vm.onUiEvent(TunnelUiEvent.SealRecipe)
        advanceUntilIdle()
        val open = effects.filterIsInstance<TunnelEffect.OpenCapsule>().single()
        val capsule = assertNotNull(e.capsules.get(open.capsuleId).getOrThrow())
        assertTrue(capsule.verifiedHere, capsule.verifyDetail)

        val debrief = DebriefViewModel(session.id, e.sessions, e.witnesses, e.cases, e.ratings, e.seal, BenchSessionHolder())
        advanceUntilIdle()
        val d = debrief.uiState.value
        assertFalse(d.loading)
        assertNull(d.error)
        assertEquals(SessionOutcome.WITNESS, d.outcome)
        assertEquals(2048, d.yourWitnessElements)
        assertEquals(witness.id, d.witnessId)
        assertTrue(d.caseClosed)
    }

    // ── Epic 10B: the Saboteur ───────────────────────────────────────────────

    @Test
    fun `the Saboteur breaks S01 with a recipe, stores the breach like a sweep and enables Seal`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = opened(e)
        val effects = mutableListOf<TunnelEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        val states = mutableListOf<TunnelUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.toList(states) }
        assertTrue(vm.state.canRunSaboteur)
        vm.onUiEvent(TunnelUiEvent.RunSaboteur)
        assertTrue(vm.state.running, "the Saboteur holds the Tunnel like a sweep")
        assertFalse(vm.state.canRunSaboteur)
        advanceUntilIdle()

        val s = vm.state
        assertFalse(s.running)
        val sab = assertNotNull(s.saboteur)
        assertFalse(sab.running)
        assertTrue(sab.finished && sab.found && !sab.climbed, "$sab")
        assertEquals(64, sab.breachAtN)
        assertEquals(35_362, sab.breachFuel)
        assertEquals(s.budget?.at(64), sab.breachBudget)
        assertEquals(1, sab.probesUsed, "the race's first family breaks the budget at once")
        assertEquals("Sorted ↑", sab.leader)
        assertTrue(states.any { it.saboteur?.running == true }, "progress streamed while it ran")

        // The winning family's points are a series, stored like a finished sweep.
        assertEquals(listOf("0:sorted-up"), s.series.map { it.key })
        assertEquals(listOf(64), s.series.single().points.map { it.n })
        val verdict = assertNotNull(s.verdict)
        assertEquals(64, verdict.overBudgetAtN)
        assertTrue(verdict.hasRecipe)
        assertTrue(s.canSeal)
        val run = e.tunnels.observeByCase(S01).first().single()
        assertEquals("tunnel:$S01:0:sorted-up:42", run.id)
        val witness = e.witnesses.observeByCase(S01).first().single()
        assertEquals(ProbeRecipe("sorted-up", 64, 42L, assertNotNull(witness.recipe).defaults), witness.recipe)
        assertEquals(verdict.witnessId, witness.id)
        val session = e.sessions.observeByCase(S01).first().single()
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertEquals(session.id, witness.sessionId)
        assertTrue(s.closed)

        vm.onUiEvent(TunnelUiEvent.SealRecipe)
        advanceUntilIdle()
        val open = effects.filterIsInstance<TunnelEffect.OpenCapsule>().single()
        assertTrue(assertNotNull(e.capsules.get(open.capsuleId).getOrThrow()).verifiedHere)
    }

    @Test
    fun `the Saboteur never runs beside a sweep and Stop cancels it between steps`() = runTest(timeout = 3.minutes) {
        val e = env(S03)
        val vm = opened(e, S03)
        // A sweep in flight refuses the Saboteur.
        vm.onUiEvent(TunnelUiEvent.RunFamily("balanced"))
        assertTrue(vm.state.running)
        vm.onUiEvent(TunnelUiEvent.RunSaboteur)
        assertNull(vm.state.saboteur, "refused while a sweep runs")
        advanceUntilIdle()
        assertFalse(vm.state.running)

        // Stop as soon as the Saboteur reported ten probes; a sweep asked for then is refused too.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.first { (it.saboteur?.probesUsed ?: 0) >= 10 }
            vm.onUiEvent(TunnelUiEvent.RunFamily("star"))
            vm.onUiEvent(TunnelUiEvent.StopSweep)
            vm.onUiEvent(TunnelUiEvent.RunFamily("star"))
        }
        vm.onUiEvent(TunnelUiEvent.RunSaboteur)
        advanceUntilIdle()

        val s = vm.state
        assertFalse(s.running)
        val sab = assertNotNull(s.saboteur)
        assertFalse(sab.running)
        assertFalse(sab.finished, "stopped, not finished")
        assertFalse(sab.found)
        assertTrue(sab.probesUsed in 10..11, "stopped between steps: ${sab.probesUsed}")
        assertTrue(s.series.none { it.family == "star" }, "no sweep started beside the Saboteur")
        assertTrue(e.witnesses.observeByCase(S03).first().isEmpty())
        assertTrue(e.sessions.observeByCase(S03).first().isEmpty())
        assertEquals(listOf("balanced"), e.tunnels.observeByCase(S03).first().map { it.family })

        // Once stopped, the Tunnel runs again.
        sweep(vm, "star")
        assertTrue(vm.state.series.any { it.family == "star" })
    }

    @Test
    fun `the Saboteur on a case already closed with a cost witness stores nothing new and never re-rates`() = runTest(timeout = 3.minutes) {
        val e = env()
        sweep(opened(e), "sorted-up")
        val history = e.ratings.observeHistory(BenchSession.ACTOR_ME).first()
        assertEquals(1, history.size)
        val resilience = assertNotNull(e.cases.getCase(S01).getOrThrow()).resilience
        val swept = e.tunnels.observeByCase(S01).first().single().points

        val again = opened(e)
        assertTrue(again.state.closed)
        again.onUiEvent(TunnelUiEvent.RunSaboteur)
        advanceUntilIdle()

        assertEquals(true, again.state.saboteur?.found)
        assertEquals(1, e.witnesses.observeByCase(S01).first().size, "the same recipe is already stored")
        assertEquals(1, e.sessions.observeByCase(S01).first().size, "no second player session")
        assertEquals(1, e.tunnels.observeByCase(S01).first().size)
        assertEquals(swept, e.tunnels.observeByCase(S01).first().single().points, "the stored sweep keeps its points")
        assertEquals(history, e.ratings.observeHistory(BenchSession.ACTOR_ME).first(), "Rigor is not rated again")
        assertEquals(resilience, assertNotNull(e.cases.getCase(S01).getOrThrow()).resilience)
        assertTrue(again.state.canSeal)
    }

    @Test
    fun `a breach found by the climb is stored as an evolved cost witness without a recipe`() = runTest(timeout = 3.minutes) {
        val e = env()
        // Every family builds 16 elements, which the contract rejects: only the climb can break the budget.
        val spec = CaseFixtures.stress(
            id = CLIMB_ONLY,
            lane = """
                fun solve(a: IntArray): Int {
                    var s = 0
                    for (x in a) {
                        var k = 0
                        while (k < x) {
                            k++
                            s++
                        }
                    }
                    return s
                }
            """,
            budget = Budget(ComplexityClass.N, 20.0, "a"),
            contract = """
                fun contract(a: IntArray) {
                    require(a.size <= 3) { "at most three values" }
                    for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
                }
            """,
            maxLength = 16,
        )
        e.cases.install(spec, CaseSource.BUNDLED, corpusVersion = 4, sortOrder = 1, createdAt = 0).getOrThrow()
        val vm = opened(e, CLIMB_ONLY)
        vm.onUiEvent(TunnelUiEvent.RunSaboteur)
        advanceUntilIdle()

        val s = vm.state
        val sab = assertNotNull(s.saboteur)
        assertTrue(sab.found && sab.climbed && sab.finished, "$sab")
        val fuel = assertNotNull(sab.breachFuel)
        assertTrue(fuel > assertNotNull(sab.breachBudget))
        assertTrue(s.series.isEmpty(), "no family measured anything")
        val verdict = assertNotNull(s.verdict)
        assertTrue(verdict.failed)
        assertEquals(TunnelViewModel.SABOTEUR_CLIMB, verdict.failingFamily)
        assertFalse(verdict.hasRecipe)
        assertEquals(fuel, verdict.fuelAtBreak)
        val witness = e.witnesses.observeByCase(CLIMB_ONLY).first().single()
        assertEquals(SplitKind.COST, witness.splitKind)
        assertNull(witness.recipe)
        assertEquals(witness.probe, witness.minimalProbe)
        assertEquals(verdict.witnessId, witness.id)
        assertTrue(s.canSeal)
        val session = e.sessions.observeByCase(CLIMB_ONLY).first().single()
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertNull(e.sessions.attempts(session.id).getOrThrow().single().viaBrush)
        assertTrue(s.closed)
    }

    private companion object {
        const val S01 = "quicksort-first-pivot"
        const val S03 = "tree-height-recursive"
        const val CLIMB_ONLY = "climb-only"
    }
}
