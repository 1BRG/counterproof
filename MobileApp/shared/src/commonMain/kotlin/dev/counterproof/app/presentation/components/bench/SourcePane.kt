package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lane_sealed
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * A lane's Kite source with line numbers, gutter heat bars (execution counts, Epic 6) and the current gate's line
 * highlighted. A sealed lane shows only that it is sealed.
 */
@Composable
fun SourcePane(
    lane: LaneUi?,
    highlightLine: Int?,
    modifier: Modifier = Modifier,
) {
    if (lane == null) return
    val color = LaneColors.of(lane.index)
    if (lane.lines.isEmpty()) {
        Box(modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            MonoText(stringResource(Res.string.lane_sealed), style = MonoType.caption, modifier = Modifier.semantics { contentDescription = "${lane.label}: sealed" })
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(highlightLine) {
        if (highlightLine != null && highlightLine - 1 in lane.lines.indices) listState.animateScrollToItem((highlightLine - 3).coerceAtLeast(0))
    }
    LazyColumn(
        modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "${lane.label} source"
                stateDescription = highlightLine?.let { "line $it" } ?: ""
            },
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        itemsIndexed(lane.lines) { i, line ->
            val number = i + 1
            val heat = lane.lineHeat.getOrNull(i) ?: 0f
            val current = number == highlightLine
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (current) BenchTokens.Grid else BenchTokens.Surface),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(
                    Modifier.width(4.dp).height(18.dp).drawWithCache {
                        onDrawBehind {
                            if (heat > 0f) drawRect(color.copy(alpha = 0.3f + 0.7f * heat), size = Size(size.width, size.height))
                            if (current) drawRect(color, size = Size(size.width, size.height))
                        }
                    },
                )
                MonoText(
                    "$number",
                    modifier = Modifier.width(32.dp).padding(end = 8.dp),
                    style = MonoType.caption.copy(textAlign = TextAlign.End),
                    maxLines = 1,
                )
                MonoText(line.ifEmpty { " " }, style = MonoType.code, maxLines = 1)
            }
        }
    }
}

@Preview
@Composable
private fun SourcePanePreview() {
    val lines = """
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
    """.trimIndent().lines()
    AppTheme(isDarkMode = true) {
        Box(Modifier.background(BenchTokens.Surface).height(320.dp)) {
            SourcePane(LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = lines), highlightLine = 5)
        }
    }
}
