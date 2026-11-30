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
import dev.counterproof.app.presentation.components.guide.LocalTourRegistry
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourAnchorRegistry
import dev.counterproof.app.presentation.components.guide.TourController
import dev.counterproof.app.presentation.components.guide.TourHost
import dev.counterproof.app.presentation.components.guide.TourRouteHost
import dev.counterproof.app.presentation.components.guide.TourTags
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.TopLevelScreenRoute
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The guided spotlight tour, headlessly, over a stand-in app: an Expanded 1024 × 700 root whose anchors sit on the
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

    private class Harness(val tour: TourController, val host: Host, val completed: IntArray)

    /** Mounts the stand-in app; [withInputStage] false drops the Bench input stage anchor (the missing-anchor case). */
    private fun ComposeUiTest.mount(withInputStage: Boolean = true): Harness {
        val completed = intArrayOf(0)
        val host = Host()
        val tour = TourController(onCompleted = { completed[0]++ })
        val registry = TourAnchorRegistry()
        tour.bindRouteHost(host)
        setContent {
            AppTheme(isDarkMode = true) {
                CompositionLocalProvider(LocalTourRegistry provides registry) {
                    Box(Modifier.size(ROOT_W, ROOT_H)) {
                        when (host.tab) {
                            BenchScreenRoute -> {
                                Box(Modifier.offset(24.dp, 8.dp).size(200.dp, 40.dp).tourAnchor(TourAnchorId.TopBarTools))
                                if (withInputStage) Box(Modifier.offset(24.dp, 80.dp).size(300.dp, 420.dp).tourAnchor(TourAnchorId.InputStage))
                                Box(Modifier.offset(24.dp, 520.dp).size(300.dp, 48.dp).tourAnchor(TourAnchorId.ClosenessAndRun))
                            }

                            DocketScreenRoute -> Box(Modifier.offset(28.dp, 120.dp).size(520.dp, 36.dp).tourAnchor(TourAnchorId.DocketModes))

                            LabScreenRoute -> Box(Modifier.offset(700.dp, 10.dp).size(280.dp, 36.dp).tourAnchor(TourAnchorId.LabProvider))

                            else -> Unit
                        }
                        TourHost(tour, registry, AppWindowClass.Expanded, reduceMotion = true)
                    }
                }
            }
        }
        runOnIdle { tour.start(isReplay = false) }
        waitForIdle()
        return Harness(tour, host, completed)
    }

    private fun ComposeUiTest.assertTitle(title: String) = onNodeWithText(title).assertIsDisplayed()

    private fun ComposeUiTest.assertSpotlight(state: String) = onNodeWithTag(TourTags.SPOTLIGHT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    private fun ComposeUiTest.next() {
        onNodeWithTag(TourTags.NEXT).performClick()
        waitForIdle()
    }

    @Test
    fun `the tour walks steps one to six across tabs and finish restores the origin`() = runComposeUiTest {
        val h = mount()

        assertTitle("Welcome to Counterproof")
        onNodeWithText("Start Tour (35s)").assertIsDisplayed()
        onNodeWithText("Step 1 of 6").assertIsDisplayed()
        assertSpotlight("Nothing highlighted")

        next()
        assertTitle("Craft Inputs Visually")
        assertSpotlight("Highlighting the input stage")
        next()
        assertTitle("Follow the Closeness Signal")
        assertSpotlight("Highlighting the closeness signal")
        next()
        assertTitle("Four Verification Modes")
        assertSpotlight("Highlighting the mode filters")
        assertEquals(DocketScreenRoute, h.host.tab)
        next()
        assertTitle("AI Lab & Verified Replays")
        assertSpotlight("Highlighting the AI provider status")
        assertEquals(LabScreenRoute, h.host.tab)
        next()
        assertTitle("Hints, Shortcuts & Guide")
        assertSpotlight("Highlighting the Hint and menu buttons")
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
        assertTitle("Four Verification Modes")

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
        assertTitle("Craft Inputs Visually")
        overlay.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertTitle("Follow the Closeness Signal")
        overlay.performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        assertTitle("Craft Inputs Visually")
        overlay.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertTitle("Follow the Closeness Signal")

        overlay.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag(TourTags.OVERLAY).assertDoesNotExist()
        assertEquals(1, h.completed[0])
    }

    @Test
    fun `a missing anchor hides the cutout and centers the card, a present one moves it beside the spotlight`() = runComposeUiTest {
        mount(withInputStage = false)
        next()
        assertTitle("Craft Inputs Visually")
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

    private fun assertNear(expected: Dp, actual: Dp) = assertTrue(abs(expected.value - actual.value) <= 1f, "expected ~$expected, was $actual")

    private companion object {
        val ROOT_W = 1024.dp
        val ROOT_H = 700.dp
    }
}
