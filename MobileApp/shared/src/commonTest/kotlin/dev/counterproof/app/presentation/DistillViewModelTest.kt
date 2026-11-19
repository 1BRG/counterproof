@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.domain.model.DistilledSuite
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv
import dev.counterproof.app.domain.usecase.DistillResultCache
import dev.counterproof.app.domain.usecase.DistillSuiteUseCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.components.distill.KillMatrixUi
import dev.counterproof.app.presentation.screens.distill.DistillUiEvent
import dev.counterproof.app.presentation.screens.distill.DistillViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The Distill route over the real engine and repositories, on `longest-run` with its reduced witness. */
class DistillViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val a: ArbitrateTestEnv) {
        val appUtil = RecordingAppUtil()
        val cache = DistillResultCache()
        private var ids = 0
        val distill = DistillSuiteUseCase(
            engine = a.engine,
            cases = a.cases,
            witnesses = a.witnesses,
            rulings = a.rulings,
            suites = a.suites,
            engineDispatcher = a.dispatcher,
            clock = { a.now },
            newId = { "suite${++ids}" },
            cache = cache,
        )

        fun viewModel(caseId: String = CASE, suiteId: String? = null) = DistillViewModel(caseId, suiteId, distill, a.suites, a.cases, appUtil, isDesktop = true)

        suspend fun storedSuites() = a.suites.observeAll().first()
    }

    private suspend fun TestScope.env(): Env {
        val a = ArbitrateTestEnv(this)
        a.install(CASE)
        val raw = Probe(ProbeValue.IntArrV(listOf(7, 3, 3, 9, 4, 4, 8, 1, 6)))
        val minimal = Probe(ProbeValue.IntArrV(listOf(0, 0)))
        a.witnesses.save(Witness("w1", CASE, null, raw, minimal, isMinimal = true, splitKind = SplitKind.OUTPUT, partitionSignature = "0|1", reductionEvaluations = 9, createdAt = 1)).getOrThrow()
        return Env(a)
    }

    @Test
    fun `distilling a case fresh shows the matrix, the source and stores the suite`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = e.viewModel()
        advanceUntilIdle()

        val s = vm.uiState.value
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals("Longest increasing run", s.caseTitle)
        assertEquals("LongestIncreasingRunDistilledTest.kt", s.fileName)
        assertTrue("solve(intArrayOf(0, 0))" in s.source, s.source)
        assertFalse(s.stored, "a fresh distill offers no Re-distill")
        val matrix = assertNotNull(s.matrix)
        assertEquals(listOf("kill L0", "L0≠L1"), matrix.columnLabels)
        assertEquals(1, matrix.selected.size)
        assertEquals(1, s.testCount)
        assertEquals(matrix.rows, s.candidateCount)
        assertEquals(e.a.suites.latestForCase(CASE).getOrThrow()?.id, s.suiteId)
        assertEquals("1 of ${matrix.rows} tests selected · 2 of 2 obligations covered · 0 uncoverable", matrix.stateText)
    }

    @Test
    fun `a stored suite opens with its source and its cached matrix, without storing another`() = runTest(timeout = 3.minutes) {
        val e = env()
        val result = e.distill(CASE).getOrThrow()
        val vm = e.viewModel(suiteId = result.suite.id)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertTrue(s.stored)
        assertEquals(result.kotlinSource, s.source)
        assertEquals(KillMatrixUi.of(result.matrix, result.distilled.set), s.matrix)
        assertNull(s.matrixNote)
        assertFalse(s.busy)
        assertEquals(1, e.storedSuites().size)
    }

    @Test
    fun `a stored suite without a cached matrix rebuilds it from room, and re-distill stores a new suite`() = runTest(timeout = 3.minutes) {
        val e = env()
        // Two stored tests, while a rebuild from Room alone picks one: the stored suite's counts must win (audit of Epic 8).
        e.a.suites.save(DistilledSuite("old", CASE, "[{}, {}]", candidateCount = 3, obligationCount = 2, uncoverableCount = 0, kotlinSource = "// old suite", createdAt = 0)).getOrThrow()
        val vm = e.viewModel(suiteId = "old")
        advanceUntilIdle()

        var s = vm.uiState.value
        assertEquals("// old suite", s.source, "the stored source as it was")
        assertEquals(3, s.candidateCount)
        assertEquals(2, s.obligationCount)
        assertEquals(2, s.testCount, "the stored test count, not the rebuild's")
        assertEquals(1, s.matrix?.selected?.size, "the rebuilt matrix still shows what Room alone covers")
        assertNotNull(s.matrix)
        assertEquals(DistillViewModel.MATRIX_REBUILT, s.matrixNote)
        assertEquals(listOf("old"), e.storedSuites().map { it.id }, "rebuilding stores nothing")

        e.a.now += 10
        vm.onUiEvent(DistillUiEvent.Redistill)
        advanceUntilIdle()

        s = vm.uiState.value
        assertNotEquals("old", s.suiteId)
        assertTrue(s.stored)
        assertNull(s.matrixNote)
        assertTrue("solve(intArrayOf(0, 0))" in s.source)
        assertEquals(2, e.storedSuites().size)
    }

    @Test
    fun `copy shares the source and save reports the file`() = runTest(timeout = 3.minutes) {
        val e = env()
        val vm = e.viewModel()
        advanceUntilIdle()
        val s = vm.uiState.value

        vm.onUiEvent(DistillUiEvent.Copy)
        assertEquals(listOf(s.fileName to s.source), e.appUtil.shared)
        assertEquals("Copied", vm.uiState.value.message)

        vm.onUiEvent(DistillUiEvent.FileSaved("LongestIncreasingRunDistilledTest.kt"))
        assertEquals("Saved LongestIncreasingRunDistilledTest.kt", vm.uiState.value.message)
        vm.onUiEvent(DistillUiEvent.FileSaved(null, "disk full"))
        assertEquals("Could not save: disk full", vm.uiState.value.message)
        vm.onUiEvent(DistillUiEvent.MessageShown)
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun `a missing case or suite is an error`() = runTest(timeout = 3.minutes) {
        val e = env()
        val noCase = e.viewModel(caseId = "no-such-case")
        val noSuite = e.viewModel(suiteId = "missing")
        advanceUntilIdle()

        assertFalse(noCase.uiState.value.loading)
        assertNotNull(noCase.uiState.value.error)
        assertFalse(noCase.uiState.value.hasSource)
        assertEquals("Suite missing was not found.", noSuite.uiState.value.error)

        noCase.onUiEvent(DistillUiEvent.Copy)
        assertTrue(e.appUtil.shared.isEmpty(), "nothing to copy")
    }

    private companion object {
        const val CASE = "longest-run"
    }
}
