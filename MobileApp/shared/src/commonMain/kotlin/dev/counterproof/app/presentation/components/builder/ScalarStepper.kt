package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_decrement
import dev.counterproof.app.generated.resources.builder_increment
import dev.counterproof.app.generated.resources.scalar_slider
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sign

/** `value + steps`, saturating at `lo..hi` (no Long overflow). */
internal fun stepClamped(value: Long, steps: Long, lo: Long, hi: Long): Long {
    val sum = value + steps
    val overflow = ((value xor sum) and (steps xor sum)) < 0
    return when {
        overflow -> if (steps > 0) hi else lo
        else -> sum.coerceIn(lo, hi)
    }
}

/** Steps for a horizontal scrub of [dxPx] with [stepPx] per step, accelerating so wide ranges stay reachable. */
internal fun scrubSteps(dxPx: Float, stepPx: Float): Long {
    val u = abs(dxPx) / stepPx
    return (sign(dxPx) * (u + u * u * u / 400f)).roundToLong()
}

/**
 * A scalar input (blueprint Section 7.2) in the North Star tactile dialect: one large centred JetBrains Mono number
 * flanked by circular 48 dp tonal `−` / `+`, and a smooth slider (a `closenessTrack` rail filled in `buggyAccent`)
 * over the full `lo..hi` range with its bounds underneath. Holding `−` or `+` repeats with acceleration; a horizontal
 * scrub on the number moves it; tapping the number opens the [NumericKeypad]. [onChange] fires on every step,
 * [onCommit] when the gesture ends. Wide ranges map onto the slider through [BarScale] (symmetric log).
 */
@Composable
fun ScalarStepper(
    value: Long,
    lo: Long,
    hi: Long,
    label: String,
    onChange: (Long) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    var keypad by remember { mutableStateOf(false) }

    fun set(v: Long) {
        val next = v.coerceIn(lo, hi)
        if (next != current) change(next)
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RepeatButton("−", stringResource(Res.string.builder_decrement, label), enabled = !readOnly && value > lo, onStep = { stepClamped(it, -1, lo, hi) }, current = { current }, onChange = { set(it) }, onDone = { commit() })
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = CounterproofTokens.MinTouch)
                    .semantics {
                        contentDescription = label
                        stateDescription = value.toString()
                        role = Role.Button
                        if (!readOnly) {
                            onClick {
                                keypad = true
                                true
                            }
                            customActions = listOf(
                                CustomAccessibilityAction("+1") {
                                    set(stepClamped(current, 1, lo, hi))
                                    commit()
                                    true
                                },
                                CustomAccessibilityAction("-1") {
                                    set(stepClamped(current, -1, lo, hi))
                                    commit()
                                    true
                                },
                            )
                        }
                    }
                    .then(
                        if (readOnly) {
                            Modifier
                        } else {
                            Modifier.pointerInput(lo, hi) {
                                val stepPx = 8.dp.toPx()
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    val start = current
                                    var scrubbed = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!c.pressed) break
                                        val dx = c.position.x - down.position.x
                                        if (!scrubbed && abs(dx) > viewConfiguration.touchSlop) scrubbed = true
                                        if (scrubbed) {
                                            c.consume()
                                            set(stepClamped(start, scrubSteps(dx, stepPx), lo, hi))
                                        }
                                    }
                                    if (scrubbed) commit() else keypad = true
                                }
                            }
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    value.toString(),
                    style = CounterproofTypography.codeBodyDesktop.copy(fontSize = 30.sp, lineHeight = 36.sp),
                    color = CounterproofColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RepeatButton("+", stringResource(Res.string.builder_increment, label), enabled = !readOnly && value < hi, onStep = { stepClamped(it, 1, lo, hi) }, current = { current }, onChange = { set(it) }, onDone = { commit() })
        }
        if (hi > lo) {
            ScalarSlider(value, lo, hi, label, readOnly, onChange = { set(it) }, onCommit = { commit() })
            Row(Modifier.fillMaxWidth()) {
                Text(lo.toString(), style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted, modifier = Modifier.weight(1f), maxLines = 1)
                Text(hi.toString(), style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted, maxLines = 1)
            }
        }
    }
    if (keypad) {
        NumericKeypad(
            title = label,
            initial = value,
            lo = lo,
            hi = hi,
            onDone = {
                keypad = false
                set(it)
                commit()
            },
            onDismiss = { keypad = false },
        )
    }
}

