package dev.counterproof.app.presentation.components.bench

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.gauge_budget
import dev.counterproof.app.generated.resources.gauge_coarse
import dev.counterproof.app.generated.resources.gauge_contract
import dev.counterproof.app.generated.resources.gauge_description
import dev.counterproof.app.generated.resources.gauge_gate
import dev.counterproof.app.generated.resources.gauge_hidden
import dev.counterproof.app.generated.resources.gauge_line
import dev.counterproof.app.generated.resources.gauge_reveal
import dev.counterproof.app.generated.resources.gauge_split
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * The Eval Bar (blueprint Sections 4.1 and 7.2): a ladder of [gateCount] segments, filled to `proximity`, so passed
 * conditions are full and the current one is partly full. [GaugeOrientation.Horizontal] is a [BenchTokens.GaugeHeight]
 * ladder with its caption below; [GaugeOrientation.Vertical] is a [BenchTokens.EvalRailWidth] rail that fills its
 * parent's height, rising bottom-to-top with the percent underneath (the caption lives in its semantics, and the Hint
 * button offers the reveal).
 *
 * - [proximity] is read only in the draw phase (through a critically damped spring) and in a snapshot flow, so a new
 *   reading redraws without recomposing; the semantics follow it to the percent.
 * - A [split] pulses the ladder to [BenchTokens.Signal] for [BenchTokens.SplitPulseMs] and keeps that colour.
 * - A [TargetKind.Contract] target draws in [BenchTokens.Contract] with a hatch: distance to validity.
 * - The caption reads "Condition 2 of 3 · line 9 · `a[i] == a[i - 1]`"; with [gateText] null (hidden code) it reads
 *   "Condition 2 of 3 · hidden" beside a Reveal chip when [onRevealGate] is set.
 */
@Composable
fun ProximityGauge(
    proximity: () -> Float,
    gateIndex: Int,
    gateCount: Int,
    gateText: String?,
    targetKind: TargetKind,
    split: Boolean,
    coarse: Boolean,
    onRevealGate: (() -> Unit)?,
    modifier: Modifier = Modifier,
    gateLine: Int? = null,
    reduceMotion: Boolean = false,
    orientation: GaugeOrientation = GaugeOrientation.Horizontal,
) {
    val segments = gateCount.coerceAtLeast(1)
    val shown = remember { Animatable(proximity().coerceIn(0f, 1f)) }
    var target by remember { mutableFloatStateOf(proximity().coerceIn(0f, 1f)) }
    val currentProximity by rememberUpdatedState(proximity)
    val motion by rememberUpdatedState(reduceMotion)
    LaunchedEffect(Unit) {
        // collectLatest: a new reading retargets the running spring (keeping its velocity) instead of queueing behind it,
        // so the fill tracks a drag rather than replaying settled animations one after another.
        snapshotFlow { currentProximity().coerceIn(0f, 1f) }.collectLatest { value ->
            target = value
            if (motion) {
                shown.snapTo(value)
            } else {
                shown.animateTo(value, spring(dampingRatio = 1f, stiffness = BenchTokens.GaugeStiffness))
            }
        }
    }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(split) {
        if (split && !reduceMotion) {
            pulse.snapTo(1f)
            pulse.animateTo(0f, tween(BenchTokens.SplitPulseMs))
        } else {
            pulse.snapTo(0f)
        }
    }

    val contract = targetKind == TargetKind.Contract
    val percent by remember { derivedStateOf { (target * 100).roundToInt() } }
    val caption = gaugeCaption(gateIndex, segments, gateText, gateLine, targetKind, split, percent)
    val description = stringResource(Res.string.gauge_description)
    val fill = when {
        split -> BenchTokens.Signal
        contract -> BenchTokens.Contract
        else -> BenchTokens.GaugeFill
    }

    if (orientation == GaugeOrientation.Vertical) {
        Column(
            modifier.width(BenchTokens.EvalRailWidth).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Spacer(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = description
                        stateDescription = caption
                        progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f, steps = 0)
                    }
                    .drawWithCache {
                        // Segments stack bottom-to-top with 2 dp gaps; the fill rises from the bottom.
                        val gap = 2.dp.toPx()
                        val segHeight = ((size.height - gap * (segments - 1)) / segments).coerceAtLeast(1f)
                        val radius = CornerRadius(2.dp.toPx())
                        val hatch = Path()
                        val step = 6.dp.toPx()
                        var y = -size.width
                        while (y < size.height) {
                            hatch.moveTo(0f, y + size.width)
                            hatch.lineTo(size.width, y)
                            y += step
                        }
                        val hatchStroke = Stroke(width = 1.dp.toPx())
                        onDrawBehind {
                            val fillY = shown.value * size.height
                            val p = pulse.value
                            val fillColor = if (p > 0f) lerp(fill, BenchTokens.TextPrimary, p * 0.6f) else fill
                            for (i in 0 until segments) {
                                val bottom = size.height - i * (segHeight + gap)
                                val top = bottom - segHeight
                                drawRoundRect(BenchTokens.GaugeTrack, Offset(0f, top), Size(size.width, segHeight), radius)
                                val filled = (fillY - i * (segHeight + gap)).coerceIn(0f, segHeight)
                                if (filled > 0f) drawRoundRect(fillColor, Offset(0f, bottom - filled), Size(size.width, filled), radius)
                            }
                            if (contract) {
                                clipRect(top = size.height - fillY) { drawPath(hatch, BenchTokens.Surface, style = hatchStroke) }
                            }
                        }
                    },
            )
            MonoText(
                "$percent%",
                style = MonoType.caption.copy(textAlign = TextAlign.Center),
                color = when {
                    split -> BenchTokens.Signal
                    contract -> BenchTokens.Contract
                    else -> BenchTokens.TextSecondary
                },
                maxLines = 1,
            )
        }
        return
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(BenchTokens.GaugeHeight)
                .semantics {
                    contentDescription = description
                    stateDescription = caption
                    progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f, steps = 0)
                }
                .drawWithCache {
                    val gap = 3.dp.toPx()
                    val segWidth = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(1f)
                    val radius = CornerRadius(3.dp.toPx())
                    val hatch = Path()
                    val step = 6.dp.toPx()
                    var x = -size.height
                    while (x < size.width) {
                        hatch.moveTo(x, size.height)
                        hatch.lineTo(x + size.height, 0f)
                        x += step
                    }
                    val hatchStroke = Stroke(width = 1.dp.toPx())
                    onDrawBehind {
                        val fillX = shown.value * size.width
                        val p = pulse.value
                        val fillColor = if (p > 0f) lerp(fill, BenchTokens.TextPrimary, p * 0.6f) else fill
                        for (i in 0 until segments) {
                            val left = i * (segWidth + gap)
                            drawRoundRect(BenchTokens.GaugeTrack, Offset(left, 0f), Size(segWidth, size.height), radius)
                            val filled = (fillX - left).coerceIn(0f, segWidth)
                            if (filled > 0f) drawRoundRect(fillColor, Offset(left, 0f), Size(filled, size.height), radius)
                        }
                        if (contract) {
                            clipRect(right = fillX) { drawPath(hatch, BenchTokens.Surface, style = hatchStroke) }
                        }
                    }
                },
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MonoText(
                text = caption,
                modifier = Modifier.weight(1f),
                style = MonoType.caption,
                color = if (split) {
                    BenchTokens.Signal
                } else if (contract) {
                    BenchTokens.Contract
                } else {
                    BenchTokens.TextMuted
                },
                maxLines = 2,
            )
            if (coarse) MonoText(stringResource(Res.string.gauge_coarse), style = MonoType.caption)
            if (gateText == null && !split && !contract && targetKind != TargetKind.Budget && onRevealGate != null) {
                AssistChip(
                    onClick = onRevealGate,
                    label = { Text(stringResource(Res.string.gauge_reveal), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.SurfaceRaised),
                    modifier = Modifier.height(32.dp),
                )
            }
        }
    }
}

