package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.closeness_line
import dev.counterproof.app.generated.resources.code_source_description
import dev.counterproof.app.generated.resources.code_source_hidden
import dev.counterproof.app.generated.resources.code_state_playhead
import dev.counterproof.app.generated.resources.code_state_root_cause
import dev.counterproof.app.generated.resources.code_state_struck
import dev.counterproof.app.generated.resources.hint_locked
import dev.counterproof.app.generated.resources.lane_sealed
import dev.counterproof.app.generated.resources.lane_sealed_note
import dev.counterproof.app.generated.resources.lane_struck_banner
import dev.counterproof.app.presentation.components.studio.CodeLineHighlight
import dev.counterproof.app.presentation.components.studio.KotlinSyntax
import dev.counterproof.app.presentation.components.studio.background
import dev.counterproof.app.presentation.components.studio.gutter
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bench.laneDisplayName
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * An implementation's Kotlin source on the North Star code surface: JetBrains Mono (ligatures off) in the eight syntax
 * colours, line numbers, translucent line highlights with a 2 dp gutter bar, heat from the trace (`lane.lineHeat`, a
 * faint gutter bar) and right-aligned `N×` run counts ([lineCounts]). The current checkpoint's line ([highlightLine])
 * and the playhead's ([playheadLine], followed by scrolling) are highlighted. With Root Cause on ([sliceLines] not
 * null) lines inside it are tinted and the rest dimmed.
 *
 * Long lines scroll sideways together: every row's code sits in a `horizontalScroll` sharing one state, and each is
 * laid out at the width of the longest line, so all rows report the same scroll range and stay column-aligned while
 * the gutter (bar, line number) and the run counts stay put.
 *
 * A tap or click on an identifier (not a press that turns into a scroll, and not a mouse passing over it) inspects it
 * through [onHoverVar]; tapping the inspected one again clears it. [hoveredVar] is underlaid. A hidden implementation
 * shows only that it is hidden.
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
) {
    if (lane == null) return
    if (lane.lines.isEmpty()) {
        val hidden = stringResource(Res.string.code_source_hidden, laneDisplayName(lane))
        Box(modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(Res.string.hint_locked) + "  " + stringResource(Res.string.lane_sealed),
                    style = CounterproofTypography.uiBody,
                    color = CounterproofColors.textMuted,
                    modifier = Modifier.semantics { contentDescription = hidden },
                )
                Text(stringResource(Res.string.lane_sealed_note), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, textAlign = TextAlign.Center)
            }
        }
        return
    }
    val listState = rememberLazyListState()
    val follow = playheadLine ?: highlightLine
    LaunchedEffect(follow) {
        if (follow == null || follow - 1 !in lane.lines.indices) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val shown = visible.size > 2 && follow - 1 in (visible.first().index + 1) until visible.last().index
        // An early focus line in code that fits (or all but fits) the viewport keeps the top in view: scrolling to
        // `follow - 3` would push lines 1–2 (the signature) off the top for no gain. Before the first layout the
        // viewport is unknown, so an early line also anchors at the top.
        val fits = visible.isEmpty() || lane.lines.size <= visible.size + NEARLY_FITS_SLACK
        val target = if (follow <= TOP_ANCHOR_LINE && fits) 0 else (follow - 3).coerceAtLeast(0)
        if (!shown) listState.animateScrollToItem(target)
    }
    val hover by rememberUpdatedState(onHoverVar)
    val compact = LocalAppWindowClass.current == AppWindowClass.Compact
    val codeStyle = if (compact) CounterproofTypography.codeBodyPhone else CounterproofTypography.codeBodyDesktop
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Every row is as wide as the longest line, so the shared horizontal scroll state gets one range from all rows.
    val codeWidth = remember(lane.lines, codeStyle, density) {
        val longest = lane.lines.maxByOrNull { it.length }.orEmpty().ifEmpty { " " }
        with(density) { measurer.measure(longest, codeStyle, softWrap = false, maxLines = 1).size.width.toDp() } + 8.dp
    }
    val sideways = rememberScrollState()
    val description = stringResource(Res.string.code_source_description, laneDisplayName(lane))
    val state = listOfNotNull(
        if (lane.struck) stringResource(Res.string.code_state_struck) else null,
        playheadLine?.let { stringResource(Res.string.code_state_playhead, it) },
        highlightLine?.let { stringResource(Res.string.closeness_line, it) },
        sliceLines?.let { stringResource(Res.string.code_state_root_cause, it.size) },
    ).joinToString(" · ")
    LazyColumn(
        modifier
            .fillMaxSize()
            .semantics {
                contentDescription = description
                stateDescription = state
            },
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (lane.struck) {
            item(key = "struck") {
                Text(
                    stringResource(Res.string.lane_struck_banner, laneDisplayName(lane)),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = CounterproofTypography.uiCaption.copy(textDecoration = TextDecoration.LineThrough),
                    color = CounterproofColors.textMuted,
                    maxLines = 1,
                )
            }
        }
        itemsIndexed(lane.lines) { i, line ->
            val number = i + 1
            val heat = lane.lineHeat.getOrNull(i) ?: 0f
            val count = lineCounts[number]
            val current = number == highlightLine || number == playheadLine
            val inSlice = sliceLines == null || number in sliceLines
            val highlight = when {
                current -> CodeLineHighlight.Active
                sliceLines != null && inSlice -> CodeLineHighlight.RootCause
                else -> CodeLineHighlight.None
            }
            val lit = highlight != CodeLineHighlight.None
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(highlight.background())
                    .alpha(if (inSlice) 1f else 0.35f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The 2 dp gutter bar of a highlighted line; heat shows as a fainter bar when the line is not highlighted.
                Spacer(
                    Modifier.width(2.dp).height(20.dp).drawWithCache {
                        val bar = highlight.gutter()
                        val heatColor = if (heat >= HEAT_HIGH) CounterproofColors.closenessHot else CounterproofColors.closenessWarm
                        val heatAlpha = 0.25f + 0.5f * heat
                        onDrawBehind {
                            if (lit) {
                                drawRect(bar, size = Size(size.width, size.height))
                            } else if (heat > 0f) {
                                drawRect(heatColor, size = Size(size.width, size.height), alpha = heatAlpha)
                            }
                        }
                    },
                )
                Text(
                    "$number",
                    modifier = Modifier.width(40.dp).padding(end = 12.dp),
                    style = codeStyle.copy(textAlign = TextAlign.End),
                    color = if (lit) CounterproofColors.textSecondary else CounterproofColors.textMuted,
                    maxLines = 1,
                )
                Box(Modifier.weight(1f).horizontalScroll(sideways)) {
                    SourceLine(line, codeStyle, hoveredVar, hover, Modifier.width(codeWidth))
                }
                if (lineCounts.isNotEmpty()) {
                    Text(
                        count?.let { compactCount(it) + "×" } ?: "",
                        modifier = Modifier.width(48.dp).padding(end = 12.dp),
                        style = CounterproofTypography.codeInline.copy(textAlign = TextAlign.End),
                        color = if (lit) CounterproofColors.textSecondary else CounterproofColors.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private const val HEAT_HIGH = 0.85f
private const val TOP_ANCHOR_LINE = 6
private const val NEARLY_FITS_SLACK = 2

@Composable
private fun SourceLine(line: String, style: TextStyle, hoveredVar: String?, onHover: ((String?) -> Unit)?, modifier: Modifier = Modifier) {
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
    Text(text, style = style, maxLines = 1, softWrap = false, onTextLayout = { layout.value = it }, modifier = modifier.then(tap))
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

/** [line] in the Kotlin syntax colours, with every whole-word occurrence of the inspected [name] underlaid. */
private fun annotate(line: String, name: String?): AnnotatedString {
    val coloured = KotlinSyntax.highlight(line)
    if (name == null) return coloured
    return buildAnnotatedString {
        append(coloured)
        var from = 0
        while (true) {
            val i = line.indexOf(name, from)
            if (i < 0) break
            val end = i + name.length
            val boundary = (i == 0 || !isWordChar(line[i - 1])) && (end == line.length || !isWordChar(line[end]))
            if (boundary) addStyle(SpanStyle(background = CounterproofColors.bgHover, color = CounterproofColors.textPrimary), i, end)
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
    val heat = listOf(0f, 0.5f, 0.5f, 1f, 0.5f, 0.5f, 0f, 0f, 0f, 0.5f, 0f, 0.5f, 0f)
    CounterproofPreviewTheme {
        Box(Modifier.background(CounterproofColors.bgSurface).height(320.dp)) {
            SourcePane(
                LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = lines, lineHeat = heat),
                highlightLine = null,
                playheadLine = 5,
                lineCounts = mapOf(2 to 1, 3 to 1, 4 to 2, 5 to 1, 6 to 1, 10 to 1, 12 to 1),
                sliceLines = setOf(2, 3, 4, 5),
                hoveredVar = "run",
            )
        }
    }
}
