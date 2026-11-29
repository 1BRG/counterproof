@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import androidx.lifecycle.ViewModelStore
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.RunBoutUseCase
import dev.counterproof.app.engine.bots.Prober
import dev.counterproof.app.engine.bots.ProberSession
import dev.counterproof.app.engine.bots.ProberStep
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.presentation.BenchAppEnv.Companion.freshSettings
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.bugFound
import dev.counterproof.app.presentation.screens.bench.closenessPercent
import dev.counterproof.app.presentation.screens.bout.BoutEffect
import dev.counterproof.app.presentation.screens.bout.BoutUiEvent
import dev.counterproof.app.presentation.screens.bout.BoutUiState
import dev.counterproof.app.presentation.screens.bout.BoutViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import kotlin.time.TestTimeSource

/**
 * Turn-based matches on the real `longest-run` case (`[0, 0]` splits, `[1]`, `[1, 2]` and `[3, 9, 4]` do not) against
 * a scripted prober that reveals one step per Run of the person, with the real repositories and use cases.
 */
class BoutViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Evaluates [probes] in order through the engine and stops after the first split, like a real prober session. */
    private class ScriptedProber(private val probes: List<Probe>) : Prober {
        override val id = ID
        override val displayName = "Scripted"
        override val rigor: RatingState = Prober.provisional(1500.0)
        override val probesPerSecond = 10.0
        override val maxProbes = 400

        override fun open(case: CompiledCase, engine: BenchEngine, seed: Long, lineagePair: Int?): ProberSession = object : ProberSession {
            private var i = 0
            private var done = false
            override val probesUsed: Int get() = i

            override fun next(): ProberStep? {
                if (done || i >= probes.size) return null
                val probe = probes[i++]
                val outcome = engine.run(case, probe)
                if (outcome.split != null) done = true
                return ProberStep(probe, outcome, "scripted $i")
            }
        }

        companion object {
            const val ID = "scripted"
        }
    }

    private class Env(val app: BenchAppEnv, val vm: BoutViewModel, val effects: List<BoutEffect>) {
        val state: BoutUiState get() = vm.uiState.value

        fun send(vararg events: BenchUiEvent) = events.forEach { vm.onUiEvent(BoutUiEvent.Bench(it)) }
    }

    private suspend fun TestScope.env(proberProbes: List<Probe>, proberId: String = ScriptedProber.ID, leaveScope: CoroutineScope? = null): Env {
        val app = BenchAppEnv(main, freshSettings())
        app.installLongestRun()
        val runBout = RunBoutUseCase(
            cases = app.cases,
            engine = app.engine,
            roster = listOf(ScriptedProber(proberProbes)),
            sessions = app.sessions,
            ratings = app.ratings,
            concludeSession = app.concludeSession,
            glicko = Glicko2(),
            engineDispatcher = main,
            clock = { app.now },
        )
        val vm = BoutViewModel(
            caseId = CASE,
            proberId = proberId,
            runBout = runBout,
            cases = app.cases,
            engine = app.engine,
            sessions = app.sessions,
            witnesses = app.witnesses,
            concludeSession = app.concludeSession,
            settings = app.settings,
            engineDispatcher = main,
            clock = { app.now++ },
            timeSource = TestTimeSource(),
            platform = "desktop",
            leaveScope = leaveScope,
        )
        val effects = mutableListOf<BoutEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        // Loaded: the match opens on the person's turn.
        runCurrent()
        return Env(app, vm, effects)
    }

    private suspend fun Env.history() = app.ratings.observeHistory(BenchSession.ACTOR_ME).first()

    /** Builds [probe] on the person's builder and presses Run: one turn. */
    private fun Env.play(probe: Probe) = send(BenchUiEvent.ProbeChanged(0, probe.values.single()), BenchUiEvent.RunPressed)

    @Test
    fun theMatchOpensOnYourTurnAndTheBotNeverMovesOnATimer() = runTest {
        val e = env(listOf(ints(1), ints(1, 2), MINIMAL))

        val s = e.state
        assertFalse(s.loading)
        assertEquals(CASE, s.bench.case?.id)
        assertEquals(ints(0).values, s.bench.params.map { it.value }, "the person starts from the schema-minimal probe")
        val o = assertNotNull(s.opponent)
        assertEquals("Scripted", o.displayName)
        assertEquals(1500, o.rigor)
        assertEquals(3, o.totalProbes)
        assertEquals(0, o.revealedProbes)
        assertTrue(s.live)
        assertTrue(s.yourTurn)
        assertEquals(1, s.turn)

        // Reading the spec for a long time hands the bot nothing.
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(0, e.state.opponent?.revealedProbes, "the bot only moves after the person's Run")
        assertNull(e.state.result)

        // One run that does not split: the bot answers with exactly one step.
        e.play(ints(1, 2))
        runCurrent()
        assertEquals(1, e.state.opponent?.revealedProbes)
        assertEquals("scripted 1", e.state.opponent?.lastNote)
        assertEquals(1, e.app.sessions.attempts("s1").getOrThrow().size)
        assertEquals(2, e.state.turn)
        assertTrue(e.state.live)
    }

    /** Dragging a bar, placing a node or applying a preset edits the input without spending a turn. */
    @Test
    fun editsCommitsAndPresetsNeverSpendATurn() = runTest {
        val e = env(listOf(ints(1), ints(1, 2), MINIMAL))
        val brush = assertNotNull(e.state.bench.params.single().brushes.firstOrNull())

        e.send(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4).values.single()), BenchUiEvent.ProbeCommitted)
        e.send(BenchUiEvent.ProbeChanged(0, RAW.values.single()), BenchUiEvent.ProbeCommitted, BenchUiEvent.ProbeCommitted)
        e.send(BenchUiEvent.BrushApplied(0, brush.id))
        advanceUntilIdle()

        assertEquals(0, e.state.opponent?.revealedProbes)
        assertNull(e.state.result, "a splitting input only wins once it is run")
        assertNull(e.app.sessions.get("s1").getOrThrow(), "nothing was committed")
        assertEquals(1, e.state.turn)

        e.send(BenchUiEvent.RunPressed)
        runCurrent()
        assertEquals(1, e.app.sessions.attempts("s1").getOrThrow().size, "Run spends exactly one turn")
    }

    /** Editing to a winning input shows nothing until Run: no live 100 %, no `Bug found`, a stale cue instead. */
    @Test
    fun editingToAWinningInputRevealsNothingUntilRun() = runTest {
        val e = env(listOf(ints(1), ints(1, 2), MINIMAL))
        advanceUntilIdle()
        val before = e.state.bench.gauge
        assertFalse(e.state.bench.gaugeStale, "the starting input is what the gauge shows")

        e.send(BenchUiEvent.ProbeChanged(0, MINIMAL.values.single()), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val edited = e.state.bench
        assertEquals(before, edited.gauge, "the gauge holds its last reading while the input is edited")
        assertFalse(edited.gauge.split)
        assertFalse(edited.bugFound)
        assertTrue(edited.closenessPercent < 100, "no free 100 % before Run")
        assertTrue(edited.gaugeStale, "the closeness strip says the input changed since the last Run")
        assertNull(e.state.result)

        e.send(BenchUiEvent.RunPressed)
        advanceUntilIdle()
        assertFalse(e.state.bench.gaugeStale)
        assertEquals(BoutWinner.Human, e.state.result?.winner, "Run reads the input and wins")
    }

    @Test
    fun aSplittingRunWinsAtOnceAndStoresTheReducedWitness() = runTest {
        val e = env(listOf(ints(1), ints(1, 2), MINIMAL))

        e.play(RAW)
        runCurrent()

        val s = e.state
        val result = assertNotNull(s.result)
        assertEquals(BoutWinner.Human, result.winner)
        assertEquals(1, result.humanProbes)
        assertEquals(0, result.proberProbes)
        assertEquals(1500, result.ratingBefore)
        assertTrue(result.ratingAfter!! > 1500)
        assertFalse(s.live)
        assertTrue(s.canOpenDebrief)
        val witness = assertNotNull(s.bench.witness)
        assertTrue(witness.minimal)
        assertEquals("[0, 0]", witness.minimalText)
        assertEquals(listOf("s1", "s1#bout"), e.history().map { it.sessionId })
        assertEquals(SessionOutcome.WITNESS, e.app.sessions.get("s1").getOrThrow()?.outcome)
        assertTrue(s.bench.case!!.closed)

        // The bot never takes the turn after a winning run.
        advanceUntilIdle()
        assertEquals(BoutWinner.Human, e.state.result?.winner)
        assertEquals(0, e.state.opponent?.revealedProbes)

        e.vm.onUiEvent(BoutUiEvent.OpenDebrief)
        runCurrent()
        assertEquals(BoutEffect.OpenDebrief("s1"), e.effects.last())
    }

    @Test
    fun theBotWinsOnTheTurnItsStepSplitsAndALaterRunIsRefused() = runTest {
        val e = env(listOf(ints(1), ints(1, 2), MINIMAL))
        e.play(ints(1, 2))
        runCurrent()
        e.play(ints(3, 9, 4))
        runCurrent()
        assertNull(e.state.result, "two turns each, no split yet")
        assertEquals(2, e.state.opponent?.revealedProbes)

        e.play(ints(1))
        runCurrent()
        val result = assertNotNull(e.state.result)
        assertEquals(BoutWinner.Prober, result.winner)
        assertEquals(3, result.proberProbes)
        assertEquals(3, result.humanProbes)
        assertTrue(result.ratingAfter!! < 1500)
        assertTrue(e.state.opponent!!.split)
        assertEquals(SessionOutcome.ABANDONED, e.app.sessions.get("s1").getOrThrow()?.outcome)
        assertEquals(listOf("s1", "s1#bout"), e.history().map { it.sessionId })

        e.play(MINIMAL)
        advanceUntilIdle()
        assertEquals(3, e.app.sessions.attempts("s1").getOrThrow().size, "the match is over: nothing more is committed")
    }

    @Test
    fun aBotOutOfIdeasLeavesThePersonTakingTurnsUntilTheySplit() = runTest {
        val e = env(listOf(ints(1)))
        e.play(ints(1, 2))
        runCurrent()
        val o = assertNotNull(e.state.opponent)
        assertEquals(1, o.revealedProbes)
        assertTrue(o.done, "the bot's only step is spent")
        assertFalse(o.split)
        assertTrue(e.state.live)

        e.play(ints(3, 9, 4))
        runCurrent()
        assertTrue(e.state.live, "an exhausted bot cannot win")
        assertEquals(1, e.state.opponent?.revealedProbes)

        e.play(RAW)
        runCurrent()
        assertEquals(BoutWinner.Human, e.state.result?.winner)
        assertEquals(3, e.state.result?.humanProbes)
        assertEquals(1, e.state.result?.proberProbes)
    }

    @Test
    fun forfeitingIsADrawAgainstAProberThatNeverSplitsAndALossOtherwise() = runTest {
        val draw = env(listOf(ints(1), ints(1, 2)))
        draw.vm.onUiEvent(BoutUiEvent.Forfeit)
        runCurrent()
        assertEquals(BoutWinner.Draw, draw.state.result?.winner)
        assertTrue(draw.state.forfeited)
        assertEquals(2, draw.state.opponent?.revealedProbes, "a forfeit reveals the rest of the prober's session")
        assertTrue(draw.state.opponent!!.done)
        val row = draw.history().single()
        assertTrue(row.sessionId!!.startsWith("bout:"), "no probe was committed: the Bout's own key")
        assertFalse(draw.state.canOpenDebrief)

        val loss = env(listOf(ints(1), MINIMAL))
        loss.vm.onUiEvent(BoutUiEvent.Forfeit)
        runCurrent()
        assertEquals(BoutWinner.Prober, loss.state.result?.winner)
        assertTrue(loss.history().single().rating.rating < RatingSnapshot.Default.rating)
    }

    @Test
    fun backWithoutAProbeLeavesUnratedAndBackMidBoutForfeits() = runTest {
        val idle = env(listOf(ints(1), MINIMAL))
        idle.send(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4).values.single()), BenchUiEvent.ProbeCommitted)
        idle.vm.onUiEvent(BoutUiEvent.Back)
        runCurrent()
        assertEquals(BoutEffect.Close, idle.effects.last())
        assertNull(idle.state.result)
        assertTrue(idle.history().isEmpty(), "opening a match, editing and leaving costs nothing")

        val busy = env(listOf(ints(1), ints(1, 2), MINIMAL))
        busy.play(ints(3, 9, 4))
        runCurrent()
        busy.vm.onUiEvent(BoutUiEvent.Back)
        runCurrent()
        assertEquals(BoutEffect.Close, busy.effects.last())
        assertEquals(BoutWinner.Prober, busy.state.result?.winner, "left mid-match against a prober that splits: a loss")
        assertTrue(busy.state.forfeited)
    }

    /**
     * Audit of Epic 10: Back while a probe was still running skipped the forfeit (and, on the first probe, did not see a
     * session yet), so the Bout closed with its session open and unrated. The probe now resolves first, then forfeits.
     */
    @Test
    fun backWhileAProbeRunsForfeitsOnceItResolves() = runTest {
        // The first probe still running: no session is open yet.
        val first = env(listOf(ints(1), ints(1, 2), MINIMAL))
        first.play(ints(1, 2))
        first.vm.onUiEvent(BoutUiEvent.Back)
        runCurrent()
        assertEquals(BoutEffect.Close, first.effects.last())
        assertEquals(BoutWinner.Prober, first.state.result?.winner, "a probe was released: leaving forfeits")
        assertTrue(first.state.forfeited)
        assertEquals(SessionOutcome.ABANDONED, first.app.sessions.get("s1").getOrThrow()?.outcome)
        assertEquals(listOf("s1", "s1#bout"), first.history().map { it.sessionId })

        // A later probe still running.
        val later = env(listOf(ints(1), ints(1, 2), MINIMAL))
        later.play(ints(1, 2))
        runCurrent()
        later.play(ints(3, 9, 4))
        later.vm.onUiEvent(BoutUiEvent.Forfeit)
        assertNull(later.state.result, "the probe in flight decides first")
        runCurrent()
        assertEquals(BoutWinner.Prober, later.state.result?.winner)
        assertEquals(2, later.state.result?.humanProbes)
        assertEquals(SessionOutcome.ABANDONED, later.app.sessions.get("s1").getOrThrow()?.outcome)

        // A probe in flight that splits still wins: the person released it before giving up.
        val split = env(listOf(ints(1), ints(1, 2), MINIMAL))
        split.play(RAW)
        split.vm.onUiEvent(BoutUiEvent.Back)
        runCurrent()
        assertEquals(BoutWinner.Human, split.state.result?.winner)
        assertEquals(SessionOutcome.WITNESS, split.app.sessions.get("s1").getOrThrow()?.outcome)
    }

    /**
     * Audit of Epic 10: a ViewModel cleared while a probe ran cancelled that probe and skipped the forfeit, leaving the
     * Bout unrated. The probe now finishes and the Bout is forfeited on the application scope.
     */
    @Test
    fun aViewModelClearedWhileAProbeRunsStillForfeitsTheBout() = runTest {
        val e = env(listOf(ints(1), ints(1, 2), MINIMAL), leaveScope = backgroundScope)
        val store = ViewModelStore()
        store.put("bout", e.vm)
        e.play(ints(3, 9, 4))
        store.clear()
        runCurrent()

        assertEquals(1, e.app.sessions.attempts("s1").getOrThrow().size, "the released probe was stored")
        assertEquals(SessionOutcome.ABANDONED, e.app.sessions.get("s1").getOrThrow()?.outcome)
        assertEquals(listOf("s1", "s1#bout"), e.history().map { it.sessionId })
        assertTrue(e.history().last().rating.rating < RatingSnapshot.Default.rating, "a forfeit against a prober that splits")
    }

    @Test
    fun anUnknownProberShowsAnError() = runTest {
        val e = env(listOf(MINIMAL), proberId = "nobody")
        assertFalse(e.state.loading)
        assertNotNull(e.state.error)
        assertFalse(e.state.live)
    }

    private companion object {
        const val CASE = "longest-run"

        fun ints(vararg xs: Int) = Probe(ProbeValue.IntArrV(xs.toList()))

        val RAW = ints(7, 3, 3, 9, 4, 4, 8, 1, 6)
        val MINIMAL = ints(0, 0)
    }
}
