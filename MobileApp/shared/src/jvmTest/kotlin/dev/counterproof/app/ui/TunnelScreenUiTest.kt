package dev.counterproof.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.bots.SaboteurPhase
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchInspectorSlots
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.InspectorTab
import dev.counterproof.app.presentation.screens.tunnel.TUNNEL_PRIMARY_TAG
import dev.counterproof.app.presentation.screens.tunnel.TunnelPreviewData
import dev.counterproof.app.presentation.screens.tunnel.TunnelScreen
import dev.counterproof.app.presentation.screens.tunnel.TunnelUiEvent
import dev.counterproof.app.presentation.screens.tunnel.TunnelUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Wind Tunnel screen in both layouts, and the Bench's Stress wiring (dock row and Expanded Inspector tab), headlessly. */
@OptIn(ExperimentalTestApi::class)
class TunnelScreenUiTest {
    private fun ComposeUiTest.tunnel(state: TunnelUiState, windowClass: AppWindowClass): MutableList<TunnelUiEvent> {
        val events = mutableListOf<TunnelUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                TunnelScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        waitForIdle()
        return events
    }

    private fun described(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    private fun stateContains(text: String) = SemanticsMatcher("state description contains $text") { it.config.getOrNull(SemanticsProperties.StateDescription)?.contains(text) == true }

    @Test
    fun `compact shows the budget, families, plot and verdict in one column and sends its events`() = runComposeUiTest {
        val events = tunnel(TunnelPreviewData.quicksort, AppWindowClass.Compact)

        onNodeWithContentDescription("Tunnel budget").assert(described("Budget: 64·n log n steps"))
        onNodeWithContentDescription("Benchmark plot").assert(described("2 series · Sorted ↑ n^2, Random n log n · over budget at n = 64"))
        onNodeWithContentDescription("Family Sorted ↑").assert(described("selected, swept, over budget"))
        onNodeWithContentDescription("Auto-Hunt status").assertDoesNotExist()

        onNodeWithContentDescription("Family Sorted ↓").performClick()
        onNodeWithText("Run Sweep").performClick()
        onNodeWithText("Auto-Hunt").assertIsEnabled().performClick()
        onNodeWithContentDescription("Tunnel verdict").performScrollTo()
            .assert(described("Exceeded budget at n = 64 · Sorted ↑ took 35,362 steps (limit 24,576) · Fitted: ~n^2, above n log n"))
        onNodeWithText("Save Proof").performScrollTo().assertIsEnabled().performClick()
        onNodeWithContentDescription("Tunnel readout").assert(stateContains("n = 64"))

        assertEquals(
            listOf(TunnelUiEvent.FamilyToggled("sorted-down"), TunnelUiEvent.RunSweep, TunnelUiEvent.RunSaboteur, TunnelUiEvent.SealRecipe),
            events,
        )
    }

    @Test
    fun `expanded puts the fit table and verdict beside the plot, and each fit row reruns its family`() = runComposeUiTest {
        val events = tunnel(TunnelPreviewData.quicksort, AppWindowClass.Expanded)

        onNodeWithContentDescription("Fit Sorted ↑").assert(stateContains("over at n = 64"))
        onNodeWithContentDescription("Fit Random").assertExists()
        onNodeWithContentDescription("Tunnel verdict").assertExists()
        // Each fit row's Run reruns its family; the legend toggles and picks guides.
        onNode(hasText("Run") and hasAnyAncestor(hasContentDescription("Fit Random"))).performClick()
        onNodeWithContentDescription("Series Random").performClick()
        onNodeWithContentDescription("Guide lines through Random").performClick()

        assertEquals(TunnelUiEvent.RunFamily("random"), events.first())
        assertTrue(TunnelUiEvent.SeriesVisibilityToggled("0:random") in events, "$events")
        assertTrue(TunnelUiEvent.SeriesSelected("0:random") in events, "$events")
    }

    @Test
    fun `a running sweep offers stop and disables seal, and loading and trapped states render`() = runComposeUiTest {
        var state: TunnelUiState by mutableStateOf(TunnelPreviewData.streaming)
        val events = mutableListOf<TunnelUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                TunnelScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        waitForIdle()
        onNodeWithText("Stop").performClick()
        onNodeWithText("Run Sweep").assertDoesNotExist()
        onNodeWithText("Auto-Hunt").assertIsNotEnabled()
        onNodeWithContentDescription("Family Sorted ↑").assert(described("selected, sweeping"))
        onNodeWithContentDescription("Tunnel verdict").performScrollTo().assert(described("Within budget on every pattern tried · Fitted: ~n log n"))
        assertEquals(listOf<TunnelUiEvent>(TunnelUiEvent.StopSweep), events)

        state = TunnelPreviewData.trapped
        waitForIdle()
        onNodeWithContentDescription("Tunnel verdict").performScrollTo()
            .assert(described("Exceeded budget at n = 2048 · Bamboo hit the stack limit (limit 196,608 steps) · Fitted: at least n"))

        state = TunnelPreviewData.empty
        waitForIdle()
        onNodeWithContentDescription("Tunnel verdict").performScrollTo().assert(described("Not run yet. Pick input patterns and run a benchmark."))
        onNodeWithText("Save Proof").assertDoesNotExist()

        state = TunnelPreviewData.loading
        waitForIdle()
        onNodeWithText("Loading the Stress Test…").assertExists()

        state = TunnelUiState(loading = false, error = "Sort variants has no size parameter to sweep.")
        waitForIdle()
        onNodeWithText("Sort variants has no size parameter to sweep.").assertExists()
    }

    @Test
    fun `the Auto-Hunt status streams its phase and tries, then states what it found`() = runComposeUiTest {
        var state: TunnelUiState by mutableStateOf(TunnelPreviewData.saboteur)
        val events = mutableListOf<TunnelUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                TunnelScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Auto-Hunt status").performScrollTo()
            .assert(described("Auto-Hunt · climbing steps · 37 of 400 inputs · Leading pattern Sorted ↑ · peak 35,362 steps"))
        onNodeWithText("Auto-Hunt").assertIsNotEnabled()
        onNodeWithText("Stop").performClick()
        assertEquals(listOf<TunnelUiEvent>(TunnelUiEvent.StopSweep), events)

        val base = TunnelPreviewData.saboteur.saboteur!!
        state = TunnelPreviewData.quicksort.copy(saboteur = base.copy(running = false, finished = true, phase = SaboteurPhase.RACE, probesUsed = 1, breachAtN = 64, breachFuel = 35_362, breachBudget = 24_576))
        waitForIdle()
        onNodeWithContentDescription("Auto-Hunt status").performScrollTo()
            .assert(described("Auto-Hunt · done · 1 of 400 inputs · Leading pattern Sorted ↑ · peak 35,362 steps · Over budget at n = 64: 35,362 steps against 24,576"))
        onNodeWithText("Auto-Hunt").assertIsEnabled()

        state = TunnelPreviewData.quicksort.copy(saboteur = base.copy(running = false, finished = true, leader = null, peakFuel = 412, probesUsed = 19, breachAtN = 1, breachFuel = 412, breachBudget = 20, climbed = true))
        waitForIdle()
        onNodeWithContentDescription("Auto-Hunt status").performScrollTo()
            .assert(described("Auto-Hunt · done · 19 of 400 inputs · Peak 412 steps · Pushed an input to 412 steps at n = 1 (budget 20), no recipe"))

        state = TunnelPreviewData.quicksort.copy(saboteur = base.copy(running = false, finished = true, probesUsed = 400))
        waitForIdle()
        onNodeWithContentDescription("Auto-Hunt status").performScrollTo().assert(stateContains("No breach in 400 inputs: the budget held"))

        state = TunnelPreviewData.quicksort.copy(saboteur = base.copy(running = false, finished = false, probesUsed = 12))
        waitForIdle()
        onNodeWithContentDescription("Auto-Hunt status").performScrollTo().assert(stateContains("Auto-Hunt · stopped · 12 of 400 inputs"))
    }

    @Test
    fun `a stress bench offers open wind tunnel off expanded and hosts the tunnel in the expanded inspector`() = runComposeUiTest {
        val stress = BenchPreviewData.split.copy(case = BenchPreviewData.split.case!!.copy(claim = ClaimKind.STRESS))
        var state: BenchUiState by mutableStateOf(stress)
        var windowClass by mutableStateOf(AppWindowClass.Compact)
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(
                    uiState = state,
                    onUiEvent = { events += it },
                    windowClass = windowClass,
                    inspectorSlots = BenchInspectorSlots(tunnel = { caseId -> Text("Tunnel panel for $caseId") }),
                )
            }
        }
        waitForIdle()

