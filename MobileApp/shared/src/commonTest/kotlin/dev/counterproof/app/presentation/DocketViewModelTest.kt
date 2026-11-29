@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.presentation.screens.docket.ClaimFilter
import dev.counterproof.app.presentation.screens.docket.DocketCaseUi
import dev.counterproof.app.presentation.screens.docket.DocketEffect
import dev.counterproof.app.presentation.screens.docket.DocketSort
import dev.counterproof.app.presentation.screens.docket.DocketUiEvent
import dev.counterproof.app.presentation.screens.docket.DocketViewModel
import dev.counterproof.app.presentation.screens.docket.StatusFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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

/**
 * The Docket over the real bundled corpus (eight Refute cases installed through the real [CaseRepository] over
 * in-memory DAOs), plus an inline Arbitrate case and an imported Refute case: the Daily Case rule, filters, sort, the
 * preview and opening a case.
 */
class DocketViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val cases: CaseRepository, val settings: SettingsRepository, val holder: BenchSessionHolder, val corpus: List<String>, val refutes: List<String>) {
        var now = 0L

        fun viewModel() = DocketViewModel(cases, settings, holder, clock = { now })
    }

    private suspend fun TestScope.env(extras: Boolean = true): Env {
        val db = FakeBenchDatabase()
        val cases = db.caseRepository(main)
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val corpus = CaseFixtures.corpusIds()
        corpus.forEachIndexed { i, id -> cases.install(CaseFixtures.loadSpec(id), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = i, createdAt = 0).getOrThrow() }
        if (extras) {
            cases.install(inline("arb-test", ClaimKind.ARBITRATE, "spec-ambiguity"), CaseSource.BUNDLED, 1, sortOrder = 100, createdAt = 0).getOrThrow()
            // An imported Refute case sorts first but never becomes the Daily Case.
            cases.install(inline("imp-refute", ClaimKind.REFUTE, "my_custom-family"), CaseSource.IMPORTED, 1, sortOrder = -1, createdAt = 0).getOrThrow()
        }
        val refutes = corpus.filter { CaseFixtures.loadSpec(it).manifest.claim == ClaimKind.REFUTE }
        return Env(cases, settings, BenchSessionHolder(), corpus, refutes)
    }

    private fun inline(id: String, claim: ClaimKind, family: String): CaseSpec {
        val spec = CaseFixtures.refute(id, suspect = SOURCE, reference = SOURCE)
        return spec.copy(manifest = spec.manifest.copy(claim = claim, family = family, title = "Inline $id"))
    }

    private fun TestScope.effectsOf(vm: DocketViewModel): List<DocketEffect> {
        val list = mutableListOf<DocketEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(list) }
        return list
    }

    private fun day(n: Long) = n * DocketViewModel.MILLIS_PER_DAY + 5 * 3_600_000L

    @Test
    fun `daily case is the bundled refute case at epochDay mod count in corpus order`() = runTest {
        val e = env()
        for (d in listOf(100L, 6L, 103L, 104L, 20_411L)) {
            e.now = day(d)
            val vm = e.viewModel()
            advanceUntilIdle()
            val expected = e.refutes[(d % e.refutes.size).toInt()]
            val s = vm.uiState.value
            assertEquals(expected, s.daily?.id, "day $d")
            assertEquals(d, s.dailyDay)
            assertEquals(listOf(expected), s.cases.filter { it.isDaily }.map { it.id })
        }
        assertEquals(24, e.refutes.size, "the Arbitrate, Stress and Lineage cases are never the Daily Case")
        assertEquals("two-sum-self", e.refutes[15], "day 111 -> index 15 of 24")
    }

    @Test
    fun `daily case selection is pure, non-negative and works for any corpus size`() {
        fun summaries(n: Int) = (0 until n).map { i -> summary("r$i", sortOrder = n - i) }
        for (n in listOf(8, 18, 22)) {
            val all = summaries(n) + summary("a1", claim = ClaimKind.ARBITRATE, sortOrder = 0)
            val ordered = all.filter { it.claim == ClaimKind.REFUTE }.sortedBy { it.sortOrder }
            for (d in listOf(0L, 1L, 21L, 22L, 20_411L, -1L)) {
                val pick = DocketViewModel.dailyCase(all, d)
                assertEquals(ordered[d.mod(n.toLong()).toInt()].id, pick?.id, "n=$n day=$d")
            }
        }
        assertEquals(-1L, DocketViewModel.epochDay(-1L))
        assertEquals(0L, DocketViewModel.epochDay(DocketViewModel.MILLIS_PER_DAY - 1))
        assertNull(DocketViewModel.dailyCase(listOf(summary("a", claim = ClaimKind.STRESS)), 3))
        // With no bundled Refute case, imported ones are used.
        assertEquals("i1", DocketViewModel.dailyCase(listOf(summary("i1", source = CaseSource.IMPORTED)), 5)?.id)
    }

    @Test
    fun `the daily case is remembered in settings and updated when the day changes`() = runTest {
        val e = env()
        e.now = day(111)
        val vm = e.viewModel()
        advanceUntilIdle()
        assertEquals(111L, e.settings.current().dailyCaseDay)
        assertEquals("two-sum-self", e.settings.current().dailyCaseId)

        e.now = day(112)
        vm.onUiEvent(DocketUiEvent.SortChanged(DocketSort.ResilienceAsc)) // any re-evaluation reads the clock
        advanceUntilIdle()
        assertEquals("coins-greedy", vm.uiState.value.daily?.id)
        assertEquals(112L, e.settings.current().dailyCaseDay)
        assertEquals("coins-greedy", e.settings.current().dailyCaseId)
    }

    @Test
    fun `claim and family filters narrow the list, and families come from the cases in canonical order`() = runTest {
        val e = env()
        val vm = e.viewModel()
        advanceUntilIdle()
        val all = vm.uiState.value
        assertEquals(44, all.totalCount)
        assertEquals(44, all.cases.size)
        assertEquals("imp-refute", all.cases.first().id, "corpus order: sortOrder, then id")
        assertEquals(
            listOf("identity-seed", "empty-input", "off-by-one", "overflow", "rounding", "duplicates", "greedy", "graph-structure", "weighted-path", "hash-collision", "recursion-depth", "quadratic-blowup", "spec-ambiguity", "partial-fix", "my_custom-family"),
            all.families.map { it.id },
        )
        assertEquals("My custom family", all.families.last().label)
        assertEquals("Off-by-one", all.families.first { it.id == "off-by-one" }.label)

        vm.onUiEvent(DocketUiEvent.ClaimFilterChanged(ClaimFilter.Arbitrate))
        advanceUntilIdle()
        assertEquals(listOf("anagrams", "merge-intervals", "kth-smallest", "min-coins", "lower-bound", "sort-variants", "dedup-keep-order", "count-components", "arb-test"), vm.uiState.value.cases.map { it.id })

        vm.onUiEvent(DocketUiEvent.ClaimFilterChanged(ClaimFilter.Refute))
        vm.onUiEvent(DocketUiEvent.FamilyFilterChanged("overflow"))
        advanceUntilIdle()
        assertEquals(listOf("midpoint-overflow", "sum-int", "fraction-compare", "distance-abs"), vm.uiState.value.cases.map { it.id })
        assertTrue(vm.uiState.value.filter.isFiltering)

        vm.onUiEvent(DocketUiEvent.ClaimFilterChanged(ClaimFilter.Stress))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isEmpty, "no Stress case has the overflow family")
        assertNull(vm.uiState.value.preview, "nothing listed, nothing previewed")

        vm.onUiEvent(DocketUiEvent.FamilyFilterChanged(null))
        advanceUntilIdle()
        assertEquals(
            listOf("quicksort-first-pivot", "tree-height-recursive", "ancestor-walk", "range-sum-recompute", "string-build", "distinct-nested-scan"),
            vm.uiState.value.cases.map { it.id },
        )

        vm.onUiEvent(DocketUiEvent.ClearFilters)
        advanceUntilIdle()
        assertEquals(44, vm.uiState.value.cases.size)
        assertFalse(vm.uiState.value.filter.isFiltering)
    }

    @Test
    fun `solved filter follows the live case list`() = runTest {
        val e = env()
        val vm = e.viewModel()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.solvedCount)

        e.cases.markClosed("longest-run", at = 5, efficiency = 83).getOrThrow()
        e.cases.markClosed("mean-empty", at = 6, efficiency = null).getOrThrow()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.solvedCount)

        vm.onUiEvent(DocketUiEvent.StatusFilterChanged(StatusFilter.Solved))
        advanceUntilIdle()
        val solved = vm.uiState.value.cases
        assertEquals(listOf("mean-empty", "longest-run"), solved.map { it.id })
        assertEquals(83, solved.first { it.id == "longest-run" }.bestEfficiency)
        assertTrue(solved.all { it.closed })

        vm.onUiEvent(DocketUiEvent.StatusFilterChanged(StatusFilter.Open))
        advanceUntilIdle()
        assertEquals(42, vm.uiState.value.cases.size)
        assertTrue(vm.uiState.value.cases.none { it.closed })
    }

    @Test
    fun `sorts by resilience both ways with corpus order breaking ties`() = runTest {
        val e = env(extras = false)
        val vm = e.viewModel()
        advanceUntilIdle()
        assertEquals(e.corpus, vm.uiState.value.cases.map { it.id })

        vm.onUiEvent(DocketUiEvent.SortChanged(DocketSort.ResilienceAsc))
        advanceUntilIdle()
        val asc = vm.uiState.value.cases
        assertEquals(
            listOf(850, 900, 900, 950, 950, 1000, 1100, 1100, 1150, 1200, 1200, 1250, 1250, 1250, 1250, 1300, 1300, 1300, 1300, 1300, 1350, 1350, 1350, 1350, 1350, 1350, 1400, 1400, 1400, 1400, 1400, 1450, 1450, 1450, 1450, 1500, 1500, 1500, 1500, 1600, 1750, 1800),
            asc.map { it.resilience },
        )
        assertEquals("mean-empty", asc.first().id)
        assertEquals("Observer", asc.first().resilienceBand)

        // Ties keep corpus order in both directions: max-zero-seed (R01) before distinct-sorted (R11) at 900.
        assertEquals(listOf("max-zero-seed", "distinct-sorted"), asc.filter { it.resilience == 900 }.map { it.id })

        vm.onUiEvent(DocketUiEvent.SortChanged(DocketSort.ResilienceDesc))
        advanceUntilIdle()
        val desc = vm.uiState.value.cases
        val corpusOrder = e.corpus.withIndex().associate { (i, id) -> id to i }
        assertEquals(asc.sortedWith(compareByDescending<DocketCaseUi> { it.resilience }.thenBy { corpusOrder.getValue(it.id) }).map { it.id }, desc.map { it.id })
        assertEquals("hash-overflow-64", desc.first().id)
        assertEquals(listOf("max-zero-seed", "distinct-sorted"), desc.filter { it.resilience == 900 }.map { it.id })

        vm.onUiEvent(DocketUiEvent.ClearFilters)
        advanceUntilIdle()
        assertEquals(DocketSort.ResilienceDesc, vm.uiState.value.filter.sort, "Clear filters keeps the sort")
        assertEquals(DocketSort.Corpus, DocketSort.ResilienceDesc.next)
    }

    @Test
    fun `the preview defaults to the daily case and loads its statement and lanes`() = runTest {
        val e = env()
        e.now = day(13) // longest-run: index 13 of the 24 Refute cases
        val vm = e.viewModel()
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals("longest-run", s.selectedCaseId)
        val preview = assertNotNull(s.preview)
        assertFalse(preview.loading)
        assertEquals("Longest increasing run", preview.case.title)
        assertEquals("Return the length of the longest strictly increasing run.", preview.statement)
        assertEquals(listOf("Suspect", "Reference"), preview.lanes.map { it.label })
        assertEquals(listOf(false, true), preview.lanes.map { it.sealed })
        assertEquals(5, preview.parProbes)
        assertEquals(950, preview.case.resilience)

        vm.onUiEvent(DocketUiEvent.CaseSelected("mean-empty"))
        advanceUntilIdle()
        assertEquals("mean-empty", vm.uiState.value.selectedCaseId)
        assertEquals("Integer mean", vm.uiState.value.preview?.case?.title)
        assertEquals(CaseFixtures.loadSpec("mean-empty").manifest.statement, vm.uiState.value.preview?.statement)

        // Filtering the picked case out falls back to the first listed case.
        vm.onUiEvent(DocketUiEvent.FamilyFilterChanged("greedy"))
        advanceUntilIdle()
        assertEquals("interval-cover-longest", vm.uiState.value.selectedCaseId)
        assertEquals("interval-cover-longest", vm.uiState.value.preview?.case?.id)
    }

    @Test
    fun `opening a case sets the bench session and asks for the bench`() = runTest {
        val e = env()
        val vm = e.viewModel()
        val effects = effectsOf(vm)
        advanceUntilIdle()
        assertNull(e.holder.openCaseId.value)

        vm.onUiEvent(DocketUiEvent.CaseOpened("sum-int"))
        advanceUntilIdle()
        assertEquals("sum-int", e.holder.openCaseId.value)
        assertEquals(listOf<DocketEffect>(DocketEffect.ShowBench), effects)
        assertEquals("sum-int", vm.uiState.value.selectedCaseId)
    }

    private fun summary(id: String, claim: ClaimKind = ClaimKind.REFUTE, source: CaseSource = CaseSource.BUNDLED, sortOrder: Int = 0) = CaseSummary(
        id = id,
        title = id,
        claim = claim,
        family = "duplicates",
        tags = emptyList(),
        source = source,
        resilience = RatingSnapshot.Default,
        parProbes = 6,
        sortOrder = sortOrder,
        corpusVersion = 1,
        createdAt = 0,
    )

    private companion object {
        const val SOURCE = "fun solve(a: IntArray): Int { return 0 }"
    }
}
