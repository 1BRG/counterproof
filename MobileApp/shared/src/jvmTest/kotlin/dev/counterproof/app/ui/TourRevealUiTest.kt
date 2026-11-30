package dev.counterproof.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.tour_progress_proofs_body
import dev.counterproof.app.generated.resources.tour_progress_proofs_title
import dev.counterproof.app.presentation.components.guide.LocalTourRegistry
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourAnchorRegistry
import dev.counterproof.app.presentation.components.guide.TourController
import dev.counterproof.app.presentation.components.guide.TourHost
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.guide.TourScript
import dev.counterproof.app.presentation.components.guide.TourScroller
import dev.counterproof.app.presentation.components.guide.TourStep
import dev.counterproof.app.presentation.components.guide.TourTags
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.guide.visibleSpotlight
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.ledger.LedgerPreviewData
import dev.counterproof.app.presentation.screens.ledger.LedgerScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The tour scrolls an off-screen target into view before spotlighting it: a lazy item not composed yet (through a
 * registered [TourScroller]), a `verticalScroll` child (through the anchor's own BringIntoViewRequester), and the real
 * Progress screen on a 360 × 640 phone.
 */
@OptIn(ExperimentalTestApi::class)
class TourRevealUiTest {
    private fun step(anchor: TourAnchorId) = TourStep(anchor = anchor, title = Res.string.tour_progress_proofs_title, body = Res.string.tour_progress_proofs_body)

    private fun ComposeUiTest.mountTour(registry: TourAnchorRegistry, steps: List<TourStep>, content: @Composable () -> Unit): TourController {
        val tour = TourController(script = { steps })
        setContent {
            AppTheme(isDarkMode = true) {
                CompositionLocalProvider(LocalTourRegistry provides registry) {
                    Box(Modifier.size(PHONE_W, PHONE_H)) {
                        content()
                        TourHost(tour, registry, AppWindowClass.Compact, reduceMotion = true, isDesktop = false)
                    }
                }
            }
        }
        waitForIdle()
        return tour
    }

    private fun ComposeUiTest.assertSpotlight(state: String) = onNodeWithTag(TourTags.SPOTLIGHT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    private fun ComposeUiTest.phoneViewport() = Rect(0f, 0f, with(density) { PHONE_W.toPx() }, with(density) { PHONE_H.toPx() })

    @Test
    fun `advancing to an anchor in a lazy item not yet composed scrolls it in through the registered scroller`() = runComposeUiTest {
        val registry = TourAnchorRegistry()
        val list = LazyListState()
        val asked = mutableListOf<TourAnchorId>()
        val tour = mountTour(registry, listOf(step(TourAnchorId.LedgerRating), step(TourAnchorId.LedgerProofs))) {
            TourScroller { id ->
                asked += id
                if (id == TourAnchorId.LedgerProofs) {
                    list.animateScrollToItem(PROOFS_ITEM)
                    true
                } else {
                    false
                }
            }
            LazyColumn(Modifier.size(PHONE_W, PHONE_H), state = list) {
                items(ITEMS) { i ->
                    val anchor = when (i) {
                        0 -> Modifier.tourAnchor(TourAnchorId.LedgerRating)
                        PROOFS_ITEM -> Modifier.tourAnchor(TourAnchorId.LedgerProofs)
                        else -> Modifier
                    }
                    Box(Modifier.fillMaxWidth().height(80.dp).then(anchor))
                }
            }
        }
        runOnIdle { tour.start(isReplay = true, kind = TourKind.Progress) }
        waitForIdle()
        assertSpotlight("Highlighting the skill rating")
        assertNull(registry[TourAnchorId.LedgerProofs], "item $PROOFS_ITEM is below the fold and not composed yet")

        onNodeWithTag(TourTags.NEXT).performClick()
        waitForIdle()

        assertTrue(TourAnchorId.LedgerProofs in asked, "the scroller was asked for the Proof Cards: $asked")
        assertTrue(list.firstVisibleItemIndex > 0, "the list scrolled")
        assertNotNull(registry[TourAnchorId.LedgerProofs])
        assertSpotlight("Highlighting the Proof Cards")
    }

    @Test
    fun `an anchor below the fold of a scrolling column is brought into view by its requester`() = runComposeUiTest {
        val registry = TourAnchorRegistry()
        val scroll = ScrollState(0)
        val tour = mountTour(registry, listOf(step(TourAnchorId.LedgerSuites))) {
            Column(Modifier.size(PHONE_W, PHONE_H).verticalScroll(scroll)) {
                Spacer(Modifier.height(1_500.dp))
                Box(Modifier.size(240.dp, 120.dp).tourAnchor(TourAnchorId.LedgerSuites))
                Spacer(Modifier.height(400.dp))
            }
        }
        assertNull(visibleSpotlight(registry[TourAnchorId.LedgerSuites], registry.fullBoundsOf(TourAnchorId.LedgerSuites), phoneViewport()))

        runOnIdle { tour.start(isReplay = true, kind = TourKind.Progress) }
        waitForIdle()

        assertTrue(scroll.value > 0, "the column scrolled to the anchor")
        assertNotNull(visibleSpotlight(registry[TourAnchorId.LedgerSuites], registry.fullBoundsOf(TourAnchorId.LedgerSuites), phoneViewport()))
        assertSpotlight("Highlighting the saved test suites")
    }

    @Test
    fun `the progress tour on a 360 dp phone scrolls the ledger to the proof cards before highlighting them`() = runComposeUiTest {
        val registry = TourAnchorRegistry()
        val tour = mountTour(registry, TourScript.stepsFor(TourKind.Progress)) {
            LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }
        val proofsStep = TourScript.stepsFor(TourKind.Progress).indexOfFirst { it.anchor == TourAnchorId.LedgerProofs }
        assertTrue(proofsStep > 0)
        assertNull(
            visibleSpotlight(registry[TourAnchorId.LedgerProofs], registry.fullBoundsOf(TourAnchorId.LedgerProofs), phoneViewport()),
            "the Proof Cards start below the fold of the phone",
        )

        runOnIdle { tour.start(isReplay = true, kind = TourKind.Progress) }
        waitForIdle()
        repeat(proofsStep) {
            onNodeWithTag(TourTags.NEXT).performClick()
            waitForIdle()
        }

        assertEquals(proofsStep, tour.state.index)
        assertSpotlight("Highlighting the Proof Cards")
    }

    private companion object {
        val PHONE_W = 360.dp
        val PHONE_H = 640.dp
        const val ITEMS = 40
        const val PROOFS_ITEM = 30
    }
}
