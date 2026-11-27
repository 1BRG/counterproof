package dev.counterproof.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.brand.CounterproofLaunchOverlay
import dev.counterproof.app.presentation.components.brand.LaunchFormat
import dev.counterproof.app.presentation.components.brand.LaunchOnce
import dev.counterproof.app.presentation.components.brand.LaunchOverlayHost
import dev.counterproof.app.presentation.components.brand.LaunchOverlayTags
import dev.counterproof.app.presentation.components.brand.LaunchTimeline
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LaunchOverlayTest {
    @Test
    fun `without the launch animation the app shows at once and no overlay mounts`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            AppTheme(isDarkMode = true) {
                LaunchOverlayHost(showLaunchAnimation = false, once = LaunchOnce()) { Text(APP_BODY) }
            }
        }

        onNodeWithText(APP_BODY).assertIsDisplayed()
        onNodeWithTag(LaunchOverlayTags.OVERLAY).assertDoesNotExist()
    }

    @Test
    fun `the overlay plays over the app, then removes itself`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            AppTheme(isDarkMode = true) {
                LaunchOverlayHost(showLaunchAnimation = true, once = LaunchOnce()) { Text(APP_BODY) }
            }
        }

        onNodeWithTag(LaunchOverlayTags.OVERLAY).assertExists()
        mainClock.advanceTimeBy(LaunchTimeline.Expanded.totalMs + FRAME_SLACK_MS)
        waitForIdle()

        onNodeWithTag(LaunchOverlayTags.OVERLAY).assertDoesNotExist()
        onNodeWithText(APP_BODY).assertIsDisplayed()
    }

    @Test
    fun `a click skips the overlay at once and calls onFinished once`() = runComposeUiTest {
        mainClock.autoAdvance = false
        var finished = 0
        setContent {
            AppTheme(isDarkMode = true) {
                CounterproofLaunchOverlay(onFinished = { finished++ }, format = LaunchFormat.Expanded)
            }
        }
        mainClock.advanceTimeBy(FRAME_SLACK_MS)
        assertEquals(0, finished)

        onNodeWithTag(LaunchOverlayTags.OVERLAY).performClick()
        // Far short of the 2.5 s natural run: only the skip fade remains.
        mainClock.advanceTimeBy(SKIP_BUDGET_MS)

        assertEquals(1, finished)
        mainClock.advanceTimeBy(LaunchTimeline.Expanded.totalMs)
        assertEquals(1, finished, "onFinished fires exactly once")
    }

    @Test
    fun `reduced motion finishes immediately`() = runComposeUiTest {
        mainClock.autoAdvance = false
        var finished = 0
        setContent {
            AppTheme(isDarkMode = true) {
                CounterproofLaunchOverlay(onFinished = { finished++ }, format = LaunchFormat.Compact, reducedMotion = true)
            }
        }
        mainClock.advanceTimeByFrame()

        assertEquals(1, finished)
    }

    @Test
    fun `the overlay plays once per process, so a recreated host never replays it`() = runComposeUiTest {
        val once = LaunchOnce()
        var generation by mutableIntStateOf(0)
        mainClock.autoAdvance = false
        setContent {
            AppTheme(isDarkMode = true) {
                key(generation) {
                    LaunchOverlayHost(showLaunchAnimation = true, once = once) { Text(APP_BODY) }
                }
            }
        }
        onNodeWithTag(LaunchOverlayTags.OVERLAY).assertExists()

        generation++ // a configuration change re-creates the composition
        mainClock.advanceTimeByFrame()

        onNodeWithTag(LaunchOverlayTags.OVERLAY).assertDoesNotExist()
        onNodeWithText(APP_BODY).assertIsDisplayed()
    }

    private companion object {
        const val APP_BODY = "Live app content"
        const val FRAME_SLACK_MS = 100L
        const val SKIP_BUDGET_MS = 400L
    }
}
