package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.components.bench.HintTips
import dev.counterproof.app.presentation.components.bench.RunBar
import dev.counterproof.app.presentation.components.bench.SourcePane
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.BenchKeyMap
import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.components.replay.ForkableType
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.WatchLaneUi
import dev.counterproof.app.presentation.components.replay.WatchPane
import dev.counterproof.app.presentation.components.replay.WatchUi
import dev.counterproof.app.presentation.components.replay.WatchVarUi
import dev.counterproof.app.presentation.navigation.AdaptiveNavChrome
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.HIDE_BOTTOM_BAR_WHILE_SOLVING
import dev.counterproof.app.presentation.navigation.NavChromeTags
import dev.counterproof.app.presentation.navigation.TopLevelNavItems
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchInspectorSlots
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.HintBrushUi
import dev.counterproof.app.presentation.screens.bench.InspectorTab
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bench.SOLVE_CTA_TAG
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure Solve overload rendered headlessly from [BenchPreviewData]: no Koin, no ViewModel, no device. */
@OptIn(ExperimentalTestApi::class)
class BenchScreenUiTest {
    private class Host(initial: BenchUiState) {
        var state by mutableStateOf(initial)
        val events = mutableListOf<BenchUiEvent>()
        var toPuzzles = 0
        var back = 0
    }

    private fun androidx.compose.ui.test.ComposeUiTest.bench(
        state: BenchUiState,
        windowClass: AppWindowClass = AppWindowClass.Compact,
        bout: Boolean = false,
    ): Host {
        val host = Host(state)
        setContent {
            CounterproofPreviewTheme {
                BenchScreen(
                    uiState = host.state,
                    onUiEvent = { host.events += it },
                    windowClass = windowClass,
                    onBack = if (bout) ({ host.back++ }) else null,
                    onNavigateToPuzzles = { host.toPuzzles++ },
                )
            }
        }
        return host
    }

    private fun androidx.compose.ui.test.ComposeUiTest.tab(text: String) = onNode(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun `the split fixture shows the minimal input, a full closeness bar and Save Proof`() = runComposeUiTest {
        bench(BenchPreviewData.split)

        onNodeWithText("Longest increasing run").assertIsDisplayed()
        onNodeWithText("Return the length of the longest strictly increasing run.").assertIsDisplayed()
        onNode(hasContentDescription("Closeness"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Minimal input · [0, 0]"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, androidx.compose.ui.semantics.ProgressBarRangeInfo(1f, 0f..1f)))
        onNodeWithContentDescription("Structure builder for a").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 elements: [0, 0]"),
        )
        onNodeWithContentDescription("Tries · 4").assertExists()
        onNodeWithText("Save Proof").assertIsDisplayed().assertIsEnabled()
        onNodeWithContentDescription("Buggy: 2").assertIsDisplayed()
        onNodeWithContentDescription("Expected: 1").assertIsDisplayed()
    }

    @Test
    fun `run, tries and the code switcher emit their events`() = runComposeUiTest {
        val host = bench(BenchPreviewData.gauge)

        onNodeWithText("Run").performClick()
        onNodeWithContentDescription("Tries · 2").performClick()
        onNodeWithContentDescription("Try 2 · Closer").performClick()
        onNodeWithText("Expected").performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.RunPressed, BenchUiEvent.HistorySelected(2), BenchUiEvent.LaneSelected(1)), host.events)
        // Choosing a try closes the sheet.
        onNodeWithContentDescription("Try 2 · Closer").assertDoesNotExist()
    }

