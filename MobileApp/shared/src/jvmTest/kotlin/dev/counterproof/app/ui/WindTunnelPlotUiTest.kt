package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.tunnel.TunnelHoverUi
import dev.counterproof.app.presentation.components.tunnel.TunnelPlotMath
import dev.counterproof.app.presentation.components.tunnel.TunnelPlotPreviewData
import dev.counterproof.app.presentation.components.tunnel.TunnelSeriesUi
import dev.counterproof.app.presentation.components.tunnel.WIND_TUNNEL_PLOT_TAG
import dev.counterproof.app.presentation.components.tunnel.WindTunnelPlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Wind Tunnel plot headlessly: semantics, the legend, the crosshair, and drawing over-budget, trapped and empty data. */
@OptIn(ExperimentalTestApi::class)
class WindTunnelPlotUiTest {
    private val budget = TunnelPlotPreviewData.budget
    private val sizes = TunnelPlotPreviewData.sizes

    private fun plotState(description: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description)

    @Test
    fun `the plot describes its series, fits and budget status`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                WindTunnelPlot(TunnelPlotPreviewData.quicksort, budget, sizes, selectedSeriesKey = "0:sorted-up", onHoverPoint = {}, reduceMotion = true)
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("2 series · Sorted ↑ n^2, Random n log n · over budget at n = 64"))
        onNodeWithText("Sorted ↑ · n^2").assertExists()
        onNodeWithText("Random · n log n").assertExists()
        onNodeWithContentDescription("Guide lines through Sorted ↑").assert(plotState("selected"))
        onNodeWithContentDescription("Guide lines through Random").assert(plotState("not selected"))
    }

    @Test
    fun `legend chips toggle series and pick the guide series`() = runComposeUiTest {
        var series: List<TunnelSeriesUi> by mutableStateOf(TunnelPlotPreviewData.quicksort)
        var selected: String? by mutableStateOf("0:sorted-up")
        setContent {
            AppTheme(isDarkMode = true) {
                WindTunnelPlot(
                    series = series,
                    budget = budget,
                    sizes = sizes,
                    selectedSeriesKey = selected,
                    onHoverPoint = {},
                    onToggleSeries = { key -> series = series.map { if (it.key == key) it.copy(visible = !it.visible) else it } },
                    onSelectSeries = { selected = it },
                )
            }
        }
        waitForIdle()

        onNodeWithContentDescription("Series Random").performClick()
        waitForIdle()
        onNodeWithContentDescription("Series Random").assert(plotState("hidden"))
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("1 series · Sorted ↑ n^2 · over budget at n = 64"))

        onNodeWithContentDescription("Series Sorted ↑").performClick()
        waitForIdle()
        onNodeWithText("Every series is hidden").assertExists()

        onNodeWithContentDescription("Series Random").performClick()
        onNodeWithContentDescription("Guide lines through Random").performClick()
        waitForIdle()
        assertEquals("0:random", selected)
        onNodeWithContentDescription("Guide lines through Random").assert(plotState("selected"))
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("1 series · Random n log n · within budget"))
    }

    @Test
    fun `a press snaps the crosshair to the nearest point and a mouse hover away clears it`() = runComposeUiTest {
        val hovers = mutableListOf<TunnelHoverUi?>()
        setContent {
            AppTheme(isDarkMode = true) {
                Column(Modifier.width(420.dp)) {
                    WindTunnelPlot(TunnelPlotPreviewData.quicksort, budget, sizes, selectedSeriesKey = null, onHoverPoint = { hovers += it }, reduceMotion = true)
                }
            }
        }
        waitForIdle()

        // Where sorted-up's n = 64 point (35,362 fuel) is drawn: the plot's insets and its 10^2..10^7 by 16..1,024 axes.
        val x = TunnelPlotMath.xRange(sizes, TunnelPlotPreviewData.quicksort)
        val y = TunnelPlotMath.yRange(TunnelPlotPreviewData.quicksort, budget, x)
        fun point(width: Float, height: Float, density: Float): Offset {
            val left = 46f * density
            val right = width - 14f * density
            val top = 24f * density
            val bottom = height - 22f * density
            val px = left + (TunnelPlotMath.xOf(64) - x[0]) / (x[1] - x[0]) * (right - left)
            val py = bottom - (TunnelPlotMath.yOf(35_362) - y[0]) / (y[1] - y[0]) * (bottom - top)
            return Offset(px, py)
        }

        onNodeWithTag(WIND_TUNNEL_PLOT_TAG).performTouchInput {
            down(point(width.toFloat(), height.toFloat(), density))
            up()
        }
        waitForIdle()
        val hit = assertNotNull(hovers.lastOrNull(), "the press snapped to a point: $hovers")
        assertEquals("0:sorted-up", hit.seriesKey)
        assertEquals(64, hit.n)
        assertEquals(35_362, hit.fuel)
        assertTrue(hit.overBudget)
        assertEquals("n^2", hit.fitLabel)

        onNodeWithTag(WIND_TUNNEL_PLOT_TAG).performMouseInput {
            moveTo(point(width.toFloat(), height.toFloat(), density))
            moveTo(Offset(1f, 1f))
        }
        waitForIdle()
        assertNull(hovers.last(), "hovering away from every point clears the crosshair")
    }

    @Test
    fun `trapped, streaming and empty series render without throwing`() = runComposeUiTest {
        var series: List<TunnelSeriesUi> by mutableStateOf(TunnelPlotPreviewData.trees)
        var reduceMotion by mutableStateOf(false)
        var plotBudget by mutableStateOf(TunnelPlotPreviewData.treeBudget)
        var plotSizes by mutableStateOf(TunnelPlotPreviewData.treeSizes)
        setContent {
            AppTheme(isDarkMode = true) {
                WindTunnelPlot(series, plotBudget, plotSizes, selectedSeriesKey = series.firstOrNull()?.key, onHoverPoint = {}, reduceMotion = reduceMotion)
            }
        }
        waitForIdle()
        // S03: bamboo hits the stack limit at 2,048 (a hollow marker at the top edge), balanced stays linear.
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("2 series · Bamboo at least n, Balanced n · over budget at n = 2048"))
        onNodeWithText("Bamboo · at least n").assertExists()

        // A sweep streaming in: the fit animates over 250 ms as points arrive.
        plotBudget = budget
        plotSizes = sizes
        for (k in 1..TunnelPlotPreviewData.sortedUpPoints.size) {
            series = listOf(TunnelPlotPreviewData.series(0, "sorted-up", TunnelPlotPreviewData.sortedUpPoints.take(k), budget, familyLabel = "Sorted ↑").copy(running = k < 7))
            mainClock.advanceTimeBy(100)
            waitForIdle()
        }
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("1 series · Sorted ↑ n^2 · over budget at n = 64"))

        // Nothing swept yet.
        reduceMotion = true
        series = emptyList()
        waitForIdle()
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("No sweeps yet"))
        onNodeWithText("Run a sweep to plot steps against n").assertExists()
    }

    @Test
    fun `a canvas smaller than its labels draws without throwing`() = runComposeUiTest {
        // 100 dp is narrower than the insets plus the "stack limit" label; 40 dp is shorter than the insets plus the
        // budget label: every label clamp then has an empty range.
        var height by mutableStateOf(40.dp)
        setContent {
            AppTheme(isDarkMode = true) {
                Column(Modifier.width(100.dp)) {
                    WindTunnelPlot(TunnelPlotPreviewData.trees, TunnelPlotPreviewData.treeBudget, TunnelPlotPreviewData.treeSizes, selectedSeriesKey = null, onHoverPoint = {}, reduceMotion = true, plotHeight = height)
                }
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Wind tunnel plot").assert(plotState("2 series · Bamboo at least n, Balanced n · over budget at n = 2048"))
        height = 0.dp
        waitForIdle()
        onNodeWithContentDescription("Wind tunnel plot").assertExists()
    }
}
