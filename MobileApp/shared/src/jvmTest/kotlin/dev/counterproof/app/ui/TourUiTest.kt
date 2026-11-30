package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.audio.LaunchBeat
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.PresetShape
import dev.counterproof.app.presentation.audio.StudioCue
import dev.counterproof.app.presentation.audio.StudioSoundEngine
import dev.counterproof.app.presentation.components.common.DesktopShortcut
import dev.counterproof.app.presentation.components.common.DesktopShortcuts
import dev.counterproof.app.presentation.components.guide.LocalTourRegistry
import dev.counterproof.app.presentation.components.guide.SpotlightOverlay
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourAnchorRegistry
import dev.counterproof.app.presentation.components.guide.TourController
import dev.counterproof.app.presentation.components.guide.TourHost
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.guide.TourRouteHost
import dev.counterproof.app.presentation.components.guide.TourScript
import dev.counterproof.app.presentation.components.guide.TourTags
import dev.counterproof.app.presentation.components.guide.TourUiState
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.LedgerScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.TopLevelScreenRoute
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The guided spotlight tours, headlessly, over a stand-in app: an Expanded 1024 × 700 root whose anchors sit on the
 * "tab" the tour last switched to, exactly like the real screens registering and leaving composition.
 */
@OptIn(ExperimentalTestApi::class)
class TourUiTest {
    private class Host : TourRouteHost {
        var tab: TopLevelScreenRoute by mutableStateOf(LabScreenRoute)
        val shown = mutableListOf<TopLevelScreenRoute>()
        var restoredTo: TopLevelScreenRoute? = null

        override val currentTab: TopLevelScreenRoute get() = tab

        override fun showTab(route: TopLevelScreenRoute) {
            shown += route
            tab = route
        }

        override fun restore(tab: TopLevelScreenRoute, covering: List<ScreenRoute>) {
            restoredTo = tab
            this.tab = tab
        }
    }

    /** A silent engine that records every cue the tour plays. */
    private class RecordingSound : StudioSoundEngine {
        val cues = mutableListOf<StudioCue>()
        override val enabled: Boolean get() = true

        override fun setEnabled(enabled: Boolean) = Unit

        override fun play(cue: StudioCue) {
            cues += cue
        }

        override fun playOnce(key: String, cue: StudioCue) = play(cue)

        override fun stopAll() = Unit

        override fun release() = Unit
    }

    private class Harness(val tour: TourController, val host: Host, val completed: IntArray, val sound: RecordingSound)

