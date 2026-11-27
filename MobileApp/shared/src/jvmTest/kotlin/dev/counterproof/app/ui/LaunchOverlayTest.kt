package dev.counterproof.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.brand.CounterproofLaunchOverlay
import dev.counterproof.app.presentation.components.brand.LaunchFormat
import dev.counterproof.app.presentation.components.brand.LaunchGeometry
import dev.counterproof.app.presentation.components.brand.LaunchOnce
import dev.counterproof.app.presentation.components.brand.LaunchOverlayHost
import dev.counterproof.app.presentation.components.brand.LaunchOverlayTags
import dev.counterproof.app.presentation.components.brand.LaunchTimeline
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
        // Still up after the motion alone: the 250 ms post-first-frame warm-up comes first.
        mainClock.advanceTimeBy(LaunchTimeline.Expanded.settledAt)
        onNodeWithTag(LaunchOverlayTags.OVERLAY).assertExists()

        mainClock.advanceTimeBy(LaunchTimeline.WARM_UP_MS + LaunchTimeline.Expanded.totalMs - LaunchTimeline.Expanded.settledAt + FRAME_SLACK_MS)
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
        // Far short of the 4.8 s natural run: only the skip fade remains.
        mainClock.advanceTimeBy(SKIP_BUDGET_MS)

        assertEquals(1, finished)
        mainClock.advanceTimeBy(LaunchTimeline.WARM_UP_MS + LaunchTimeline.Expanded.totalMs)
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

    @Test
    fun `each lane is one continuous path whose split and spine fractions land on the spec geometry`() {
        for (format in LaunchFormat.entries) {
            val g = LaunchGeometry.of(format)
            val blue = PathMeasure().apply { setPath(PathParser().parsePathString(g.bluePath).toPath(), false) }
            val amber = PathMeasure().apply { setPath(PathParser().parsePathString(g.amberPath).toPath(), false) }
            assertEquals(blue.length, amber.length, blue.length * 0.002f, "$format lanes are equal length")

            for ((name, lane) in listOf("blue" to blue, "amber" to amber)) {
                val split = lane.getPosition(lane.length * g.splitFraction)
                assertEquals(g.splitX, split.x, 1.5f, "$format $name reaches the split x at fP")

                // From the spine on, every point is on the hero C arc: the remaining segment IS the C.
                val radius = lane.getPosition(lane.length).let { hypot(it.x - g.heroCx, it.y - g.heroCy) }
                for (i in 0..20) {
                    val f = g.spineFraction + (1f - g.spineFraction) * i / 20f
                    val p = lane.getPosition(lane.length * f)
                    val r = hypot(p.x - g.heroCx, p.y - g.heroCy)
                    assertTrue(abs(r - radius) < 0.5f, "$format $name at $f is off the C arc: r = $r vs $radius")
                }
            }
        }
    }

    private companion object {
        const val APP_BODY = "Live app content"
        const val FRAME_SLACK_MS = 100L
        const val SKIP_BUDGET_MS = 400L
    }
}
