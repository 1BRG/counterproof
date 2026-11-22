package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lane_sealed
import dev.counterproof.app.generated.resources.lane_struck_banner
import dev.counterproof.app.presentation.components.common.KiteSyntaxHighlight
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * A lane's Kite source with line numbers, gutter heat bars (execution counts from the trace, `lane.lineHeat`, with
 * [lineCounts] as labels), syntax colours ([KiteSyntaxHighlight]) and two highlights: the current condition's line
 * ([highlightLine]) and the playhead's ([playheadLine], followed by scrolling). A highlighted line gets a 13% tint and a
 * 2 dp accent strip, in [BenchTokens.Signal] when [fault] (the versions disagree) and [BenchTokens.PrimaryAction] otherwise. With the Slice on ([sliceLines] not null) lines outside it are dimmed.
 *
 * Long lines scroll sideways together: every row's code sits in a `horizontalScroll` sharing one state, and each is
 * laid out at the width of the longest line, so all rows report the same scroll range and stay column-aligned while
 * the gutter (marker, heat bar, count, line number) stays put.
 *
 * A tap or click on an identifier (not a press that turns into a scroll, and not a mouse passing over it) inspects it
 * through [onHoverVar]; tapping the inspected one again clears it. [hoveredVar] is underlaid. A sealed lane shows only
 * that it is sealed.
 */
@Composable
fun SourcePane(
    lane: LaneUi?,
    highlightLine: Int?,
    modifier: Modifier = Modifier,
    playheadLine: Int? = null,
    lineCounts: Map<Int, Int> = emptyMap(),
    sliceLines: Set<Int>? = null,
    hoveredVar: String? = null,
    onHoverVar: ((String?) -> Unit)? = null,
    fault: Boolean = false,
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
    val follow = playheadLine ?: highlightLine
    LaunchedEffect(follow) {
        if (follow == null || follow - 1 !in lane.lines.indices) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val shown = visible.size > 2 && follow - 1 in (visible.first().index + 1) until visible.last().index
        if (!shown) listState.animateScrollToItem((follow - 3).coerceAtLeast(0))
    }
    val hover by rememberUpdatedState(onHoverVar)
    val codeStyle = MonoType.code
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Every row is as wide as the longest line, so the shared horizontal scroll state gets one range from all rows.
    val codeWidth = remember(lane.lines, codeStyle, density) {
        val longest = lane.lines.maxByOrNull { it.length }.orEmpty().ifEmpty { " " }
        with(density) { measurer.measure(longest, codeStyle, softWrap = false, maxLines = 1).size.width.toDp() } + 8.dp
    }
    val sideways = rememberScrollState()
    // The active line: a 13% tint and a 2 dp accent strip, Signal once the versions disagree (DESIGN.md, Code).
    val accent = if (fault) BenchTokens.Signal else BenchTokens.PrimaryAction
    val accentFill = accent.copy(alpha = 0.13f)
    // The heat gutter only appears once a run has recorded line counts; before that the plate is just numbers and code.
    val showHeat = lineCounts.isNotEmpty() || lane.lineHeat.any { it > 0f }
    LazyColumn(
        modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "${lane.label} source"
                stateDescription = listOfNotNull(
                    if (lane.struck) "struck" else null,
                    playheadLine?.let { "playhead line $it" },
                    highlightLine?.let { "line $it" },
                    sliceLines?.let { "Slice ${it.size} lines" },
                ).joinToString(" · ")
            },
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (lane.struck) {
            item(key = "struck") {
                MonoText(
                    stringResource(Res.string.lane_struck_banner, lane.label),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MonoType.caption.copy(textDecoration = TextDecoration.LineThrough),
                    color = LaneColors.struck(lane.index),
                    maxLines = 1,
                )
            }
        }
        itemsIndexed(lane.lines) { i, line ->
            val number = i + 1
            val heat = lane.lineHeat.getOrNull(i) ?: 0f
            val count = lineCounts[number]
            val atPlayhead = number == playheadLine
            val current = number == highlightLine || atPlayhead
            val inSlice = sliceLines == null || number in sliceLines
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (current) accentFill else BenchTokens.Surface)
                    .alpha(if (inSlice) 1f else 0.35f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(
                    Modifier.width(BenchTokens.AccentStrip).height(20.dp).drawWithCache {
                        onDrawBehind {
                            if (atPlayhead || number == highlightLine) drawRect(accent, size = Size(size.width, size.height))
                        }
                    },
                )
                Spacer(Modifier.width(2.dp))
                if (showHeat) {
                    // Heat gutter: a bar as long as the line's share of the busiest line's executions.
                    Spacer(
                        Modifier.width(HeatWidth).height(10.dp).drawWithCache {
                            val w = size.width * heat
                            onDrawBehind {
                                if (heat > 0f) drawRect(color.copy(alpha = 0.35f + 0.65f * heat), size = Size(w, size.height))
                            }
                        },
                    )
                    MonoText(
                        count?.let { compactCount(it) } ?: "",
                        modifier = Modifier.width(32.dp).padding(start = 2.dp),
                        style = MonoType.caption,
                        maxLines = 1,
                    )
                }
                MonoText(
                    "$number",
                    modifier = Modifier.width(28.dp).padding(end = 8.dp),
                    style = MonoType.caption.copy(textAlign = TextAlign.End),
                    maxLines = 1,
                )
                Box(Modifier.weight(1f).horizontalScroll(sideways)) {
                    SourceLine(line, hoveredVar, hover, Modifier.width(codeWidth))
                }
            }
        }
    }
}