    /**
     * Mounts the stand-in app and starts the [kind] tour; [withInputStage] false drops the Bench input stage anchor
     * (the missing-anchor case), and [withReplay] lays a stand-in Trace Replay screen over whatever tab is showing.
     */
    private fun ComposeUiTest.mount(
        withInputStage: Boolean = true,
        kind: TourKind = TourKind.QuickOverview,
        isDesktop: Boolean = true,
        withReplay: Boolean = false,
    ): Harness {
        val completed = intArrayOf(0)
        val host = Host()
        val sound = RecordingSound()
        val tour = TourController(onCompleted = { completed[0]++ })
        val registry = TourAnchorRegistry()
        tour.bindRouteHost(host)
        setContent {
            AppTheme(isDarkMode = true) {
                CompositionLocalProvider(LocalTourRegistry provides registry, LocalStudioSound provides sound) {
                    Box(Modifier.size(ROOT_W, ROOT_H)) {
                        when (host.tab) {
                            BenchScreenRoute -> {
                                Box(Modifier.offset(24.dp, 8.dp).size(200.dp, 40.dp).tourAnchor(TourAnchorId.TopBarTools))
                                Box(Modifier.offset(24.dp, 60.dp).size(300.dp, 400.dp).tourAnchor(TourAnchorId.SpecAndCode))
                                if (withInputStage) Box(Modifier.offset(360.dp, 60.dp).size(300.dp, 400.dp).tourAnchor(TourAnchorId.InputStage))
                                Box(Modifier.offset(24.dp, 520.dp).size(300.dp, 48.dp).tourAnchor(TourAnchorId.ClosenessAndRun))
                                Box(Modifier.offset(0.dp, 650.dp).size(1024.dp, 44.dp).tourAnchor(TourAnchorId.TraceDrawer))
                            }

                            DocketScreenRoute -> {
                                Box(Modifier.offset(28.dp, 40.dp).size(520.dp, 60.dp).tourAnchor(TourAnchorId.DocketDaily))
                                Box(Modifier.offset(28.dp, 120.dp).size(520.dp, 36.dp).tourAnchor(TourAnchorId.DocketModes))
                                Box(Modifier.offset(640.dp, 0.dp).size(384.dp, 700.dp).tourAnchor(TourAnchorId.DocketPreview))
                            }

                            LedgerScreenRoute -> {
                                Box(Modifier.offset(28.dp, 40.dp).size(960.dp, 200.dp).tourAnchor(TourAnchorId.LedgerRating))
                                Box(Modifier.offset(28.dp, 280.dp).size(540.dp, 160.dp).tourAnchor(TourAnchorId.LedgerMastery))
                                Box(Modifier.offset(600.dp, 280.dp).size(380.dp, 160.dp).tourAnchor(TourAnchorId.LedgerProofs))
                                Box(Modifier.offset(28.dp, 480.dp).size(960.dp, 160.dp).tourAnchor(TourAnchorId.LedgerSuites))
                            }

                            LabScreenRoute -> {
                                Box(Modifier.offset(700.dp, 10.dp).size(280.dp, 36.dp).tourAnchor(TourAnchorId.LabProvider))
                                Box(Modifier.offset(28.dp, 80.dp).size(960.dp, 240.dp).tourAnchor(TourAnchorId.LabAgents))
                                Box(Modifier.offset(28.dp, 360.dp).size(960.dp, 160.dp).tourAnchor(TourAnchorId.LabReplays))
                            }

                            else -> Unit
                        }
                        if (withReplay) {
                            Box(Modifier.offset(24.dp, 20.dp).size(976.dp, 48.dp).tourAnchor(TourAnchorId.ReplayTimeline))
                            Box(Modifier.offset(24.dp, 90.dp).size(600.dp, 420.dp).tourAnchor(TourAnchorId.ReplayLanes))
                            Box(Modifier.offset(24.dp, 540.dp).size(240.dp, 40.dp).tourAnchor(TourAnchorId.ReplaySlice))
                            Box(Modifier.offset(660.dp, 90.dp).size(340.dp, 420.dp).tourAnchor(TourAnchorId.ReplayWatch))
                        }
                        TourHost(tour, registry, AppWindowClass.Expanded, reduceMotion = true, isDesktop = isDesktop)
                    }
                }
            }
        }
        runOnIdle { tour.start(isReplay = false, kind = kind) }
        waitForIdle()
        return Harness(tour, host, completed, sound)
    }

    private fun ComposeUiTest.assertTitle(title: String) = onNodeWithText(title).assertIsDisplayed()

