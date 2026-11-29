package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_add
import dev.counterproof.app.generated.resources.builder_add_short
import dev.counterproof.app.generated.resources.builder_bars_state
import dev.counterproof.app.generated.resources.builder_delete
import dev.counterproof.app.generated.resources.builder_delete_element
import dev.counterproof.app.generated.resources.builder_description
import dev.counterproof.app.generated.resources.builder_duplicate
import dev.counterproof.app.generated.resources.builder_exact
import dev.counterproof.app.generated.resources.builder_max
import dev.counterproof.app.generated.resources.builder_min
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sign

/**
 * Maps element values to a vertical fraction (0 at [lo], 1 at [hi]) and back (blueprint Section 7.2). Linear when the
 * range spans 200 or less; otherwise a symmetric logarithm, `sign(v) * ln(1 + |v|) / ln(1 + maxAbs)`, so 3 and
 * 2,000,000,000 are both reachable by touch.
 */
class BarScale(val lo: Long, val hi: Long) {
    /**
     * Linear mode works on exact offsets from [lo] (the span is at most [LINEAR_SPAN], so `hi - lo` cannot overflow):
     * converting the values themselves to `Double` would collapse a narrow range near `Long.MIN_VALUE` to one point.
     */
    val linear: Boolean = hi >= lo && hi.toDouble() - lo.toDouble() <= LINEAR_SPAN
    private val linearSpan = if (linear) (hi - lo).coerceAtLeast(1L).toDouble() else 1.0
    private val logMax = ln(1.0 + max(abs(lo.toDouble()), abs(hi.toDouble())).coerceAtLeast(1.0))
    private val tLo = if (linear) 0.0 else t(lo.toDouble())
    private val span = if (linear) 1.0 else (t(hi.toDouble()) - tLo).coerceAtLeast(1e-9)

    private fun t(v: Double): Double = sign(v) * ln(1.0 + abs(v)) / logMax

    /** 0 at [lo], 1 at [hi]. */
    fun fraction(v: Long): Float {
        if (linear) return ((v.coerceIn(lo, hi) - lo) / linearSpan).toFloat().coerceIn(0f, 1f)
        return ((t(v.toDouble()) - tLo) / span).toFloat().coerceIn(0f, 1f)
    }

    /** The value at [fraction], rounded and clamped to `lo..hi`. */
    fun valueAt(fraction: Float): Long {
        val f = fraction.coerceIn(0f, 1f)
        // The ends are exact: exp(ln(...)) round-off would leave a full 64-bit bar thousands short of its bounds.
        if (f == 0f) return lo
        if (f == 1f) return hi
        if (linear) return (lo + (f * linearSpan).roundToLong()).coerceIn(lo, hi)
        val tv = tLo + f * span
        val v = sign(tv) * (exp(abs(tv) * logMax) - 1.0)
        return when {
            v <= lo.toDouble() -> lo
            v >= hi.toDouble() -> hi
            else -> v.roundToLong().coerceIn(lo, hi)
        }
    }

    /** The value a baseline sits at: 0 clamped into range. */
    val zero: Long get() = 0L.coerceIn(lo, hi)

    companion object {
        const val LINEAR_SPAN = 200.0
    }
}

/**
 * One bar per element around a zero baseline, the value above and the index below (blueprint Section 7.2).
 *
 * - Vertical drag edits a bar ([onChange] every frame, [onCommit] on release). Within 6 dp of a neighbour's height, of
 *   zero or of a bound the bar snaps with a haptic tick, which makes equality easy by touch.
 * - The tail slot appends a copy of the last bar (while below [maxLength]).
 * - A `×` under each bar deletes it in one tap (while above [minLength]).
 * - Long-press (right-click on desktop) opens Delete, Duplicate, Min, Max and "Edit value…".
 * - A tap on a bar's value readout or index label, or a double tap anywhere on a bar, opens the [NumericKeypad] for
 *   that element: on a wide (symlog) range a drag cannot land on an exact mid-range value like 600 by touch.
 * - The mouse wheel changes the bar under the pointer by 1 and commits once the wheel rests.
 *
 * Geometry and text layouts are built in `drawWithCache`; the draw lambda allocates nothing.
 */
