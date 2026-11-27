package dev.counterproof.app.presentation.components.builder

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.reduction_caption
import dev.counterproof.app.generated.resources.reduction_description
import dev.counterproof.app.generated.resources.reduction_elements
import dev.counterproof.app.generated.resources.reduction_minimal_badge
import dev.counterproof.app.generated.resources.reduction_title
import dev.counterproof.app.presentation.screens.bench.ParamUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.max

/**
 * A finished Auto-Shrink, compact: one `bgRail` row with `Auto-Shrink`, the Newsreader `9 → 2 elements`, the minimal
 * literal and the mint `✓ Minimal` badge, so the builder below takes the room back and editing resumes. Keeps the
 * theatre's semantics ("Shrink progress", state "drop-chunks · 9 to 2 elements").
 */
@Composable
fun ReductionSummary(reduction: ReductionUi, param: ParamUi, paramIndex: Int, modifier: Modifier = Modifier) {
    val caption = stringResource(Res.string.reduction_caption, reduction.pass.ifEmpty { "…" }, reduction.fromElements, reduction.toElements)
    val description = stringResource(Res.string.reduction_description)
    val current = reduction.probe.values.getOrNull(paramIndex)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgRail)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = caption
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(Res.string.reduction_title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textSecondary)
        Text(
            "${reduction.fromElements} → ${reduction.toElements}",
            style = CounterproofTypography.displayHero.copy(fontSize = 20.sp, lineHeight = 24.sp),
            maxLines = 1,
        )
        Text(
            current?.let { valueText(it) } ?: param.name,
            style = CounterproofTypography.codeInline,
            color = CounterproofColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (reduction.minimal) {
            Text(
                stringResource(Res.string.reduction_minimal_badge),
                style = CounterproofTypography.uiLabel,
                color = CounterproofColors.solved,
                maxLines = 1,
                modifier = Modifier.clip(CircleShape).background(CounterproofColors.solvedTint).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/**
 * Auto-Shrink: plays the shrinker's frames on a matte `bgRail` inset panel (blueprint Section 7.2). The header reads
 * `Auto-Shrink`, the active pass and, once done and 1-minimal, a crisp mint `✓ Minimal` badge; below it a Newsreader
 * `9 → 2 elements` counter beside the JetBrains Mono literal of the current frame. Between two frames the bars tween to
 * their new heights and slots, and removed elements fade and collapse. Array parameters animate; interval lists,
 * strings, trees and graphs show the frame in a read-only [IntervalsEditor], [StringCellsEditor], [TreeCanvasEditor]
 * or [GraphCanvasEditor] (snapping); any other parameter shows its value. Semantics: "Shrink progress", state
 * "drop-chunks · 9 to 2 elements".
 */
@Composable
fun ReductionTheatre(
    reduction: ReductionUi,
    param: ParamUi,
    paramIndex: Int,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    height: Dp = 220.dp,
) {
    val caption = stringResource(Res.string.reduction_caption, reduction.pass.ifEmpty { "…" }, reduction.fromElements, reduction.toElements)
    val description = stringResource(Res.string.reduction_description)
    val current = reduction.probe.values.getOrNull(paramIndex)
    val previous = reduction.previous?.values?.getOrNull(paramIndex)
    val range = arrayRange(param.type)
    val progress = remember { Animatable(1f) }
    LaunchedEffect(reduction.frame) {
        if (reduceMotion || previous == null) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(FRAME_TWEEN_MS, easing = FastOutSlowInEasing))
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgRail)
            .semantics {
                contentDescription = description
                stateDescription = caption
            }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.reduction_title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textSecondary)
            if (reduction.pass.isNotEmpty()) {
                Text(" · " + reduction.pass, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1, modifier = Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (reduction.done && reduction.minimal) {
                Text(
                    stringResource(Res.string.reduction_minimal_badge),
                    style = CounterproofTypography.uiLabel,
                    color = CounterproofColors.solved,
                    modifier = Modifier.clip(CircleShape).background(CounterproofColors.solvedTint).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text("${reduction.fromElements} → ${reduction.toElements}", style = CounterproofTypography.displayHero.copy(fontSize = 28.sp, lineHeight = 32.sp))
            Text(
                "  " + stringResource(Res.string.reduction_elements),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                modifier = Modifier.padding(bottom = 4.dp).weight(1f),
            )
            current?.let {
                Text(
                    valueText(it),
                    style = CounterproofTypography.codeInline,
                    color = CounterproofColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 4.dp).widthIn(max = 200.dp),
                )
            }
        }
        val cur = current?.let(::longsOf)
        val type = param.type
        if (current is ProbeValue.IntervalsV && type is ParamType.IntervalsP) {
            IntervalsEditor(current.items, type.min, type.max, type.minCount, type.maxCount, param.name, onChange = {}, onCommit = {}, readOnly = true)
        } else if (current is ProbeValue.StrV && type is ParamType.StrP) {
            StringCellsEditor(current.value, type.alphabet, type.minLength, type.maxLength, param.name, onChange = {}, onCommit = {}, readOnly = true)
        } else if (current is ProbeValue.TreeV && type is ParamType.TreeP) {
            // Frames snap: the tree re-lays out as nodes drop away.
            TreeCanvasEditor(current.parent, type.minNodes, type.maxNodes, param.name, onChange = {}, onCommit = {}, readOnly = true, reduceMotion = true)
        } else if (current is ProbeValue.GraphV && type is ParamType.GraphP) {
            // Surviving nodes keep their places and the layout settles at once on each frame.
            GraphCanvasEditor(current, type, type.maxNodes, param.name, onChange = {}, onCommit = {}, readOnly = true, reduceMotion = true)
        } else if (cur == null || range == null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.Center) {
                Text(current?.let { valueText(it) } ?: "", style = CounterproofTypography.codeBodyDesktop, maxLines = 3)
            }
        } else {
            val prev = previous?.let(::longsOf) ?: cur
            val scale = remember(range) { BarScale(range.first, range.second) }
            Spacer(
                Modifier.fillMaxWidth().height(height).drawWithCache {
                    val top = 18.dp.toPx()
                    val bottom = size.height - 18.dp.toPx()
                    val plot = bottom - top
                    val n = max(prev.size, cur.size)
                    val prevFrac = FloatArray(n) { i -> prev.getOrNull(i)?.let(scale::fraction) ?: scale.fraction(scale.zero) }
                    val curFrac = FloatArray(n) { i -> cur.getOrNull(i)?.let(scale::fraction) ?: scale.fraction(scale.zero) }
                    val prevSlot = size.width / prev.size.coerceAtLeast(1)
                    val curSlot = size.width / cur.size.coerceAtLeast(1)
                    val base = bottom - scale.fraction(scale.zero) * plot
                    val radius = CornerRadius(6.dp.toPx())
                    onDrawBehind {
                        val t = progress.value
                        drawLine(CounterproofColors.chartGrid, Offset(0f, base), Offset(size.width, base))
                        for (i in 0 until n) {
                            val kept = i < cur.size
                            val slot = if (kept) lerp(prevSlot, curSlot, t) else prevSlot * (1f - t)
                            val left = if (kept) i * slot else i * prevSlot
                            val barWidth = slot * 0.7f
                            if (barWidth <= 0.5f) continue
                            val y = bottom - lerp(prevFrac[i], curFrac[i], t) * plot
                            val alpha = if (kept) 1f else 1f - t
                            drawRoundRect(
                                BuilderStyle.Shape,
                                Offset(left + (slot - barWidth) / 2f, minOf(y, base)),
                                Size(barWidth, abs(y - base).coerceAtLeast(1.5f)),
                                radius,
                                alpha = alpha,
                            )
                        }
                    }
                },
            )
        }
    }
}

/** The bar range of an array parameter, or null for any other type. */
internal fun arrayRange(type: ParamType): Pair<Long, Long>? = when (type) {
    is ParamType.IntArrP -> type.min.toLong() to type.max.toLong()
    is ParamType.LongArrP -> type.min to type.max
    else -> null
}

internal fun longsOf(value: ProbeValue): List<Long>? = when (value) {
    is ProbeValue.IntArrV -> value.values.map { it.toLong() }
    is ProbeValue.LongArrV -> value.values
    else -> null
}

private const val FRAME_TWEEN_MS = 200

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

@Preview
@Composable
private fun ReductionTheatrePreview() {
    val type = ParamType.IntArrP(1, 64, -1000, 1000)
    val from = Probe(ProbeValue.IntArrV(listOf(7, 3, 3, 9, 4, 4, 8, 1, 6)))
    val to = Probe(ProbeValue.IntArrV(listOf(3, 3, 9, 4)))
    CounterproofPreviewTheme {
        ReductionTheatre(
            reduction = ReductionUi(to, from, "drop-chunks", 9, 4, evaluations = 12, frame = 2, done = true, minimal = true),
            param = ParamUi("a", type, to.values[0]),
            paramIndex = 0,
            reduceMotion = true,
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}