    private fun ComposeUiTest.assertSpotlight(state: String) = onNodeWithTag(TourTags.SPOTLIGHT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    private fun ComposeUiTest.next() {
        onNodeWithTag(TourTags.NEXT).performClick()
        waitForIdle()
    }

    @Test
    fun `the quick overview walks steps one to five across tabs and finish restores the origin`() = runComposeUiTest {
        val h = mount()

        assertTitle("Welcome to Counterproof")
        onNodeWithText("Start Tour (25s)").assertIsDisplayed()
        onNodeWithText("Step 1 of 5").assertIsDisplayed()
        assertSpotlight("Nothing highlighted")

        next()
        assertTitle("Shape Any Input")
        assertSpotlight("Highlighting the input stage and presets")
        next()
        assertTitle("Follow the Closeness Signal")
        assertSpotlight("Highlighting the closeness signal")
        next()
        assertTitle("41 Puzzles, 4 Modes")
        assertSpotlight("Highlighting the mode filters")
        assertEquals(DocketScreenRoute, h.host.tab)
        next()
        assertTitle("AI Lab & Deep Guides")
        assertSpotlight("Highlighting the AI provider status")
        assertEquals(LabScreenRoute, h.host.tab)
        onNodeWithText("Finish").assertIsDisplayed()

        next()
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertEquals(1, h.completed[0])
        assertEquals(LabScreenRoute, h.host.restoredTo)
    }

    @Test
    fun `back returns to the previous step and tab`() = runComposeUiTest {
        val h = mount()
        repeat(3) { next() }
        assertTitle("41 Puzzles, 4 Modes")

        onNodeWithTag(TourTags.BACK).performClick()
        waitForIdle()
        assertTitle("Follow the Closeness Signal")
        assertEquals(BenchScreenRoute, h.host.tab)
        assertEquals(0, h.completed[0])
    }

    @Test
    fun `skip on the welcome card and on a later step ends the tour`() = runComposeUiTest {
        val h = mount()
        onNodeWithTag(TourTags.SKIP).performClick()
        waitForIdle()
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertEquals(1, h.completed[0])

        runOnIdle { h.tour.start(isReplay = true) }
        waitForIdle()
        next()
        onNodeWithText("Skip tour").performClick()
        waitForIdle()
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertEquals(2, h.completed[0])
    }

    @Test
    fun `arrow keys step and Escape skips`() = runComposeUiTest {
        val h = mount()
        val overlay = onNodeWithTag(TourTags.OVERLAY)

        overlay.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertTitle("Shape Any Input")
        overlay.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertTitle("Follow the Closeness Signal")
        overlay.performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        assertTitle("Shape Any Input")
        overlay.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertTitle("Follow the Closeness Signal")

        overlay.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertEquals(1, h.completed[0])
        assertEquals(LabScreenRoute, h.host.restoredTo)
    }

    @Test
    fun `a missing anchor hides the cutout and centers the card, a present one moves it beside the spotlight`() = runComposeUiTest {
        mount(withInputStage = false)
        next()
        assertTitle("Shape Any Input")
        assertSpotlight("Nothing highlighted")
        val centered = onNodeWithTag(TourTags.CARD).getBoundsInRoot()
        assertNear(ROOT_W / 2, (centered.left + centered.right) / 2)
        assertNear(ROOT_H / 2, (centered.top + centered.bottom) / 2)

        next()
        assertSpotlight("Highlighting the closeness signal")
        val beside = onNodeWithTag(TourTags.CARD).getBoundsInRoot()
        // The closeness strip spans x 24..324 dp (plus the 8 dp spotlight padding): the card clears it to the right.
        assertTrue(beside.left >= 324.dp + 8.dp, "card at ${beside.left} overlaps the spotlight")
    }

    @Test
    fun `the Solve page tour opens with Next, shows the Desktop hints and finishes on Solve`() = runComposeUiTest {
        val h = mount(kind = TourKind.Solve)

        assertTitle("Read Spec & Code")
        onNodeWithText("Step 1 of 5").assertIsDisplayed()
        onNodeWithText("Next").assertIsDisplayed()
        onNodeWithText("Start Tour (25s)").assertDoesNotExist()
        assertSpotlight("Highlighting the spec and code")
        assertEquals(BenchScreenRoute, h.host.tab)

        repeat(3) { next() }
        assertTitle("Forensic Trace & What-If")
        assertSpotlight("Highlighting the Trace drawer")
        onNodeWithTag(TourTags.DESKTOP_HINT).assertIsDisplayed()
        // ⌘J on a Mac, Ctrl+J on Windows and Linux: whichever this JVM runs on.
        onNodeWithText("Press ${DesktopShortcuts.label(DesktopShortcut.ToggleTrace)} anytime to toggle Trace.").assertIsDisplayed()
        onNodeWithTag(TourTags.KEYS).assertIsDisplayed()

        next()
        assertTitle("Hint & Quick Actions")
        assertSpotlight("Highlighting the Hint and menu buttons")
        onNodeWithText("Press ${DesktopShortcuts.label(DesktopShortcut.QuickActions)} anytime for quick actions.").assertIsDisplayed()
        onNodeWithText("Finish").assertIsDisplayed()

        next()
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertEquals(null, h.host.restoredTo, "a finished page tour stays on its tab")
        assertEquals(BenchScreenRoute, h.host.tab)
        assertEquals(1, h.completed[0])
    }

    @Test
    fun `every top-level page tour spotlights each of its anchors`() = runComposeUiTest {
        val h = mount(kind = TourKind.Puzzles)
        val expected = mapOf(
            TourKind.Puzzles to listOf("Daily Puzzle", "mode filters", "puzzle preview"),
            TourKind.Progress to listOf("skill rating", "bug type mastery", "Proof Cards", "saved test suites"),
            TourKind.AiLab to listOf("AI provider status", "Bug Hunter and Puzzle Creator", "bundled runs"),
        )
        for ((kind, labels) in expected) {
            runOnIdle { h.tour.start(isReplay = true, kind = kind) }
            waitForIdle()
            assertEquals(labels.size, TourScript.stepsFor(kind).size)
            labels.forEachIndexed { i, label ->
                if (i > 0) next()
                assertSpotlight("Highlighting the $label")
            }
        }
    }

    @Test
    fun `a sub-screen page tour runs in place with no navigation and ends where it started`() = runComposeUiTest {
        val h = mount(kind = TourKind.Replay, withReplay = true)

        assertTitle("Scrub the Timeline")
        onNodeWithText("Step 1 of 4").assertIsDisplayed()
        onNodeWithText("Next").assertIsDisplayed()
        onNodeWithText("Start Tour (25s)").assertDoesNotExist()
        for (label in listOf("trace timeline", "code lanes", "Root Cause toggle", "variables panel")) {
            if (label != "trace timeline") next()
            assertSpotlight("Highlighting the $label")
        }
        onNodeWithText("Press X to toggle Root Cause.").assertDoesNotExist()
        next()

        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertTrue(h.host.shown.isEmpty(), "an in-place tour never switches tabs")
        assertEquals(null, h.host.restoredTo)
        assertEquals(LabScreenRoute, h.host.tab)
        assertEquals(1, h.completed[0])
    }

    @Test
    fun `an android sub-page tour plays its cues and never shows the key legend or a desktop hint`() = runComposeUiTest {
        // Expanded but not Desktop: an Android tablet over the Trace Replay screen.
        val h = mount(kind = TourKind.Replay, withReplay = true, isDesktop = false)
        assertTitle("Scrub the Timeline")
        assertTrue(h.sound.cues.isEmpty(), "starting the tour programmatically is silent")

        val detents = mutableListOf<StudioCue>()
        repeat(TourScript.stepsFor(TourKind.Replay).size - 1) { i ->
            // Steps 1 and 3 carry a Desktop hint (the timeline keys, X for Root Cause); Android never shows it.
            onNodeWithTag(TourTags.KEYS).assertDoesNotExist()
            onNodeWithTag(TourTags.DESKTOP_HINT).assertDoesNotExist()
            next()
            detents += StudioCue.FaderDetent((i + 1) * 2 - 4, isZero = false)
            assertEquals(detents, h.sound.cues, "step ${i + 2} plays one fader detent")
        }
        onNodeWithTag(TourTags.KEYS).assertDoesNotExist()
        onNodeWithTag(TourTags.DESKTOP_HINT).assertDoesNotExist()

        onNodeWithTag(TourTags.BACK).performClick()
        waitForIdle()
        assertEquals(StudioCue.FaderDetent(-5, isZero = false), h.sound.cues.last())
        next()

        h.sound.cues.clear()
        next() // Finish
        assertEquals(listOf<StudioCue>(StudioCue.FaderPreset(PresetShape.Rising)), h.sound.cues)
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertTrue(h.host.shown.isEmpty(), "an in-place tour never switches tabs")
        assertEquals(1, h.completed[0])

        runOnIdle { h.tour.start(isReplay = true, kind = TourKind.Replay) }
        waitForIdle()
        h.sound.cues.clear()
        onNodeWithTag(TourTags.OVERLAY).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(listOf<StudioCue>(StudioCue.Launch(LaunchBeat.Settled)), h.sound.cues)
    }

    @Test
    fun `the same sub-page tour on desktop shows the key legend and its desktop hint`() = runComposeUiTest {
        mount(kind = TourKind.Replay, withReplay = true, isDesktop = true)
        assertTitle("Scrub the Timeline")
        onNodeWithTag(TourTags.KEYS).assertIsDisplayed()
        onNodeWithTag(TourTags.DESKTOP_HINT).assertIsDisplayed()
    }

    @Test
    fun `every move plays its tactile cue`() = runComposeUiTest {
        val h = mount()
        assertTrue(h.sound.cues.isEmpty(), "starting the tour programmatically is silent")

        next() // to step 2
        assertEquals(listOf<StudioCue>(StudioCue.FaderDetent(-2, isZero = false)), h.sound.cues)
        next() // to step 3
        assertEquals(StudioCue.FaderDetent(0, isZero = false), h.sound.cues.last())

        onNodeWithTag(TourTags.BACK).performClick()
        waitForIdle()
        assertEquals(StudioCue.FaderDetent(-5, isZero = false), h.sound.cues.last())

        onNodeWithText("Skip tour").performClick()
        waitForIdle()
        assertEquals(StudioCue.Launch(LaunchBeat.Settled), h.sound.cues.last())

        runOnIdle { h.tour.start(isReplay = true, kind = TourKind.AiLab) }
        waitForIdle()
        repeat(2) { next() }
        h.sound.cues.clear()
        next() // Finish
        assertEquals(listOf<StudioCue>(StudioCue.FaderPreset(PresetShape.Rising)), h.sound.cues)
    }

    @Test
    fun `Escape plays the settled beat`() = runComposeUiTest {
        val h = mount()
        onNodeWithTag(TourTags.OVERLAY).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(listOf<StudioCue>(StudioCue.Launch(LaunchBeat.Settled)), h.sound.cues)
    }

    @Test
    fun `an Android tablet never sees the key legend or a Desktop hint`() = runComposeUiTest {
        val traceStep = TourScript.stepsFor(TourKind.Solve).indexOfFirst { it.anchor == TourAnchorId.TraceDrawer }
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.size(ROOT_W, ROOT_H)) {
                    SpotlightOverlay(
                        state = TourUiState(active = true, index = traceStep, kind = TourKind.Solve),
                        registry = TourAnchorRegistry(),
                        windowClass = AppWindowClass.Expanded,
                        reduceMotion = true,
                        isDesktop = false,
                        onNext = {},
                        onBack = {},
                        onSkip = {},
                    )
                }
            }
        }
        waitForIdle()
        assertTitle("Forensic Trace & What-If")
        onNodeWithTag(TourTags.KEYS).assertDoesNotExist()
        onNodeWithTag(TourTags.DESKTOP_HINT).assertDoesNotExist()
        onNodeWithText("→ Next · ← Back · Esc Skip").assertDoesNotExist()
        onNodeWithText("Press ${DesktopShortcuts.label(DesktopShortcut.ToggleTrace)} anytime to toggle Trace.").assertDoesNotExist()
    }

    @Test
    fun `a Compact Desktop window hides the key legend too`() = runComposeUiTest {
        val traceStep = TourScript.stepsFor(TourKind.Solve).indexOfFirst { it.anchor == TourAnchorId.TraceDrawer }
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.size(390.dp, 844.dp)) {
                    SpotlightOverlay(
                        state = TourUiState(active = true, index = traceStep, kind = TourKind.Solve),
                        registry = TourAnchorRegistry(),
                        windowClass = AppWindowClass.Compact,
                        reduceMotion = true,
                        isDesktop = true,
                        onNext = {},
                        onBack = {},
                        onSkip = {},
                    )
                }
            }
        }
        waitForIdle()
        assertTitle("Forensic Trace & What-If")
        onNodeWithTag(TourTags.KEYS).assertDoesNotExist()
        onNodeWithTag(TourTags.DESKTOP_HINT).assertDoesNotExist()
    }

    private fun assertNear(expected: Dp, actual: Dp) = assertTrue(abs(expected.value - actual.value) <= 1f, "expected ~$expected, was $actual")

    private companion object {
        val ROOT_W = 1024.dp
        val ROOT_H = 700.dp
    }
}