/** How the Eval Bar is laid out: a horizontal ladder, or the slim vertical rail beside the input stage. */
enum class GaugeOrientation { Horizontal, Vertical }

/** "Condition 2 of 3 · line 9 · text", "Gate 2 of 3 · hidden", the contract rule, the budget share, or the split. */
@Composable
private fun gaugeCaption(gateIndex: Int, gateCount: Int, gateText: String?, gateLine: Int?, targetKind: TargetKind, split: Boolean, percent: Int): String {
    if (split) return stringResource(Res.string.gauge_split)
    if (targetKind == TargetKind.Contract) return stringResource(Res.string.gauge_contract, gateText ?: "")
    if (targetKind == TargetKind.Budget) return stringResource(Res.string.gauge_budget, "$percent%")
    val gate = stringResource(Res.string.gauge_gate, (gateIndex + 1).coerceAtMost(gateCount), gateCount)
    if (gateText == null) return "$gate · ${stringResource(Res.string.gauge_hidden)}"
    val line = gateLine?.let { " · ${stringResource(Res.string.gauge_line, it)}" } ?: ""
    return "$gate$line · $gateText"
}

@Preview
@Composable
private fun ProximityGaugePreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.padding(16.dp).width(360.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ProximityGauge({ 0.88f }, 1, 2, "a[i] == a[i - 1]", TargetKind.Authored, split = false, coarse = false, onRevealGate = null, gateLine = 5)
            ProximityGauge({ 0.6f }, 1, 3, null, TargetKind.Frontier, split = false, coarse = true, onRevealGate = {})
            ProximityGauge({ 0.4f }, 0, 1, "values must be within -1000..1000", TargetKind.Contract, split = false, coarse = false, onRevealGate = null)
            ProximityGauge({ 1f }, 2, 2, "a[i] == a[i - 1]", TargetKind.Authored, split = true, coarse = false, onRevealGate = null)
        }
    }
}
