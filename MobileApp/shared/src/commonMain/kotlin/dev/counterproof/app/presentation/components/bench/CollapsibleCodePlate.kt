package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.arena_buggy
import dev.counterproof.app.generated.resources.arena_code_plate
import dev.counterproof.app.generated.resources.arena_expected
import dev.counterproof.app.generated.resources.arena_hide_lines
import dev.counterproof.app.generated.resources.arena_show_all_lines
import dev.counterproof.app.generated.resources.ic_expand_less
import dev.counterproof.app.generated.resources.ic_expand_more
import dev.counterproof.app.generated.resources.lane_sealed
import dev.counterproof.app.generated.resources.lane_trap
import dev.counterproof.app.presentation.components.common.KiteSyntaxHighlight
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bench.OutputChipUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The Compact code plate (`DESIGN.md`, Play arena): a mission eyebrow with a trailing [badge] (the Buggy vs Expected
 * pill), then [visibleLines] lines of [lane]'s code centred on the hot line ([highlightLine], else the first line after
 * the signature), then a "Show all N lines" toggle. While [expanded] it shows [expandedContent] instead (the full
 * [SourcePane], with hover inspection and line heat) under a height cap, so the input stage below never disappears.
 *
 * The hot line gets a 13% tint and a 2 dp accent strip: [BenchTokens.Signal] when [fault], else
 * [BenchTokens.PrimaryAction].
 */