@Composable
fun ArrayBarsEditor(
    values: List<Long>,
    lo: Long,
    hi: Long,
    minLength: Int,
    maxLength: Int,
    label: String,
    onChange: (List<Long>) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    highlight: Set<Int> = emptySet(),
    height: Dp = 220.dp,
) {
    val scale = remember(lo, hi) { BarScale(lo, hi) }
    val measurer = rememberTextMeasurer()
    val valueStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textSecondary)
    val markedStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.rootCause)
    val tailStyle = CounterproofTypography.uiCaption.copy(color = CounterproofColors.textMuted)
    val addText = "+ " + stringResource(Res.string.builder_add_short)
    val haptics = LocalHapticFeedback.current
    val sound = LocalStudioSound.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val currentValues by rememberUpdatedState(values)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val canAppend = !readOnly && values.size < maxLength
    val appendable by rememberUpdatedState(canAppend)
    var dragging by remember { mutableIntStateOf(-1) }
    var menuFor by remember { mutableIntStateOf(-1) }
    var keypadFor by remember { mutableIntStateOf(-1) }
    var wheelCommit by remember { mutableStateOf<Job?>(null) }
    var widthPx by remember { mutableIntStateOf(0) }

    val description = stringResource(Res.string.builder_description, label)
    val state = stringResource(Res.string.builder_bars_state, values.size, values.joinToString(", ", "[", "]"))
    val addLabel = stringResource(Res.string.builder_add)

    fun append() {
        val v = currentValues
        if (v.size >= maxLength) return
        change(v + (v.lastOrNull() ?: scale.zero))
        commit()
    }

    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width }) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .semantics {
                        contentDescription = description
                        stateDescription = state
                        if (canAppend) {
                            customActions = listOf(
                                CustomAccessibilityAction(addLabel) {
                                    append()
                                    true
                                },
                            )
                        }
                    }
                    .then(
                        if (readOnly) {
                            Modifier
                        } else {
                            Modifier
                                // Keyed on what the handler closes over (the scale, and append's maxLength).
                                .pointerInput(scale, maxLength) {
                                    val snapPx = 6.dp.toPx()
                                    val labelBandPx = LABEL_BAND.toPx()
                                    // The previous tap, for double-tap detection across gestures.
                                    var lastTapIndex = -1
                                    var lastTapUp = 0L
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val geo = BarGeometry(size.width.toFloat(), size.height.toFloat(), currentValues.size, appendable, density)
                                        val index = geo.slotAt(down.position.x)
                                        if (index < 0) return@awaitEachGesture
                                        if (index == currentValues.size) {
                                            if (waitForUpOrCancellation() != null) append()
                                            return@awaitEachGesture
                                        }
                                        if (currentEvent.buttons.isSecondaryPressed) {
                                            lastTapIndex = -1
                                            menuFor = index
                                            return@awaitEachGesture
                                        }
                                        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitDragOrRelease(down.id, down.position.y) }
                                        when (outcome) {
                                            // A long press.
                                            null -> {
                                                lastTapIndex = -1
                                                menuFor = index
                                            }

                                            // A tap: on the value or index label, or the second of a double tap, opens the keypad.
                                            false -> {
                                                val upAt = currentEvent.changes.firstOrNull { it.id == down.id }?.uptimeMillis ?: down.uptimeMillis
                                                val doubleTap = index == lastTapIndex && down.uptimeMillis - lastTapUp <= viewConfiguration.doubleTapTimeoutMillis
                                                val vs = currentValues
                                                val onLabel = index < vs.size && geo.onLabel(scale, vs[index], down.position.y, labelBandPx)
                                                if (index < vs.size && (doubleTap || onLabel)) {
                                                    lastTapIndex = -1
                                                    keypadFor = index
                                                } else {
                                                    lastTapIndex = index
                                                    lastTapUp = upAt
                                                }
                                            }

                                            // A vertical drag.
                                            true -> {
                                                lastTapIndex = -1
                                                dragging = index
                                                try {
                                                    var snapped: Long? = null
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                                        if (!c.pressed) break
                                                        c.consume()
                                                        val vs = currentValues
                                                        if (index >= vs.size) break
                                                        var v = scale.valueAt(geo.fractionAt(c.position.y))
                                                        val y = c.position.y
                                                        var snapTo: Long? = null
                                                        for (candidate in snapCandidates(vs, index, scale)) {
                                                            if (abs(geo.yOf(scale.fraction(candidate)) - y) <= snapPx) {
                                                                snapTo = candidate
                                                                break
                                                            }
                                                        }
                                                        if (snapTo != null) {
                                                            v = snapTo
                                                            if (snapped != snapTo) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                                        }
                                                        snapped = snapTo
                                                        if (vs[index] != v) {
                                                            change(vs.toMutableList().also { it[index] = v })
                                                            sound.faderDetent(v)
                                                        }
                                                    }
                                                } finally {
                                                    // Also when the gesture is cancelled (the editor turns read-only), so no
                                                    // bar stays highlighted; an uncommitted edit stays dirty for the next commit.
                                                    dragging = -1
                                                }
                                                commit()
                                            }
                                        }
                                    }
                                }
                                .pointerInput(lo, hi) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (event.type != PointerEventType.Scroll) continue
                                            val c = event.changes.firstOrNull() ?: continue
                                            val geo = BarGeometry(size.width.toFloat(), size.height.toFloat(), currentValues.size, appendable, density)
                                            val index = geo.slotAt(c.position.x)
                                            val vs = currentValues
                                            if (index !in vs.indices || c.scrollDelta.y == 0f) continue
                                            c.consume()
                                            val step = if (c.scrollDelta.y < 0f) 1L else -1L
                                            val next = (vs[index] + step).coerceIn(lo, hi)
                                            if (next != vs[index]) {
                                                change(vs.toMutableList().also { it[index] = next })
                                                sound.faderDetent(next)
                                            }
                                            wheelCommit?.cancel()
                                            wheelCommit = scope.launch {
                                                delay(WHEEL_COMMIT_DELAY_MS)
                                                commit()
                                            }
                                        }
                                    }
                                }
                        },
                    )
                    .drawWithCache {
                        val geo = BarGeometry(size.width, size.height, values.size, canAppend, this)
                        val n = values.size
                        val tops = FloatArray(n)
                        val marked = BooleanArray(n) { it in highlight } // `in` on a Set<Int> boxes; keep it out of the draw
                        // The tappable value sits under each bar (in the band below the plot); Root Cause values in violet.
                        val valueLayouts = arrayOfNulls<TextLayoutResult>(n)
                        val showLabels = geo.slot >= 18.dp.toPx()
                        for (i in 0 until n) {
                            tops[i] = geo.yOf(scale.fraction(values[i]))
                            if (showLabels) valueLayouts[i] = measurer.measure(values[i].toString(), if (marked[i]) markedStyle else valueStyle)
                        }
                        val base = geo.yOf(scale.fraction(scale.zero))
                        val radius = CornerRadius(min(8.dp.toPx(), geo.barWidth / 2f))
                        val dash = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                        val outline = Stroke(width = BuilderStyle.Ring.toPx())
                        val inset = BuilderStyle.Ring.toPx() / 2f
                        val tail = measurer.measure(addText, tailStyle)
                        val plus = measurer.measure("+", tailStyle)
                        val tailLabel = if (tail.size.width <= geo.barWidth - 4.dp.toPx()) tail else plus
                        // Fader dialect: a 5% white slot spans each bar's drag range, a 10% white zero baseline crosses
                        // them, and a pill grip sits at every value (even at 0), so each element reads as draggable.
                        val trackSize = Size(geo.barWidth, (geo.bottom - geo.top).coerceAtLeast(1f))
                        val gripW = min(geo.barWidth * 0.62f, 28.dp.toPx()).coerceAtLeast(4.dp.toPx())
                        val gripH = 6.dp.toPx()
                        val gripSize = Size(gripW, gripH)
                        val gripRadius = CornerRadius(gripH / 2f)
                        val gripTops = FloatArray(n) { (tops[it] - gripH / 2f).coerceIn(geo.top - gripH / 2f, geo.bottom - gripH / 2f) }
                        val baseY = base.coerceIn(geo.top, geo.bottom)
                        val baseStroke = 1.dp.toPx()
                        onDrawBehind {
                            for (i in 0 until n) drawRoundRect(FaderTrack, Offset(geo.barLeft(i), geo.top), trackSize, radius)
                            drawLine(FaderBaseline, Offset(0f, baseY), Offset(size.width, baseY), strokeWidth = baseStroke)
                            for (i in 0 until n) {
                                val left = geo.barLeft(i)
                                val top = minOf(tops[i], base)
                                val h = abs(tops[i] - base).coerceAtLeast(2f)
                                if (marked[i]) {
                                    drawRoundRect(BuilderStyle.RootCauseFill, Offset(left, top), Size(geo.barWidth, h), radius)
                                    drawRoundRect(BuilderStyle.RootCause, Offset(left + inset, top + inset), Size(geo.barWidth - 2 * inset, (h - 2 * inset).coerceAtLeast(1f)), radius, style = outline)
                                } else {
                                    drawRoundRect(BuilderStyle.Shape, Offset(left, top), Size(geo.barWidth, h), radius)
                                }
                                val grip = when {
                                    i == dragging -> BuilderStyle.Selected
                                    marked[i] -> BuilderStyle.RootCause
                                    else -> FaderGrip
                                }
                                drawRoundRect(grip, Offset(geo.center(i) - gripW / 2f, gripTops[i]), gripSize, gripRadius)
                                valueLayouts[i]?.let { t -> drawText(t, topLeft = Offset(geo.center(i) - t.size.width / 2f, geo.bottom + 1f)) }
                            }
                            if (geo.hasTail) {
                                val left = geo.barLeft(n)
                                drawRoundRect(BuilderStyle.Ghost, Offset(left, geo.top), Size(geo.barWidth, geo.bottom - geo.top), radius, style = dash)
                                drawText(tailLabel, topLeft = Offset(geo.center(n) - tailLabel.size.width / 2f, (geo.top + geo.bottom - tailLabel.size.height) / 2f))
                            }
                        }
                    },
            )

            if (menuFor >= 0) {
                val index = menuFor
                DropdownMenu(
                    expanded = true,
                    onDismissRequest = { menuFor = -1 },
                    offset = DpOffset(with(density) { (widthPx * index / (values.size + if (canAppend) 1 else 0).coerceAtLeast(1)).toDp() }, 0.dp),
                ) {
                    fun act(next: List<Long>) {
                        menuFor = -1
                        change(next)
                        commit()
                    }
                    if (values.size > minLength) DropdownMenuItem(text = { Text(stringResource(Res.string.builder_delete)) }, onClick = { act(values.filterIndexed { i, _ -> i != index }) })
                    if (values.size < maxLength) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_duplicate)) }, onClick = { act(values.toMutableList().also { it.add(index, values[index]) }) })
                    }
                    DropdownMenuItem(text = { Text(stringResource(Res.string.builder_min)) }, onClick = { act(values.toMutableList().also { it[index] = lo }) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.builder_max)) }, onClick = { act(values.toMutableList().also { it[index] = hi }) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.builder_exact)) }, onClick = {
                        menuFor = -1
                        keypadFor = index
                    })
                }
            }
            if (keypadFor >= 0 && keypadFor < values.size) {
                val index = keypadFor
                NumericKeypad(
                    title = "$label[$index]",
                    initial = values[index],
                    lo = lo,
                    hi = hi,
                    onDone = { v ->
                        keypadFor = -1
                        change(currentValues.toMutableList().also { if (index < it.size) it[index] = v })
                        commit()
                    },
                    onDismiss = { keypadFor = -1 },
                )
            }
        }
        if (!readOnly && values.size > minLength) {
            DeleteStrip(
                count = values.size,
                tail = canAppend,
                label = label,
                onDelete = { index ->
                    val vs = currentValues
                    if (vs.size > minLength && index in vs.indices) {
                        change(vs.filterIndexed { i, _ -> i != index })
                        commit()
                    }
                },
            )
        }
    }
}

