package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_decrement
import dev.counterproof.app.generated.resources.builder_increment
import dev.counterproof.app.generated.resources.builder_max
import dev.counterproof.app.generated.resources.builder_min
import dev.counterproof.app.generated.resources.builder_zero
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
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
 * One large number with minus and plus, and chips for min, 0 and max (blueprint Section 7.2). Holding minus or plus
 * repeats with acceleration; a horizontal scrub on the number moves it; tapping the number opens the [NumericKeypad].
 * [onChange] fires on every step, [onCommit] when the gesture ends.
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RepeatButton("−", stringResource(Res.string.builder_decrement, label), enabled = !readOnly && value > lo, onStep = { stepClamped(it, -1, lo, hi) }, current = { current }, onChange = { set(it) }, onDone = { commit() })
            Box(
                Modifier
                    .widthIn(min = 120.dp)
                    .heightIn(min = BenchTokens.MinTouch)
                    .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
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
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(value.toString(), style = MonoType.value.copy(fontSize = 32.sp, lineHeight = 36.sp), maxLines = 1)
            }
            RepeatButton("+", stringResource(Res.string.builder_increment, label), enabled = !readOnly && value < hi, onStep = { stepClamped(it, 1, lo, hi) }, current = { current }, onChange = { set(it) }, onDone = { commit() })
        }
        if (!readOnly) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Res.string.builder_min to lo, Res.string.builder_zero to 0L.coerceIn(lo, hi), Res.string.builder_max to hi).forEach { (res, v) ->
                    AssistChip(
                        onClick = {
                            set(v)
                            commit()
                        },
                        label = { Text(stringResource(res), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.SurfaceRaised),
                    )
                }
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

/** A round button that steps once on press, then repeats with acceleration while held; [onDone] on release. */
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
            .size(BenchTokens.MinTouch)
            .background(if (enabled) BenchTokens.SurfaceRaised else BenchTokens.Surface, CircleShape)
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
        Text(glyph, style = MonoType.value.copy(fontSize = 22.sp), color = if (enabled) BenchTokens.TextPrimary else BenchTokens.TextMuted)
    }
}

@Preview
@Composable
private fun ScalarStepperPreview() {
    AppTheme(isDarkMode = true) {
        ScalarStepper(value = 3, lo = 1, hi = 64, label = "k", onChange = {}, onCommit = {}, modifier = Modifier.background(BenchTokens.Surface).padding(16.dp))
    }
}