@Composable
fun CollapsibleCodePlate(
    lane: LaneUi?,
    highlightLine: Int?,
    fault: Boolean,
    mission: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
    visibleLines: Int = 4,
    expandedContent: @Composable () -> Unit = {},
) {
    val plate = stringResource(Res.string.arena_code_plate)
    Column(
        modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .semantics {
                contentDescription = plate
                stateDescription = if (expanded) "expanded" else "collapsed"
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Eyebrow(mission, Modifier.weight(1f))
            badge?.invoke()
        }
        val lines = lane?.lines.orEmpty()
        when {
            lane == null -> Unit

            lines.isEmpty() -> MonoText(
                stringResource(Res.string.lane_sealed),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MonoType.caption,
            )

            expanded -> Box(Modifier.fillMaxWidth().heightIn(max = 360.dp)) { expandedContent() }

            else -> {
                val window = remember(lines.size, highlightLine, visibleLines) { hotWindow(lines.size, highlightLine, visibleLines) }
                Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    for (n in window) CodeLineRow(n, lines[n - 1], active = n == highlightLine, fault = fault)
                }
            }
        }
        if (lines.size > visibleLines) {
            val label = if (expanded) stringResource(Res.string.arena_hide_lines) else stringResource(Res.string.arena_show_all_lines, lines.size)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clickable(role = Role.Button, onClickLabel = label, onClick = onToggle)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(label, fontSize = 12.sp, color = BenchTokens.TextMuted)
                Icon(
                    painterResource(if (expanded) Res.drawable.ic_expand_less else Res.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = BenchTokens.TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The display lines (1-based) of a [count]-line window of [total] lines from just above [hot] (else line 2, after the signature). */
internal fun hotWindow(total: Int, hot: Int?, count: Int): IntRange {
    if (total <= 0) return IntRange.EMPTY
    if (total <= count) return 1..total
    val center = (hot ?: 2).coerceIn(1, total)
    // One line of context above the hot line, the rest below it (where the branch body is).
    val start = (center - 1).coerceIn(1, total - count + 1)
    return start until start + count
}

/**
 * One read-only line of code: the number, then the syntax-coloured text on one line (clipped, never wrapped). [active]
 * draws the 13% tint and the 2 dp strip.
 */
@Composable
fun CodeLineRow(number: Int, text: String, active: Boolean, fault: Boolean, modifier: Modifier = Modifier) {
    val accent = if (fault) BenchTokens.Signal else BenchTokens.PrimaryAction
    val colored = remember(text) { KiteSyntaxHighlight.highlight(text.ifEmpty { " " }) }
    Row(
        modifier
            .fillMaxWidth()
            .height(22.dp)
            .background(if (active) accent.copy(alpha = 0.13f) else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(BenchTokens.AccentStrip).fillMaxHeight().background(if (active) accent else Color.Transparent))
        MonoText(
            "$number",
            modifier = Modifier.width(34.dp).padding(end = 12.dp),
            style = MonoType.caption.copy(textAlign = TextAlign.End),
            color = if (active) BenchTokens.TextSecondary else BenchTokens.TextMuted,
            maxLines = 1,
        )
        Text(colored, style = MonoType.code, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
    }
}

/** An 11 sp uppercase section label in [BenchTokens.TextMuted]. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = BenchTokens.TextMuted) {
    Text(
        text.uppercase(),
        modifier = modifier,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** "Buggy" for the buggy version, "Expected" for the reference, else the version's own label. */
@Composable
fun laneDisplayLabel(lane: LaneUi?, fallback: String): String = when (lane?.role) {
    LaneRole.SUSPECT -> stringResource(Res.string.arena_buggy)
    LaneRole.REFERENCE -> stringResource(Res.string.arena_expected)
    else -> lane?.label ?: fallback
}

/**
 * The side-by-side output comparison: `Buggy 3 ≠ Expected 2` once the versions disagree (a Signal pill: 13% fill, 40%
 * border, a leading dot), `Buggy 2 = Expected 2` in quiet colours otherwise. Hidden lanes are left out; nothing is drawn
 * before the first run.
 */
@Composable
fun OutputComparePill(outputs: List<OutputChipUi>, lanes: List<LaneUi>, split: Boolean, modifier: Modifier = Modifier) {
    val shown = outputs.filter { out -> lanes.firstOrNull { it.index == out.lane }?.visible != false }.take(3)
    if (shown.isEmpty()) return
    val trap = stringResource(Res.string.lane_trap)
    val parts = shown.map { out ->
        val label = laneDisplayLabel(lanes.firstOrNull { it.index == out.lane }, "#${out.lane}")
        label to if (out.isTrap) "$trap ${out.text}" else out.text
    }
    val joiner = if (split) " ≠ " else " = "
    val text = parts.joinToString(joiner) { (l, v) -> "$l $v" }
    val shape = RoundedCornerShape(BenchTokens.RadiusTight)
    Row(
        modifier
            .background(if (split) BenchTokens.SignalFill else BenchTokens.SurfaceElevated, shape)
            .border(1.dp, if (split) BenchTokens.SignalBorder else BenchTokens.Grid, shape)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Outputs"
                stateDescription = text
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (split) Box(Modifier.size(6.dp).background(BenchTokens.Signal, CircleShape))
        parts.forEachIndexed { i, (label, value) ->
            if (i > 0) MonoText(joiner.trim(), style = MonoType.value, color = BenchTokens.TextMuted, maxLines = 1)
            Text(label, fontSize = 12.sp, color = if (split) BenchTokens.Signal else BenchTokens.TextSecondary, maxLines = 1)
            MonoText(value, style = MonoType.value, color = if (split) BenchTokens.Signal else BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

@Preview
@Composable
private fun CollapsibleCodePlatePreview() {
    val lines = listOf(
        "fun solve(a: IntArray): Int {",
        "    var best = 1",
        "    var run = 1",
        "    for (i in 1 until a.size) {",
        "        if (a[i] >= a[i - 1]) {",
        "            run += 1",
        "        } else {",
        "            run = 1",
        "        }",
        "        if (run > best) best = run",
        "    }",
        "    return best",
        "}",
    )
    AppTheme(isDarkMode = true) {
        CollapsibleCodePlate(
            lane = LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = lines),
            highlightLine = 5,
            fault = true,
            mission = "Make them disagree",
            expanded = false,
            onToggle = {},
            badge = {
                OutputComparePill(
                    listOf(OutputChipUi(0, "3", false, 0), OutputChipUi(1, "2", false, 1)),
                    listOf(LaneUi(0, "Suspect", LaneRole.SUSPECT, false), LaneUi(1, "Reference", LaneRole.REFERENCE, true)),
                    split = true,
                )
            },
        )
    }
}
