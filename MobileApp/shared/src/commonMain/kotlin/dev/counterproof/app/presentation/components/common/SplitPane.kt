package dev.counterproof.app.presentation.components.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.presentation.theme.BenchTokens
import kotlin.math.max
import kotlin.math.min

/**
 * How far a divider between panes of shares [a] and [b] moves for a drag of [delta] (a share of the width): neither
 * pane may end below [minShare]. A pane already below it (the window shrank after a drag) can grow but not shrink, so
 * the allowed range is never empty (`coerceIn` with an empty range throws).
 */
internal fun dividerMove(a: Float, b: Float, delta: Float, minShare: Float): Float = delta.coerceIn(min(minShare - a, 0f), max(b - minShare, 0f))

/**
 * Two or three side-by-side panes separated by [handleWidth] drag handles (blueprint Section 7.2). [weights] are the
 * initial shares of the width; dragging a handle moves width between its two neighbours, never below [minPaneWidth]
 * (unless the window is too narrow for every pane's minimum).
 */
@Composable
fun SplitPane(
    weights: List<Float>,
    modifier: Modifier = Modifier,
    minPaneWidth: Dp = 240.dp,
    handleWidth: Dp = 8.dp,
    panes: List<@Composable () -> Unit>,
) {
    require(weights.size == panes.size && panes.size in 2..3) { "SplitPane takes two or three panes with one weight each" }
    val shares = remember(weights) {
        val total = weights.sum()
        mutableStateListOf(*weights.map { it / total }.toTypedArray())
    }
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val handles = handleWidth * (panes.size - 1)
        val available = (maxWidth - handles).coerceAtLeast(0.dp)
        val availablePx = with(density) { available.toPx() }.coerceAtLeast(1f)
        val minShare = (with(density) { minPaneWidth.toPx() } / availablePx).coerceAtMost(1f / panes.size)
        Row(Modifier.fillMaxSize()) {
            panes.forEachIndexed { i, pane ->
                Box(Modifier.width(available * shares[i]).fillMaxHeight()) { pane() }
                if (i < panes.lastIndex) {
                    val state = rememberDraggableState { deltaPx ->
                        val moved = dividerMove(shares[i], shares[i + 1], deltaPx / availablePx, minShare)
                        shares[i] += moved
                        shares[i + 1] -= moved
                    }
                    Box(
                        Modifier
                            .width(handleWidth)
                            .fillMaxHeight()
                            .background(BenchTokens.Surface)
                            .draggable(state, Orientation.Horizontal)
                            .semantics { contentDescription = "Pane divider" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(BenchTokens.Grid))
                    }
                }
            }
        }
    }
}
