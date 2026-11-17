@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.example

import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Demonstrates how to test a `ViewModel` that exposes a `StateFlow`, using the placeholder
 * [BenchViewModel] (Epic 5 turns it into `BenchViewModelTest`).
 *
 * Because a `ViewModel`'s `viewModelScope` runs on `Dispatchers.Main`, tests must
 * override Main with a `TestDispatcher` via `Dispatchers.setMain(...)` and reset it after each test.
 *
 * Flow assertions use plain `kotlinx-coroutines-test` — collect emissions into a list
 * via a launched coroutine on an `UnconfinedTestDispatcher`, then advance the scheduler
 * until idle. No external library (e.g. Turbine) is needed.
 */
class SampleViewModelTest {
    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `bench starts empty`() {
        val state = BenchViewModel().uiState.value
        assertEquals(BenchUiState(), state)
        assertTrue(state.isEmpty)
    }

    @Test
    fun `opening then closing a case emits each state in order`() = runTest {
        val viewModel = BenchViewModel()
        val emissions = mutableListOf<BenchUiState>()
        val collectorJob =
            launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.toList(emissions)
            }

        viewModel.onUiEvent(BenchUiEvent.OnOpenCase("R01"))
        viewModel.onUiEvent(BenchUiEvent.OnCloseCase)
        advanceUntilIdle()

        assertEquals(
            listOf(BenchUiState(), BenchUiState(openCaseId = "R01"), BenchUiState()),
            emissions,
        )
        collectorJob.cancel()
    }
}