/**
 * The scalar's slider: a 4 dp `closenessTrack` rail, the `buggyAccent` fill up to the value and a warm-white thumb.
 * Press or drag anywhere to set the value ([onChange] per move, [onCommit] on release). Drawn in `drawWithCache` with
 * the value read in the draw phase; exposes progress semantics with `setProgress`.
 */
@Composable
private fun ScalarSlider(value: Long, lo: Long, hi: Long, label: String, readOnly: Boolean, onChange: (Long) -> Unit, onCommit: () -> Unit) {
    val scale = remember(lo, hi) { BarScale(lo, hi) }
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val description = stringResource(Res.string.scalar_slider, label)
    val fraction = scale.fraction(value)
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (!readOnly) {
                    setProgress { f ->
                        change(scale.valueAt(f))
                        commit()
                        true
                    }
                }
            }
            .then(
                if (readOnly) {
                    Modifier
                } else {
                    Modifier.pointerInput(scale) {
                        val thumb = THUMB_RADIUS.toPx()
                        fun valueAt(x: Float): Long = scale.valueAt(((x - thumb) / (size.width - 2 * thumb).coerceAtLeast(1f)).coerceIn(0f, 1f))
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            valueAt(down.position.x).let { if (it != current) change(it) }
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                c.consume()
                                valueAt(c.position.x).let { if (it != current) change(it) }
                            }
                            commit()
                        }
                    }
                },
            )
            .drawWithCache {
                val thumb = THUMB_RADIUS.toPx()
                val trackH = 4.dp.toPx()
                val y = size.height / 2f
                val width = (size.width - 2 * thumb).coerceAtLeast(1f)
                val radius = CornerRadius(trackH / 2f)
                val x = thumb + scale.fraction(current) * width
                onDrawBehind {
                    drawRoundRect(CounterproofColors.closenessTrack, Offset(thumb, y - trackH / 2f), Size(width, trackH), radius)
                    drawRoundRect(CounterproofColors.buggyAccent, Offset(thumb, y - trackH / 2f), Size((x - thumb).coerceAtLeast(trackH), trackH), radius)
                    drawCircle(CounterproofColors.textPrimary, thumb, Offset(x, y))
                }
            },
    )
}

private val THUMB_RADIUS = 9.dp

/** A round tonal button that steps once on press, then repeats with acceleration while held; [onDone] on release. */
@Composable
private fun RepeatButton(
    glyph: String,
    description: String,
    enabled: Boolean,
    onStep: (Long) -> Long,
    current: () -> Long,
    onChange: (Long) -> Unit,
    onDone: () -> Unit,
) {
    // The gesture below is installed once; read the latest callbacks (and the bounds they close over) through state.
    val isEnabled by rememberUpdatedState(enabled)
    val step by rememberUpdatedState(onStep)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Box(
        Modifier
            .size(CounterproofTokens.MinTouch)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .semantics {
                contentDescription = description
                role = Role.Button
                if (enabled) {
                    onClick {
                        onChange(onStep(current()))
                        onDone()
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown()
                        if (!isEnabled) return@awaitEachGesture
                        var local = current()
                        val repeat = launch {
                            local = step(local)
                            change(local)
                            delay(400)
                            var period = 120L
                            while (isActive) {
                                local = step(local)
                                change(local)
                                delay(period)
                                period = max(16L, period * 85 / 100)
                            }
                        }
                        waitForUpOrCancellation()
                        repeat.cancel()
                        done()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = CounterproofTypography.titleCard, color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
    }
}

@Preview
@Composable
private fun ScalarStepperPreview() {
    CounterproofPreviewTheme {
        ScalarStepper(value = 42, lo = 0, hi = 100, label = "k", onChange = {}, onCommit = {}, modifier = Modifier.background(CounterproofColors.bgSurface).padding(16.dp))
    }
}