private val HeatWidth = 20.dp

@Composable
private fun SourceLine(line: String, hoveredVar: String?, onHover: ((String?) -> Unit)?, modifier: Modifier = Modifier) {
    val text = remember(line, hoveredVar) { annotate(line.ifEmpty { " " }, hoveredVar) }
    val layout = remember { mutableStateOf<TextLayoutResult?>(null) }
    val hovered by rememberUpdatedState(hoveredVar)
    val report by rememberUpdatedState(onHover)
    val tap = if (onHover == null) {
        Modifier
    } else {
        // detectTapGestures waits for the up: a press that moves past the touch slop, or whose move a scrolling
        // parent consumes, is cancelled, so scrolling the source never inspects whatever the finger landed on.
        Modifier.pointerInput(line) {
            detectTapGestures(
                onTap = { position ->
                    val l = layout.value ?: return@detectTapGestures
                    val name = identifierAt(line, l.getOffsetForPosition(position)) ?: return@detectTapGestures
                    report?.invoke(if (hovered == name) null else name)
                },
            )
        }
    }
    Text(text, style = MonoType.code, maxLines = 1, softWrap = false, onTextLayout = { layout.value = it }, modifier = modifier.then(tap))
}

private val KEYWORDS = setOf(
    "fun", "val", "var", "if", "else", "for", "in", "while", "do", "return", "when", "until", "downTo", "step",
    "true", "false", "null", "is", "as", "break", "continue", "require", "check", "error",
)

/** The identifier at [offset] of [line] that can name a variable (not a keyword, a type or a call), or null. */
internal fun identifierAt(line: String, offset: Int): String? {
    if (offset < 0 || offset > line.length) return null
    fun part(c: Char) = c.isLetterOrDigit() || c == '_'
    var start = offset.coerceAtMost(line.length)
    if (start == line.length || !part(line[start])) {
        if (start > 0 && part(line[start - 1])) start-- else return null
    }
    while (start > 0 && part(line[start - 1])) start--
    var end = start
    while (end < line.length && part(line[end])) end++
    val word = line.substring(start, end)
    if (word.isEmpty() || word[0].isDigit() || word[0].isUpperCase() || word in KEYWORDS) return null
    if (line.startsWith("//", line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0))) return null
    var after = end
    while (after < line.length && line[after] == ' ') after++
    if (after < line.length && line[after] == '(') return null
    return word
}

private fun annotate(line: String, name: String?): AnnotatedString {
    val colored = KiteSyntaxHighlight.highlight(line)
    if (name == null) return colored
    return buildAnnotatedString {
        append(colored)
        var from = 0
        while (true) {
            val i = line.indexOf(name, from)
            if (i < 0) break
            val end = i + name.length
            val boundary = (i == 0 || !isWordChar(line[i - 1])) && (end == line.length || !isWordChar(line[end]))
            if (boundary) addStyle(SpanStyle(background = BenchTokens.Grid, color = BenchTokens.TextPrimary), i, end)
            from = end
        }
    }
}

private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

/** `7`, `1.2k`, `34k`, `1.2M`. */
internal fun compactCount(n: Int): String = when {
    n < 1_000 -> "$n"
    n < 10_000 -> "${n / 1000}.${(n % 1000) / 100}k"
    n < 1_000_000 -> "${n / 1000}k"
    else -> "${n / 1_000_000}.${(n % 1_000_000) / 100_000}M"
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
    val heat = listOf(0f, 0.5f, 0.5f, 1f, 0f, 0.5f, 0.5f, 0f, 0f, 0f, 0.5f, 0f, 0.5f, 0f)
    AppTheme(isDarkMode = true) {
        Box(Modifier.background(BenchTokens.Surface).height(320.dp)) {
            SourcePane(
                LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = lines, lineHeat = heat),
                highlightLine = null,
                playheadLine = 6,
                lineCounts = mapOf(2 to 1, 3 to 1, 4 to 2, 6 to 1, 7 to 1, 11 to 1, 13 to 1),
                sliceLines = setOf(2, 3, 4, 6),
                hoveredVar = "run",
            )
        }
    }
}