    @Test
    fun `the single primary action morphs from Run to Shrink to Save Proof`() = runComposeUiTest {
        val host = bench(BenchPreviewData.gauge)
        onNodeWithText("Run").assertIsDisplayed()
        onNodeWithText("Shrink").assertDoesNotExist()
        onNodeWithText("Save Proof").assertDoesNotExist()

        // Bug found, not yet shrunk: the tonal Trace earns its place beside Shrink.
        host.state = BenchPreviewData.split.copy(witness = null, canReduce = true)
        waitForIdle()
        onNodeWithText("Run").assertDoesNotExist()
        onNodeWithText("Shrink").performClick()
        onNodeWithText("Trace").performClick()
        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.ReducePressed, BenchUiEvent.PanelSelected(BenchPanel.Trace)), host.events)

        // Minimal and stored: Save Proof; editing a fresh input (the live reading no longer splits) is back to Run.
        host.state = BenchPreviewData.split
        waitForIdle()
        onNodeWithText("Save Proof").assertIsEnabled()
        host.state = BenchPreviewData.split.copy(gauge = BenchPreviewData.split.gauge.copy(split = false, proximity = 0.5f))
        waitForIdle()
        onNodeWithText("Run").assertIsEnabled()
    }

    @Test
    fun `nothing runs while shrinking and the theatre reports the shrink`() = runComposeUiTest {
        bench(BenchPreviewData.reduction)

        onNodeWithText("Shrinking…").assertIsNotEnabled()
        onNodeWithText("Run").assertDoesNotExist()
        onNodeWithText("Save Proof").assertDoesNotExist()
        onNodeWithContentDescription("Shrink progress")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "drop-chunks · 9 to 4 elements"))
        onNodeWithText("Auto-Shrink").assertExists()
    }

    @Test
    fun `the space key runs the probe`() = runComposeUiTest {
        val host = bench(BenchPreviewData.gauge)
        waitForIdle()

        onRoot().performKeyInput { pressKey(Key.Spacebar) }

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.RunPressed), host.events)
    }

    @Test
    fun `the phone back chevron returns to Puzzles, or leaves a Bout`() = runComposeUiTest {
        var bout by mutableStateOf(false)
        var toPuzzles = 0
        var back = 0
        setContent {
            CounterproofPreviewTheme {
                BenchScreen(
                    uiState = BenchPreviewData.gauge,
                    onUiEvent = {},
                    windowClass = AppWindowClass.Compact,
                    onBack = if (bout) ({ back++ }) else null,
                    onNavigateToPuzzles = { toPuzzles++ },
                )
            }
        }

        onNodeWithContentDescription("Back to Puzzles").assertHasClickAction().performClick()
        assertEquals(1, toPuzzles)

        bout = true
        waitForIdle()
        onNodeWithContentDescription("Back").performClick()
        assertEquals(1, back)
        assertEquals(1, toPuzzles)
    }

    @Test
    fun `phone hides the bottom bar while solving`() = runComposeUiTest {
        assertTrue(HIDE_BOTTOM_BAR_WHILE_SOLVING, "Solve reclaims the bottom bar on phones now that it has its own back chevron")
        setContent {
            CounterproofPreviewTheme {
                AdaptiveNavChrome(
                    windowClass = AppWindowClass.Compact,
                    items = TopLevelNavItems,
                    selectedIndex = 0,
                    onSelect = {},
                    onOpenSettings = {},
                    hideBottomBar = HIDE_BOTTOM_BAR_WHILE_SOLVING,
                ) {
                    BenchScreen(uiState = BenchPreviewData.gauge, onUiEvent = {}, windowClass = AppWindowClass.Compact, modifier = Modifier.fillMaxSize())
                }
            }
        }

        onNodeWithTag(NavChromeTags.BOTTOM_BAR).assertDoesNotExist()
        onNodeWithContentDescription("Back to Puzzles").assertIsDisplayed()
        // The dock is in reach instead.
        onNodeWithText("Run").assertIsDisplayed()
    }

    @Test
    fun `with no puzzle open the screen offers Browse Puzzles`() = runComposeUiTest {
        val host = bench(BenchPreviewData.empty)

        onNodeWithText("No puzzle open").assertIsDisplayed()
        onNodeWithText("Browse Puzzles").performClick()
        assertEquals(1, host.toPuzzles)
    }

    @Test
    fun `the hint popover gives a free tip for the bug family and applies the chosen non-spoiling brush`() = runComposeUiTest {
        val state = BenchPreviewData.gauge
        val probe = Probe(state.params.map { it.value })
        val host = bench(state.copy(hintBrush = HintBrushUi(0, probe, "all-equal", "All equal")))

        onNodeWithText("Hint").performClick()
        onNodeWithText("STEP 1 · FREE").assertIsDisplayed()
        // longest-run is a "duplicates" puzzle: its own tip, not the generic one.
        onNodeWithText("Repeat a value", substring = true).assertIsDisplayed()
        onNodeWithText("Apply “All equal”").performClick()

        assertEquals(listOf(BenchUiEvent.HintRequested(0), BenchUiEvent.BrushApplied(0, "all-equal")), host.events)
        onNodeWithText("STEP 1 · FREE").assertDoesNotExist()
    }

    @Test
    fun `the hint hides Apply when no brush qualifies or the choice is for another probe`() = runComposeUiTest {
        val state = BenchPreviewData.gauge
        val probe = Probe(state.params.map { it.value })
        val host = bench(state.copy(hintBrush = HintBrushUi(0, probe, null, null)))

        onNodeWithText("Hint").performClick()
        onNodeWithText("STEP 1 · FREE").assertIsDisplayed()
        onNodeWithText("Apply", substring = true).assertDoesNotExist()
        onNodeWithText("STEP 2 · OPTIONAL").assertDoesNotExist()
        onNodeWithText("Reveal Step 2 (Checkpoint)").assertIsDisplayed()
        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.HintRequested(0)), host.events)

        // A choice made for an older probe is stale: no Apply until the Bench answers for the probe on screen.
        host.state = state.copy(hintBrush = HintBrushUi(0, Probe(ProbeValue.IntArrV(listOf(1, 2, 3))), "all-equal", "All equal"))
        waitForIdle()
        onNodeWithText("Apply", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a signature puzzle shows its own tip and folds its nudge until tapped`() = runComposeUiTest {
        val state = BenchPreviewData.gauge
        bench(state.copy(case = state.case!!.copy(id = "two-bin-greedy", family = "greedy")))

        onNodeWithText("Hint").performClick()
        onNodeWithText("use 5 or more jobs", substring = true).assertIsDisplayed()
        onNodeWithText("identical large jobs", substring = true).assertDoesNotExist()
        onNodeWithText("Show a stronger nudge").performClick()
        onNodeWithText("identical large jobs", substring = true).assertIsDisplayed()
    }

    @Test
    fun `step 2 of the hint reveals the checkpoint, shows it once revealed, and says when none are left`() = runComposeUiTest {
        val hidden = BenchPreviewData.gauge.copy(gauge = BenchPreviewData.gauge.gauge.copy(gateText = null, gateLane = 1), revealsLeft = 1)
        val host = bench(hidden)

        onNodeWithText("Hint").performClick()
        onNodeWithText("Reveal Step 2 (Checkpoint)").performClick()
        onNodeWithText("Reveal exact checkpoint (1 left)").performClick()
        assertEquals(listOf(BenchUiEvent.HintRequested(0), BenchUiEvent.RevealGate), host.events)

        host.state = BenchPreviewData.gauge
        waitForIdle()
        onNodeWithText("a[i] == a[i - 1]").assertIsDisplayed()
        onNodeWithText("Checkpoint · line 5").assertIsDisplayed()

        host.state = hidden.copy(revealsLeft = 0)
        waitForIdle()
        onNodeWithText("No checkpoint reveals remaining").assertIsDisplayed()
    }

    @Test
    fun `step 2 of the hint stays folded until asked for and then stays open for the puzzle`() = runComposeUiTest {
        // The checkpoint is already in view (`a[i] == a[i - 1]` at line 5): opening the Hint must not show it.
        bench(BenchPreviewData.gauge)

        onNodeWithText("Hint").performClick()
        onNodeWithText("STEP 1 · FREE").assertIsDisplayed()
        onNodeWithText("STEP 2 · OPTIONAL").assertDoesNotExist()
        onNodeWithText("a[i] == a[i - 1]").assertDoesNotExist()
        onNodeWithText("Checkpoint · line 5").assertDoesNotExist()

        onNodeWithText("Reveal Step 2 (Checkpoint)").assertHasClickAction().performClick()
        onNodeWithText("STEP 2 · OPTIONAL").assertIsDisplayed()
        onNodeWithText("a[i] == a[i - 1]").assertIsDisplayed()
        onNodeWithText("Reveal Step 2 (Checkpoint)").assertDoesNotExist()

        // Closed (a tap on the scrim) and opened again on the same puzzle: Step 2 is remembered as asked for.
        onNode(SemanticsMatcher("the scrim") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Close" }).performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNodeWithText("STEP 1 · FREE").assertDoesNotExist()
        onNodeWithText("Hint").performClick()
        onNodeWithText("a[i] == a[i - 1]").assertIsDisplayed()
        onNodeWithText("Reveal Step 2 (Checkpoint)").assertDoesNotExist()
    }

    @Test
    fun `every canonical bug family has its own hint tip`() {
        val generic = HintTips.tipFor("something-else")
        for (family in FaultFamilies.canonical) assertTrue(HintTips.tipFor(family) != generic, "$family has a tip")
        assertEquals(FaultFamilies.canonical.toSet(), HintTips.families)
        assertEquals(HintTips.tipFor("off-by-one"), HintTips.tipFor("Off_By_One"))
    }

    @Test
    fun `the expanded workbench shows code, input and closeness over a trace drawer with earned tabs only`() = runComposeUiTest {
        val host = bench(BenchPreviewData.split.copy(lastSessionId = "s1", lastCapsuleId = "c1"), AppWindowClass.Expanded)

        onNodeWithText("Buggy Code").assertIsDisplayed()
        onNodeWithContentDescription("Buggy Code source").assertExists()
        onNodeWithContentDescription("Closeness").assertIsDisplayed()
        onNodeWithText("Find the Bug · Difficulty 950").assertIsDisplayed()
        // The drawer opens collapsed to its tab strip.
        onNodeWithContentDescription("Execution trace").assertDoesNotExist()
        tab("Trace").assertIsDisplayed()
        onNodeWithText("Votes").assertDoesNotExist()
        onNodeWithText("Benchmark").assertDoesNotExist()
        tab("Results").performClick()
        tab("Proof").performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.InspectorSelected(InspectorTab.Debrief), BenchUiEvent.InspectorSelected(InspectorTab.Capsule)), host.events)
    }

    @Test
    fun `desktop Compare & Vote gives the code the whole column and keeps the test input one tap away`() = runComposeUiTest {
        val split = BenchPreviewData.split
        bench(split.copy(case = split.case?.copy(claim = ClaimKind.ARBITRATE)), AppWindowClass.Expanded)
        waitForIdle()

        onNodeWithText("Code").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithTag(SOLVE_CTA_TAG).assertDoesNotExist()

        onNodeWithText("Test Input").performClick()
        waitForIdle()
        onNodeWithText("Test Input").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithTag(SOLVE_CTA_TAG).assertIsDisplayed()
    }

    @Test
    fun `a refute workbench without results or a proof shows only the Trace tab`() = runComposeUiTest {
        bench(BenchPreviewData.split, AppWindowClass.Expanded)

        tab("Trace").assertIsDisplayed()
        tab("Results").assertDoesNotExist()
        tab("Proof").assertDoesNotExist()
    }

    @Test
    fun `ctrl+J and the drawer button open and collapse the desktop trace drawer`() = runComposeUiTest {
        bench(BenchPreviewData.split, AppWindowClass.Expanded)
        waitForIdle()
        onNodeWithContentDescription("Execution trace").assertDoesNotExist()

        onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.J) } }
        waitForIdle()
        onNodeWithContentDescription("Execution trace").assertIsDisplayed()

        onNodeWithContentDescription("Toggle Trace drawer").performClick()
        waitForIdle()
        onNodeWithContentDescription("Execution trace").assertDoesNotExist()
    }

    @Test
    fun `switching puzzles collapses the trace drawer, and a concluded session opens it on Results`() = runComposeUiTest {
        val split = BenchPreviewData.split
        val host = bench(split, AppWindowClass.Expanded)
        waitForIdle()
        onNodeWithContentDescription("Toggle Trace drawer").performClick()
        waitForIdle()
        onNodeWithContentDescription("Execution trace").assertIsDisplayed()

        // Another puzzle (from the Docket, the Daily or a match) starts collapsed again.
        host.state = split.copy(case = split.case!!.copy(id = "another-case", title = "Another puzzle"))
        waitForIdle()
        onNodeWithContentDescription("Execution trace").assertDoesNotExist()

        // Its session concludes: the Results land in the drawer, which opens for them.
        host.state = host.state.copy(lastSessionId = "s2", inspector = InspectorTab.Debrief)
        waitForIdle()
        tab("Results").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
    }

    @Test
    fun `on desktop the dock's Results and the collapsed drawer's tabs expand the drawer on their tab`() = runComposeUiTest {
        // A solved puzzle whose Results already landed in the drawer, which the user then collapsed.
        var state by mutableStateOf(BenchPreviewData.split.copy(lastSessionId = "s1", inspector = InspectorTab.Debrief))
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                BenchScreen(
                    uiState = state,
                    onUiEvent = { e ->
                        events += e
                        when (e) {
                            is BenchUiEvent.InspectorSelected -> state = state.copy(inspector = e.tab)
                            is BenchUiEvent.OpenDebrief -> state = state.copy(inspector = InspectorTab.Debrief)
                            else -> Unit
                        }
                    },
                    windowClass = AppWindowClass.Expanded,
                    inspectorSlots = BenchInspectorSlots(debrief = { id -> Text("Debrief $id") }),
                )
            }
        }
        waitForIdle()
        onNodeWithText("Debrief s1").assertIsDisplayed()
        onNodeWithContentDescription("Toggle Trace drawer").performClick()
        waitForIdle()
        onNodeWithText("Debrief s1").assertDoesNotExist()

        // The dock's tonal Results next to Save Proof (not the drawer tab of the same name).
        onNode(hasText("Results") and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        waitForIdle()
        assertTrue(BenchUiEvent.OpenDebrief(AppWindowClass.Expanded) in events)
        onNodeWithText("Debrief s1").assertIsDisplayed()
        tab("Results").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))

        // Collapsed again, the strip's Trace and Results tabs each expand the drawer on themselves.
        onNodeWithContentDescription("Toggle Trace drawer").performClick()
        waitForIdle()
        tab("Trace").performClick()
        waitForIdle()
        onNodeWithContentDescription("Execution trace").assertIsDisplayed()
        onNodeWithContentDescription("Toggle Trace drawer").performClick()
        waitForIdle()
        tab("Results").performClick()
        waitForIdle()
        onNodeWithText("Debrief s1").assertIsDisplayed()
    }

    @Test
    fun `ctrl+K opens the quick actions and Escape closes them`() = runComposeUiTest {
        bench(BenchPreviewData.gauge, AppWindowClass.Expanded)
        waitForIdle()

        onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        waitForIdle()
        onNodeWithText("Quick actions").assertIsDisplayed()
        onNodeWithText("Show or hide Trace").assertIsDisplayed()

        onRoot().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithText("Quick actions").assertDoesNotExist()
    }

    @Test
    fun `the overflow menu offers version ladder, import and abandon`() = runComposeUiTest {
        val lanes = listOf("S1 zero seed", "S2 prefix only", "S3 Kadane").mapIndexed { i, label -> LaneUi(i, label, LaneRole.REVISION, sealed = false) }
        val lineage = BenchPreviewData.gauge.copy(
            case = BenchPreviewData.gauge.case!!.copy(claim = dev.counterproof.app.engine.casefile.ClaimKind.LINEAGE),
            lanes = lanes,
            lineagePair = 1,
        )
        val host = bench(lineage)

        onNodeWithContentDescription("More").performClick()
        onNodeWithText("View Version Ladder").performClick()
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Import Proof").performClick()
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Abandon Puzzle").performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.OpenLineage, BenchUiEvent.ImportCapsule, BenchUiEvent.AbandonCase), host.events)
    }

    @Test
    fun `the variables panel offers what-if forks on scalars only`() = runComposeUiTest {
        val actions = mutableListOf<TraceAction>()
        val watch = WatchUi(
            listOf(
                WatchLaneUi(
                    lane = 0,
                    label = "Suspect",
                    step = 4,
                    functionName = "solve",
                    line = 12,
                    locals = listOf(
                        WatchVarUi("count", slot = 0, value = "0", raw = 0, type = ForkableType.Int, written = false),
                        WatchVarUi("seen", slot = 1, value = "true", raw = 1, type = ForkableType.Boolean, written = true),
                        WatchVarUi("g", slot = 2, value = "Graph(n=3, m=1)", raw = 0, type = ForkableType.None, written = false),
                        WatchVarUi("a", slot = 3, value = "[0, 0]", raw = 0, type = ForkableType.None, written = false),
                    ),
                ),
            ),
        )
        setContent {
            CounterproofPreviewTheme {
                WatchPane(watch, hover = null, fork = null, forkError = null, onAction = { actions += it })
            }
        }

        onNodeWithText("VARIABLES").assertIsDisplayed()
        onNodeWithText("Click any scalar value to test a What-If fork").assertIsDisplayed()
        onNodeWithContentDescription("What if count").assertExists()
        onNodeWithContentDescription("What if seen").assertExists()
        onNodeWithContentDescription("What if g").assertDoesNotExist()
        onNodeWithContentDescription("What if a").assertDoesNotExist()
        onNodeWithContentDescription("Buggy Code g = Graph(n=3, m=1)").assertIsDisplayed()

        // A Boolean flips at once; an Int opens the keypad.
        onNodeWithContentDescription("What if seen").performClick()
        assertEquals(listOf<TraceAction>(TraceAction.Fork(0, 1, "seen", 0L)), actions)
        onNodeWithContentDescription("What if count").performClick()
        waitForIdle()
        onNodeWithText("Done").assertExists()
    }

    @Test
    fun `the keyboard map follows the blueprint and adds the drawer and quick actions`() {
        assertEquals(BenchKeyAction.Run, BenchKeyMap.actionFor(Key.Spacebar, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Reduce, BenchKeyMap.actionFor(Key.R, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Undo, BenchKeyMap.actionFor(Key.Z, ctrl = true, shift = false))
        assertEquals(BenchKeyAction.Redo, BenchKeyMap.actionFor(Key.Z, ctrl = true, shift = true))
        assertEquals(BenchKeyAction.ToggleLane(2), BenchKeyMap.actionFor(Key.Three, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Step(-10), BenchKeyMap.actionFor(Key.DirectionLeft, ctrl = false, shift = true))
        assertNull(BenchKeyMap.actionFor(Key.Q, ctrl = false, shift = false))
        // Cmd / Ctrl + J and K are the drawer and the quick actions; J, K and L alone still drive playback.
        assertEquals(BenchKeyAction.ToggleDrawer, BenchKeyMap.actionFor(Key.J, ctrl = true, shift = false))
        assertEquals(BenchKeyAction.QuickActions, BenchKeyMap.actionFor(Key.K, ctrl = true, shift = false))
        assertEquals(BenchKeyAction.Run, BenchKeyMap.actionFor(Key.Enter, ctrl = true, shift = false))
        assertEquals(BenchKeyAction.ScrubBack, BenchKeyMap.actionFor(Key.J, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Pause, BenchKeyMap.actionFor(Key.K, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.ScrubForward, BenchKeyMap.actionFor(Key.L, ctrl = false, shift = false))
    }

    @Test
    fun `on a narrow phone every run bar label stays on one line and Run keeps its width`() = runComposeUiTest {
        var runs = 0
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(280.dp)) {
                    RunBar(
                        busy = BenchBusy.Idle,
                        canRun = true,
                        canReduce = true,
                        canUndo = true,
                        canRedo = true,
                        onRun = { runs++ },
                        onReduce = {},
                        onSeal = {},
                        onUndo = {},
                        onRedo = {},
                    )
                }
            }
        }

        for (label in listOf("Undo", "Redo", "Shrink", "Save Proof", "Run")) {
            val box = onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(box.width > box.height, "$label is laid out on one line (${box.width} x ${box.height})")
            assertTrue(box.height < 24.dp, "$label is a single line high (${box.height})")
        }
        val run = onNodeWithText("Run").assertIsDisplayed().assertHasClickAction()
        assertTrue(run.getUnclippedBoundsInRoot().width >= 72.dp, "Run is never squeezed")
        run.performClick()
        assertEquals(1, runs)
    }

    @Test
    fun `the phone solve fits a 360 by 780 window with code, closeness, input and dock all visible`() = runComposeUiTest {
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BenchScreen(uiState = BenchPreviewData.gauge, onUiEvent = {}, windowClass = AppWindowClass.Compact)
                }
            }
        }
        val bottom = 780.dp
        for (node in listOf(
            onNodeWithContentDescription("Code near line 5"),
            onNodeWithContentDescription("Closeness"),
            onNodeWithContentDescription("Structure builder for a"),
            onNodeWithText("Run"),
        )) {
            node.assertIsDisplayed()
            assertTrue(node.getUnclippedBoundsInRoot().bottom <= bottom, "inside the window")
        }
    }

    private fun sourceLane(lines: List<String>) = LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = lines)

    @Test
    fun `the source pane never shows a target directive and numbers its lines without gaps`() = runComposeUiTest {
        // lane_0.kite of longest-run, as authored: the directive is line 5, the `if` it guards line 6.
        val raw = """
            fun solve(a: IntArray): Int {
                var best = 1
                var run = 1
                for (i in 1 until a.size) {
                    //@target a[i] == a[i - 1]
                    if (a[i] >= a[i - 1]) {
                        run++
                    } else {
                        run = 1
                    }
                    best = maxOf(best, run)
                }
                return best
            }
        """.trimIndent()
        val visible = VisibleSource.of(raw)
        val gate = visible.displayLine(5) // the engine's gate line is the directive's own line
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(360.dp).height(600.dp)) {
                    SourcePane(sourceLane(visible.lines), highlightLine = gate, sliceLines = visible.remapLines(setOf(2, 6)))
                }
            }
        }

        onAllNodesWithText("@target", substring = true, useUnmergedTree = true).assertCountEquals(0)
        for (n in 1..13) onNodeWithText("$n", useUnmergedTree = true).assertExists("gutter number $n")
        onAllNodesWithText("14", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(5, gate)
        // Row 5 is the guarded `if`; the pane reports it as the highlighted line.
        val ifRow = onNodeWithText("if (a[i] >= a[i - 1]) {", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val five = onNodeWithText("5", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(five.top < ifRow.bottom && ifRow.top < five.bottom, "gutter 5 sits on the `if` row")
        onNodeWithContentDescription("Buggy Code source")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "line 5 · Root Cause 2 lines"))
    }

    @Test
    fun `long source lines scroll sideways while the line numbers stay put`() = runComposeUiTest {
        val long = "    val longName = alpha + beta + gamma + delta + epsilon + zeta + eta + theta"
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(240.dp).height(200.dp)) {
                    SourcePane(sourceLane(listOf("fun solve(): Int {", long, "    return longName", "}")), highlightLine = null)
                }
            }
        }
        val code = onNodeWithText("val longName", substring = true, useUnmergedTree = true)
        val before = code.getUnclippedBoundsInRoot()
        val numberBefore = onNodeWithText("2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(before.height < 24.dp, "the long line is not wrapped (${before.height})")
        assertTrue(before.right > 240.dp, "the long line runs past the pane")

        code.performTouchInput { swipeLeft() }
        waitForIdle()

        val after = code.getUnclippedBoundsInRoot()
        assertTrue(after.left < before.left, "the code scrolled left")
        assertEquals(numberBefore.left, onNodeWithText("2", useUnmergedTree = true).getUnclippedBoundsInRoot().left, "the gutter stays put")
        // Every row shares the scroll, so the other rows moved by the same amount.
        val other = onNodeWithText("return longName", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(after.left, other.left)
    }

    @Test
    fun `an identifier is inspected by a tap, never by a scroll or a passing mouse`() = runComposeUiTest {
        val target = "    var best = 1"
        val lines = listOf("fun solve(): Int {", target) + List(40) { "    x += 1" } + listOf("    return best", "}")
        val inspected = mutableListOf<String?>()
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(320.dp).height(200.dp)) {
                    SourcePane(sourceLane(lines), highlightLine = null, onHoverVar = { inspected += it })
                }
            }
        }
        val row = onNodeWithText(target, useUnmergedTree = true)
        val rowBox = row.getUnclippedBoundsInRoot()
        val source = onNodeWithContentDescription("Buggy Code source")
        val sourceBox = source.getUnclippedBoundsInRoot()
        // `target` is the longest line, so the row's text is as wide as it (plus the 8 dp end margin).
        val charW = (rowBox.width - 8.dp) / target.length
        val bestX = charW * 10f // inside "best" (characters 8 to 11)

        // A finger that lands on `best` and scrolls the list inspects nothing.
        source.performTouchInput {
            val x = (rowBox.left - sourceBox.left + bestX).toPx()
            val y = (rowBox.top - sourceBox.top + rowBox.height / 2).toPx()
            swipe(Offset(x, y), Offset(x, y - 120.dp.toPx()), durationMillis = 300)
        }
        waitForIdle()
        assertEquals(emptyList(), inspected, "a scroll is not a tap")
    }

    @Test
    fun `a click inspects an identifier and a passing mouse does not`() = runComposeUiTest {
        val target = "    var best = 1"
        val inspected = mutableListOf<String?>()
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(320.dp).height(200.dp)) {
                    SourcePane(sourceLane(listOf("fun solve(): Int {", target, "    return best", "}")), highlightLine = null, onHoverVar = { inspected += it })
                }
            }
        }
        val row = onNodeWithText(target, useUnmergedTree = true)
        val charW = (row.getUnclippedBoundsInRoot().width - 8.dp) / target.length

        row.performMouseInput {
            moveTo(Offset(charW.toPx() * 5f, height / 2f))
            moveTo(Offset(charW.toPx() * 10f, height / 2f))
            moveTo(Offset(charW.toPx() * 14f, height / 2f))
        }
        waitForIdle()
        assertEquals(emptyList(), inspected, "hovering is not a click")

        row.performTouchInput { click(Offset(charW.toPx() * 10f, height / 2f)) }
        waitForIdle()
        assertEquals(listOf<String?>("best"), inspected)
    }
}