        onNodeWithText("Open Benchmark").performClick()
        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.OpenTunnel(AppWindowClass.Compact)), events)

        windowClass = AppWindowClass.Medium
        waitForIdle()
        onNodeWithText("Open Benchmark").performClick()
        assertEquals(BenchUiEvent.OpenTunnel(AppWindowClass.Medium), events.last())

        // Expanded: the Inspector's Tunnel tab hosts the live panel; no dock row.
        events.clear()
        state = stress.copy(inspector = InspectorTab.Tunnel)
        windowClass = AppWindowClass.Expanded
        waitForIdle()
        onNodeWithText("Tunnel panel for ${stress.case!!.id}").assertExists()
        onNodeWithText("Open Benchmark").assertDoesNotExist()
        onNodeWithText("Open Stress Test").assertDoesNotExist()

        // A Find the Bug puzzle never shows a dead Benchmark panel or tab: its drawer offers the Trace only.
        state = BenchPreviewData.split.copy(inspector = InspectorTab.Tunnel)
        waitForIdle()
        onNodeWithText("Benchmark").assertDoesNotExist()
        // A new puzzle: the drawer is collapsed to its strip, which offers the Trace only.
        onNodeWithContentDescription("Toggle Trace drawer").assertExists()
        onNodeWithText("Tunnel panel for ${stress.case!!.id}").assertDoesNotExist()
        assertTrue(events.none { it is BenchUiEvent.OpenTunnel })
    }

    @Test
    fun `Run Sweep is the one primary until a proof can be saved, then Save Proof takes over, and Auto-Hunt never says Saboteur`() = runComposeUiTest {
        var state: TunnelUiState by mutableStateOf(TunnelPreviewData.empty)
        val events = mutableListOf<TunnelUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                TunnelScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        waitForIdle()
        onNodeWithTag(TUNNEL_PRIMARY_TAG).assert(hasText("Run Sweep")).assertIsEnabled()
        onNodeWithText("Save Proof").assertDoesNotExist()
        onNodeWithText("Auto-Hunt").assertIsEnabled().performClick()
        onNodeWithText("Auto-hunt worst input").assertExists()
        onNodeWithText("Run Saboteur").assertDoesNotExist()
        onNodeWithContentDescription("Run Saboteur").assertDoesNotExist()

        // The budget broke and the proof can be saved: Save Proof is the single warm-white CTA, Run Sweep turns tonal.
        state = TunnelPreviewData.quicksort
        waitForIdle()
        onNodeWithTag(TUNNEL_PRIMARY_TAG).performScrollTo().assert(hasText("Save Proof")).assertIsEnabled().performClick()
        onNodeWithText("Run Sweep").assertIsEnabled()
        onNodeWithContentDescription("Tunnel verdict").performScrollTo().assert(stateContains("Exceeded budget at n = 64"))
        onNodeWithText("✓ Budget Broken", useUnmergedTree = true).assertExists()

        // While a sweep runs, Stop is the primary and the proof cannot be saved.
        state = TunnelPreviewData.streaming
        waitForIdle()
        onNodeWithTag(TUNNEL_PRIMARY_TAG).performScrollTo().assert(hasText("Stop"))

        assertEquals(listOf(TunnelUiEvent.RunSaboteur, TunnelUiEvent.SealRecipe), events)
    }
}