/** One `×` per bar, centred under its slot (the tail slot, when shown, stays empty), so a delete is one tap. */
@Composable
private fun DeleteStrip(count: Int, tail: Boolean, label: String, onDelete: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(DELETE_STRIP)) {
        for (i in 0 until count) {
            val description = stringResource(Res.string.builder_delete_element, label, i)
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .widthIn(max = 40.dp)
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = description) { onDelete(i) }
                        .semantics { contentDescription = description },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(BuilderStyle.Tile), contentAlignment = Alignment.Center) {
                        DeleteCross()
                    }
                }
            }
        }
        if (tail) Spacer(Modifier.weight(1f))
    }
}

/**
 * The `×` of a round delete button, drawn as two round-capped diagonals so it sits dead-centre in its circle on every
 * platform (a `×` glyph rides the font's baseline and side bearings). Decorative: the button carries the semantics.
 */
@Composable
internal fun DeleteCross(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val color = CounterproofColors.textSecondary
    Canvas(modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        drawLine(color, Offset.Zero, Offset(this.size.width, this.size.height), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(0f, this.size.height), Offset(this.size.width, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

/** The height of the row of `×` delete buttons under the bars (kept tight under the value readouts). */
private val DELETE_STRIP = 26.dp

/** Candidate values a dragged bar snaps to: its neighbours, zero, and the bounds. */
private fun snapCandidates(values: List<Long>, index: Int, scale: BarScale): List<Long> = buildList {
    values.getOrNull(index - 1)?.let(::add)
    values.getOrNull(index + 1)?.let(::add)
    add(scale.zero)
    add(scale.lo)
    add(scale.hi)
}

/** The 5% white fader slot behind every bar. */
private val FaderTrack = Color(0x0DFFFFFF)

/** The 10% white zero baseline. */
private val FaderBaseline = Color(0x1AFFFFFF)

/** The resting grip pill (`textSecondary` #C2C1CC); the dragged bar's grip turns `buggyAccent`. */
private val FaderGrip = CounterproofColors.textSecondary

/**
 * Slot arithmetic shared by drawing and hit-testing. A slim [PLOT_TOP] band above the plot leaves room for a grip at
 * the top of its range; the value readouts sit in the [VALUE_BAND] under it.
 */
private class BarGeometry(width: Float, height: Float, val count: Int, val hasTail: Boolean, density: Density) {
    val slots = (count + if (hasTail) 1 else 0).coerceAtLeast(1)
    val slot = width / slots
    val barWidth = slot * 0.7f
    val top = with(density) { PLOT_TOP.toPx() }
    val bottom = height - with(density) { VALUE_BAND.toPx() }

    fun barLeft(i: Int): Float = i * slot + (slot - barWidth) / 2f
    fun center(i: Int): Float = i * slot + slot / 2f

    /** The slot under x: an element index, `count` for the tail, or -1. */
    fun slotAt(x: Float): Int {
        val i = (x / slot).toInt()
        return if (x < 0f || i >= slots) -1 else i
    }

    fun yOf(fraction: Float): Float = bottom - fraction * (bottom - top)
    fun fractionAt(y: Float): Float = ((bottom - y) / (bottom - top)).coerceIn(0f, 1f)

    /**
     * Whether [y] falls on a bar's index label (the row under the plot) or its value readout: [band] px above the top
     * of a bar that rises from the baseline, or below the end of one that hangs under it (where the drawing puts it).
     */
    fun onLabel(scale: BarScale, value: Long, y: Float, band: Float): Boolean {
        if (y >= bottom) return true
        val end = yOf(scale.fraction(value))
        val base = yOf(scale.fraction(scale.zero))
        return if (end <= base) y in (end - band)..(end + band / 4f) else y in (end - band / 4f)..(end + band)
    }
}

/**
 * After a down on a bar: true once the pointer moves vertically past the touch slop (a drag), false when it is
 * released first (a tap). The caller's timeout turns a still press into a long press.
 */
private suspend fun AwaitPointerEventScope.awaitDragOrRelease(id: PointerId, startY: Float): Boolean {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return false
        if (!change.pressed) return false
        if (abs(change.position.y - startY) > viewConfiguration.touchSlop) return true
    }
}

private const val WHEEL_COMMIT_DELAY_MS = 450L

/** The height of a value readout's tap target, measured from the bar's end. */
private val LABEL_BAND = 20.dp

/** Above the plot: half a grip and a little air. */
private val PLOT_TOP = 8.dp

/** Under the plot: one `codeInline` value readout (16 dp line) and a 1 dp gap. */
private val VALUE_BAND = 17.dp

/** What the bars editor adds under its canvas on a Bench stage: the `×` strip, the builder's 10 dp gap and the micro-cue. */
internal val ARRAY_BARS_CONTROLS = DELETE_STRIP + 10.dp + 16.dp

@Preview
@Composable
private fun ArrayBarsEditorPreview() {
    CounterproofPreviewTheme {
        ArrayBarsEditor(
            values = listOf(4, 8, 15, 16, 23).map { it.toLong() },
            lo = 0,
            hi = 30,
            minLength = 1,
            maxLength = 12,
            label = "a",
            onChange = {},
            onCommit = {},
            highlight = setOf(3),
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}
