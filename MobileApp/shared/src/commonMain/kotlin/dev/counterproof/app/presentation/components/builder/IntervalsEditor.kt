package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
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
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_add_interval
import dev.counterproof.app.generated.resources.builder_delete
import dev.counterproof.app.generated.resources.builder_delete_interval
import dev.counterproof.app.generated.resources.builder_description
import dev.counterproof.app.generated.resources.builder_duplicate
import dev.counterproof.app.generated.resources.builder_edit_end
import dev.counterproof.app.generated.resources.builder_edit_start
import dev.counterproof.app.generated.resources.builder_interval_short
import dev.counterproof.app.generated.resources.builder_intervals_state
import dev.counterproof.app.generated.resources.builder_remove_interval
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Which part of an interval a press holds. [Point] (a zero-width interval) resolves to an end by the drag direction. */
internal enum class IntervalGrab { Start, End, Body, Point }

/**
 * The arithmetic of [IntervalsEditor], free of Compose so it is unit-tested: the number line, hit-testing, snapping,
 * clamping and the three drags. Every result keeps `lo <= start <= end <= hi`.
 */
internal object IntervalMath {
    /** The x of [v] on a number line drawn from [left] to [right] for `lo..hi` (the middle when the range is one value). */
    fun xOf(v: Int, lo: Int, hi: Int, left: Float, right: Float): Float {
        if (hi <= lo) return (left + right) / 2f
        return left + ((v.toLong() - lo).toFloat() / (hi.toLong() - lo).toFloat()) * (right - left)
    }

    /** The value under [x], rounded and clamped to `lo..hi`. */
    fun valueAt(x: Float, lo: Int, hi: Int, left: Float, right: Float): Int {
        if (hi <= lo || right <= left) return lo
        val f = ((x - left) / (right - left)).coerceIn(0f, 1f)
        return (lo + (f.toDouble() * (hi.toLong() - lo)).roundToLong()).coerceIn(lo.toLong(), hi.toLong()).toInt()
    }

    /** The value change of a horizontal drag of [dxPx] on a line [widthPx] wide, rounded. */
    fun deltaFor(dxPx: Float, lo: Int, hi: Int, widthPx: Float): Long = if (widthPx <= 0f || hi <= lo) 0L else (dxPx.toDouble() / widthPx * (hi.toLong() - lo)).roundToLong()

    /** The row under [y] (rows of [rowPx] start below an axis [axisPx] high); -1 on the axis. */
    fun rowAt(y: Float, axisPx: Float, rowPx: Float): Int = if (y < axisPx || rowPx <= 0f) -1 else ((y - axisPx) / rowPx).toInt()

    /**
     * What a press at [x] holds on an interval drawn from [xs] to [xe]: within [handlePx] of an end, that end; between
     * them, the body; null when outside. A bar narrower than three handles gives each end its outer quarter (and
     * everything beyond it) and the body its middle half.
     */
    fun grabAt(x: Float, xs: Float, xe: Float, handlePx: Float): IntervalGrab? {
        if (x < xs - handlePx || x > xe + handlePx) return null
        val width = xe - xs
        if (width < 1f) return IntervalGrab.Point
        if (width < 3f * handlePx) {
            return when {
                x <= xs + width / 4f -> IntervalGrab.Start
                x >= xe - width / 4f -> IntervalGrab.End
                else -> IntervalGrab.Body
            }
        }
        return when {
            x - xs <= handlePx -> IntervalGrab.Start
            xe - x <= handlePx -> IntervalGrab.End
            else -> IntervalGrab.Body
        }
    }

    /** What a dragged end of interval [index] snaps to: the other intervals' starts and ends, then 0 and the bounds (distinct). */
    fun snapTargets(items: List<IntervalV>, index: Int, lo: Int, hi: Int): List<Int> {
        val out = ArrayList<Int>()
        for ((i, iv) in items.withIndex()) {
            if (i == index) continue
            if (iv.start !in out) out += iv.start
            if (iv.end !in out) out += iv.end
        }
        for (v in intArrayOf(0.coerceIn(lo, hi), lo, hi)) if (v !in out) out += v
        return out
    }

    /** The target closest to [x] within [snapPx] (ties: the first listed), or null. */
    fun snap(x: Float, targets: List<Int>, snapPx: Float, xOf: (Int) -> Float): Int? {
        var best: Int? = null
        var bestDistance = Float.MAX_VALUE
        for (t in targets) {
            val d = abs(xOf(t) - x)
            if (d <= snapPx && d < bestDistance) {
                best = t
                bestDistance = d
            }
        }
        return best
    }

    /** Moves the start to [v], clamped to `lo..end`. */
    fun dragStart(iv: IntervalV, v: Int, lo: Int): IntervalV = IntervalV(v.coerceIn(lo, iv.end), iv.end)

    /** Moves the end to [v], clamped to `start..hi`. */
    fun dragEnd(iv: IntervalV, v: Int, hi: Int): IntervalV = IntervalV(iv.start, v.coerceIn(iv.start, hi))

    /** Shifts both ends by [delta], clamped so the interval keeps its width inside `lo..hi`. */
    fun translate(iv: IntervalV, delta: Long, lo: Int, hi: Int): IntervalV {
        val d = delta.coerceIn(lo.toLong() - iv.start, hi.toLong() - iv.end)
        return IntervalV((iv.start + d).toInt(), (iv.end + d).toInt())
    }

    /**
     * A translated interval with whichever end lies closer to a target (within [snapPx]) moved onto it; returns the
     * interval and the target it snapped to, or itself and null.
     */
    fun snapBody(iv: IntervalV, targets: List<Int>, snapPx: Float, lo: Int, hi: Int, xOf: (Int) -> Float): Pair<IntervalV, Int?> {
        val s = snap(xOf(iv.start), targets, snapPx, xOf)
        val e = snap(xOf(iv.end), targets, snapPx, xOf)
        val ds = s?.let { abs(xOf(it) - xOf(iv.start)) } ?: Float.MAX_VALUE
        val de = e?.let { abs(xOf(it) - xOf(iv.end)) } ?: Float.MAX_VALUE
        return when {
            s != null && ds <= de -> translate(iv, s.toLong() - iv.start, lo, hi).let { if (it.start == s) it to s else it to null }
            e != null -> translate(iv, e.toLong() - iv.end, lo, hi).let { if (it.end == e) it to e else it to null }
            else -> iv to null
        }
    }

    /** The keypad's new start: clamped to `lo..hi`; the end follows when the start passes it. */
    fun withStart(iv: IntervalV, v: Long, lo: Int, hi: Int): IntervalV {
        val s = v.coerceIn(lo.toLong(), hi.toLong()).toInt()
        return IntervalV(s, max(iv.end, s))
    }

    /** The keypad's new end: clamped to `lo..hi`; the start follows when the end passes it. */
    fun withEnd(iv: IntervalV, v: Long, lo: Int, hi: Int): IntervalV {
        val e = v.coerceIn(lo.toLong(), hi.toLong()).toInt()
        return IntervalV(min(iv.start, e), e)
    }

    /** The interval Add appends: starting where the last one ends (so it touches it), a tenth of the range wide. */
    fun next(items: List<IntervalV>, lo: Int, hi: Int): IntervalV {
        val start = (items.lastOrNull()?.end ?: 0).coerceIn(lo, hi)
        val width = max(1L, (hi.toLong() - lo) / 10)
        return IntervalV(start, min(hi.toLong(), start + width).toInt())
    }

    /** `[0, 1], [1, 2]` */
    fun text(items: List<IntervalV>): String = items.joinToString(", ") { label(it) }

    /** One interval's label, `[0, 1]`. */
    fun label(iv: IntervalV): String = "[${iv.start}, ${iv.end}]"

    /** The label's prefix up to its end value, `[0, ` : a tap left of its width edits the start. */
    fun labelPrefix(iv: IntervalV): String = "[${iv.start}, "

    /**
     * Where a label [width] wide starts, never over a handle: just after the end handle at [xe] when it fits before
     * [limit]; else just before the start handle at [xs] when it fits after 0; else centred inside the bar, kept [inner]
     * clear of both handles (a full-width `[0, 100]`). A bar too short for even that centres it on the bar, in bounds.
     * [gap] is the handle radius plus its margin; [inner] defaults to it. The tap target is computed from the same left.
     */
    fun labelLeft(xs: Float, xe: Float, width: Float, gap: Float, limit: Float, inner: Float = gap): Float {
        val after = xe + gap
        if (after + width <= limit) return after
        val before = xs - gap - width
        if (before >= 0f) return before
        val centred = (xs + xe - width) / 2f
        val minLeft = xs + inner
        val maxLeft = xe - inner - width
        return if (minLeft <= maxLeft) centred.coerceIn(minLeft, maxLeft) else centred.coerceAtMost(limit - width).coerceAtLeast(0f)
    }

    /**
     * Which end a tap at [x] on a label drawn from [left], [width] wide, edits: true for the start (left of the
     * [prefix] width), false for the end, null when the tap misses the label (with [slop] to spare on either side).
     */
    fun labelEndAt(x: Float, left: Float, width: Float, prefix: Float, slop: Float): Boolean? = when {
        x < left - slop || x > left + width + slop -> null
        else -> x < left + prefix
    }
}

/**
 * A number line with one bar per interval, each on its own 40 dp row (blueprint Section 7.2).
 *
 * - Drag an end handle to resize it, the body to move it (`start <= end` and `lo..hi` always hold). A dragged end
 *   snaps, within 6 dp and with a haptic tick and a dashed guide, to the other intervals' starts and ends, to 0 and to
 *   the bounds, which is how touching intervals are made.
 * - Tap the dashed `+ Interval` row under the bars to append an interval that touches the last one.
 * - Tap a bar's `[start, end]` label to type an exact value ([NumericKeypad]): its left number edits the start, its
 *   right number the end. Each row has a `×` (while above [minCount]) that deletes that interval in one tap.
 * - A press on an end handle claims the drag at once, in any direction, so the first drag always moves it.
 * - Long-press (right-click on desktop) a bar for Edit start…, Edit end…, Duplicate and Delete.
 * - [readOnly] for the Slice and the reduction theatre; [highlight] outlines intervals by index.
 *
 * Geometry and text layouts are built in `drawWithCache`; the draw lambda allocates nothing.
 */
@Composable
fun IntervalsEditor(
    items: List<IntervalV>,
    lo: Int,
    hi: Int,
    minCount: Int,
    maxCount: Int,
    label: String,
    onChange: (List<IntervalV>) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    highlight: Set<Int> = emptySet(),
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textPrimary)
    val axisStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textMuted)
    val ghostStyle = CounterproofTypography.uiCaption.copy(color = CounterproofColors.textMuted)
    val ghostText = "+ " + stringResource(Res.string.builder_interval_short)
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    val currentItems by rememberUpdatedState(items)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val canAdd = !readOnly && items.size < maxCount
    val addable by rememberUpdatedState(canAdd)
    var dragging by remember { mutableIntStateOf(-1) }
    var snapGuide by remember { mutableFloatStateOf(-1f) }
    var menuFor by remember { mutableIntStateOf(-1) }
    var keypadFor by remember { mutableIntStateOf(-1) }
    var keypadStart by remember { mutableStateOf(true) }
    var widthPx by remember { mutableIntStateOf(0) }

    val description = stringResource(Res.string.builder_description, label)
    val state = stringResource(Res.string.builder_intervals_state, items.size, IntervalMath.text(items))
    val addLabel = stringResource(Res.string.builder_add_interval)
    val removeLabel = stringResource(Res.string.builder_remove_interval)
    val gutter = if (readOnly) 0.dp else DELETE_GUTTER

    fun append() {
        val v = currentItems
        if (v.size >= maxCount) return
        change(v + IntervalMath.next(v, lo, hi))
        commit()
    }

    fun deleteAt(index: Int) {
        val v = currentItems
        if (v.size <= minCount || index !in v.indices) return
        change(v.filterIndexed { i, _ -> i != index })
        commit()
    }

    fun removeLast() {
        val v = currentItems
        if (v.size <= minCount || v.isEmpty()) return
        change(v.dropLast(1))
        commit()
    }

    val rows = items.size + if (canAdd) 1 else 0
    val height = AXIS + ROW * rows.coerceAtLeast(1)

    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width }) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .semantics {
                        contentDescription = description
                        stateDescription = state
                        if (!readOnly) {
                            customActions = buildList {
                                if (canAdd) {
                                    add(
                                        CustomAccessibilityAction(addLabel) {
                                            append()
                                            true
                                        },
                                    )
                                }
                                if (items.size > minCount && items.isNotEmpty()) {
                                    add(
                                        CustomAccessibilityAction(removeLabel) {
                                            removeLast()
                                            true
                                        },
                                    )
                                }
                            }
                        }
                    }
                    .then(
                        if (readOnly) {
                            Modifier
                        } else {
                            Modifier.pointerInput(lo, hi, minCount, maxCount, gutter) {
                                val handlePx = HANDLE.toPx()
                                val snapPx = SNAP.toPx()
                                val rowPx = ROW.toPx()
                                val axisPx = AXIS.toPx()
                                val padPx = PAD.toPx()
                                val gutterPx = gutter.toPx()
                                val labelGap = LABEL_GAP.toPx()
                                val labelInner = LABEL_INNER.toPx()
                                val labelSlop = 6.dp.toPx()
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val left = padPx
                                    val right = size.width - padPx - gutterPx
                                    val xOf = { v: Int -> IntervalMath.xOf(v, lo, hi, left, right) }
                                    val snapshot = currentItems
                                    val row = IntervalMath.rowAt(down.position.y, axisPx, rowPx)
                                    if (row < 0 || row > snapshot.size || (row == snapshot.size && !addable)) return@awaitEachGesture
                                    if (currentEvent.buttons.isSecondaryPressed) {
                                        if (row < snapshot.size) menuFor = row
                                        return@awaitEachGesture
                                    }
                                    // An end handle under the press takes the drag whichever way it starts.
                                    val grabbed = snapshot.getOrNull(row)?.let { IntervalMath.grabAt(down.position.x, xOf(it.start), xOf(it.end), handlePx) }
                                    val onHandle = grabbed != null && grabbed != IntervalGrab.Body
                                    val press = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitSlopOrRelease(down.id, down.position, claimAny = onHandle) }
                                    when (press) {
                                        // A long press.
                                        null -> if (row < snapshot.size) menuFor = row

                                        Press.Vertical -> Unit

                                        // A tap: on the add row it appends; on a bar's label it opens the keypad for that end.
                                        Press.Tap -> {
                                            if (row == snapshot.size) {
                                                append()
                                                return@awaitEachGesture
                                            }
                                            val iv = snapshot[row]
                                            val label = measurer.measure(IntervalMath.label(iv), labelStyle)
                                            val width = label.size.width.toFloat()
                                            val labelLeft = IntervalMath.labelLeft(xOf(iv.start), xOf(iv.end), width, labelGap, size.width - gutterPx, labelInner)
                                            val prefix = measurer.measure(IntervalMath.labelPrefix(iv), labelStyle).size.width.toFloat()
                                            val start = IntervalMath.labelEndAt(down.position.x, labelLeft, width, prefix, labelSlop)
                                            if (start != null) {
                                                keypadStart = start
                                                keypadFor = row
                                            }
                                        }

                                        // A drag: horizontal on a bar edits it (any direction from an end handle).
                                        is Press.Drag -> {
                                            val origin = snapshot.getOrNull(row) ?: return@awaitEachGesture
                                            val hit = grabbed ?: return@awaitEachGesture
                                            val grab = if (hit == IntervalGrab.Point) (if (press.dx >= 0f) IntervalGrab.End else IntervalGrab.Start) else hit
                                            dragging = row
                                            try {
                                                var snapped: Int? = null
                                                while (true) {
                                                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                                    if (!c.pressed) break
                                                    c.consume()
                                                    val cur = currentItems
                                                    if (row >= cur.size) break
                                                    val targets = IntervalMath.snapTargets(cur, row, lo, hi)
                                                    val x = c.position.x
                                                    var target: Int? = null
                                                    val next = when (grab) {
                                                        IntervalGrab.Start, IntervalGrab.Point -> {
                                                            target = IntervalMath.snap(x, targets, snapPx, xOf)
                                                            IntervalMath.dragStart(cur[row], target ?: IntervalMath.valueAt(x, lo, hi, left, right), lo)
                                                        }

                                                        IntervalGrab.End -> {
                                                            target = IntervalMath.snap(x, targets, snapPx, xOf)
                                                            IntervalMath.dragEnd(cur[row], target ?: IntervalMath.valueAt(x, lo, hi, left, right), hi)
                                                        }

                                                        IntervalGrab.Body -> {
                                                            val moved = IntervalMath.translate(origin, IntervalMath.deltaFor(x - down.position.x, lo, hi, right - left), lo, hi)
                                                            val (s, t) = IntervalMath.snapBody(moved, targets, snapPx, lo, hi, xOf)
                                                            target = t
                                                            s
                                                        }
                                                    }
                                                    if (target != null && target != snapped) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                                    snapped = target
                                                    snapGuide = target?.let(xOf) ?: -1f
                                                    if (next != cur[row]) change(cur.toMutableList().also { it[row] = next })
                                                }
                                            } finally {
                                                dragging = -1
                                                snapGuide = -1f
                                            }
                                            commit()
                                        }
                                    }
                                }
                            }
                        },
                    )
                    .drawWithCache {
                        val pad = PAD.toPx()
                        val limit = size.width - gutter.toPx()
                        val left = pad
                        val right = limit - pad
                        val axisY = AXIS.toPx() - 10.dp.toPx()
                        val rowPx = ROW.toPx()
                        val barH = 18.dp.toPx()
                        val handleR = 6.dp.toPx()
                        val n = items.size
                        val xs = FloatArray(n) { IntervalMath.xOf(items[it].start, lo, hi, left, right) }
                        val xe = FloatArray(n) { IntervalMath.xOf(items[it].end, lo, hi, left, right) }
                        val marked = BooleanArray(n) { it in highlight }
                        val labels = arrayOfNulls<TextLayoutResult>(n)
                        val labelX = FloatArray(n)
                        val labelGap = LABEL_GAP.toPx()
                        val labelInner = LABEL_INNER.toPx()
                        for (i in 0 until n) {
                            val t = measurer.measure(IntervalMath.label(items[i]), labelStyle)
                            labels[i] = t
                            labelX[i] = IntervalMath.labelLeft(xs[i], xe[i], t.size.width.toFloat(), labelGap, limit, labelInner)
                        }
                        val zero = 0.coerceIn(lo, hi)
                        val tickValues = listOf(lo, zero, hi).distinct()
                        val ticks = FloatArray(tickValues.size) { IntervalMath.xOf(tickValues[it], lo, hi, left, right) }
                        val tickLabels = Array(tickValues.size) { measurer.measure(tickValues[it].toString(), axisStyle) }
                        val radius = CornerRadius(barH / 2f)
                        val ghostRadius = CornerRadius(10.dp.toPx())
                        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                        val ring = BuilderStyle.Ring.toPx()
                        val outline = Stroke(width = ring)
                        val dashed = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                        val tickH = 4.dp.toPx()
                        val axisPx = AXIS.toPx()
                        val guideWidth = 1.dp.toPx()
                        val addRowTop = axisPx + rowPx * n
                        val addInset = 5.dp.toPx()
                        val plus = if (canAdd) measurer.measure(ghostText, ghostStyle) else null
                        onDrawBehind {
                            drawLine(CounterproofColors.textMuted, Offset(left, axisY), Offset(right, axisY))
                            for (k in ticks.indices) {
                                val x = ticks[k]
                                drawLine(CounterproofColors.textMuted, Offset(x, axisY - tickH), Offset(x, axisY + tickH))
                                drawLine(CounterproofColors.chartGrid, Offset(x, axisY + tickH), Offset(x, size.height))
                                val t = tickLabels[k]
                                // coerceAtMost then coerceAtLeast: a pane narrower than the label must not make an empty range.
                                drawText(t, topLeft = Offset((x - t.size.width / 2f).coerceAtMost(limit - t.size.width).coerceAtLeast(0f), axisY - t.size.height - 2f))
                            }
                            for (i in 0 until n) {
                                val cy = axisPx + rowPx * i + rowPx / 2f
                                val w = (xe[i] - xs[i]).coerceAtLeast(2f)
                                drawRoundRect(if (marked[i]) BuilderStyle.RootCauseFill else BuilderStyle.Shape, Offset(xs[i], cy - barH / 2f), Size(w, barH), radius)
                                if (marked[i]) {
                                    drawRoundRect(
                                        BuilderStyle.RootCause,
                                        Offset(xs[i] + ring / 2f, cy - barH / 2f + ring / 2f),
                                        Size((w - ring).coerceAtLeast(1f), barH - ring),
                                        radius,
                                        style = outline,
                                    )
                                } else if (i == dragging) {
                                    drawRoundRect(BuilderStyle.Selected, Offset(xs[i] - ring, cy - barH / 2f - ring), Size(w + 2 * ring, barH + 2 * ring), radius, style = outline)
                                }
                                drawCircle(CounterproofColors.textPrimary, handleR, Offset(xs[i], cy))
                                drawCircle(CounterproofColors.textPrimary, handleR, Offset(xe[i], cy))
                                labels[i]?.let { t -> drawText(t, topLeft = Offset(labelX[i], cy - t.size.height / 2f)) }
                            }
                            if (plus != null) {
                                drawRoundRect(BuilderStyle.Ghost, Offset(left, addRowTop + addInset), Size(right - left, rowPx - 2f * addInset), ghostRadius, style = dashed)
                                drawText(plus, topLeft = Offset((left + right - plus.size.width) / 2f, addRowTop + (rowPx - plus.size.height) / 2f))
                            }
                            val guide = snapGuide
                            if (guide >= 0f) drawLine(BuilderStyle.Selected, Offset(guide, axisY), Offset(guide, size.height), strokeWidth = guideWidth, pathEffect = dash)
                        }
                    },
            )

            // One `×` per row in the right gutter: delete that interval in one tap (while above minCount).
            if (!readOnly && items.size > minCount) {
                items.indices.forEach { i ->
                    val deleteLabel = stringResource(Res.string.builder_delete_interval, i)
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(y = AXIS + ROW * i)
                            .size(DELETE_GUTTER, ROW)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = deleteLabel) { deleteAt(i) }
                            .semantics { contentDescription = deleteLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(BuilderStyle.Tile), contentAlignment = Alignment.Center) {
                            Text("\u00d7", style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
                        }
                    }
                }
            }

            if (menuFor >= 0 && menuFor < items.size) {
                val index = menuFor
                val anchorX = with(density) { IntervalMath.xOf(items[index].start, lo, hi, PAD.toPx(), widthPx - PAD.toPx() - gutter.toPx()).toDp() }
                DropdownMenu(expanded = true, onDismissRequest = { menuFor = -1 }, offset = DpOffset(anchorX, 0.dp)) {
                    fun act(next: List<IntervalV>) {
                        menuFor = -1
                        change(next)
                        commit()
                    }
                    DropdownMenuItem(text = { Text(stringResource(Res.string.builder_edit_start)) }, onClick = {
                        menuFor = -1
                        keypadStart = true
                        keypadFor = index
                    })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.builder_edit_end)) }, onClick = {
                        menuFor = -1
                        keypadStart = false
                        keypadFor = index
                    })
                    if (items.size < maxCount) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_duplicate)) }, onClick = { act(items.toMutableList().also { it.add(index + 1, items[index]) }) })
                    }
                    if (items.size > minCount) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_delete)) }, onClick = { act(items.filterIndexed { i, _ -> i != index }) })
                    }
                }
            }
            if (keypadFor >= 0 && keypadFor < items.size) {
                val index = keypadFor
                val start = keypadStart
                val iv = items[index]
                NumericKeypad(
                    title = "$label[$index].${if (start) "start" else "end"}",
                    initial = (if (start) iv.start else iv.end).toLong(),
                    lo = lo.toLong(),
                    hi = hi.toLong(),
                    onDone = { v ->
                        keypadFor = -1
                        val cur = currentItems
                        if (index < cur.size) {
                            val next = if (start) IntervalMath.withStart(cur[index], v, lo, hi) else IntervalMath.withEnd(cur[index], v, lo, hi)
                            change(cur.toMutableList().also { it[index] = next })
                            commit()
                        }
                    },
                    onDismiss = { keypadFor = -1 },
                )
            }
        }
    }
}

/** How a press on the editor ended its slop phase. */
private sealed interface Press {
    /** Released before moving past the touch slop. */
    data object Tap : Press

    /** Moved vertically first: left unconsumed for a scrolling parent. */
    data object Vertical : Press

    /** Moved horizontally past the slop; [dx] is the signed distance (its sign picks a point interval's end). */
    data class Drag(val dx: Float) : Press
}

/**
 * After a down: a tap, a vertical move or a horizontal drag. The caller's timeout turns a still press into a long press.
 * The move that starts a horizontal drag is consumed, so a parent scroller crossing its own slop on it stays still.
 * With [claimAny] (the press is on an end handle) every move is consumed and any move past the slop is a drag, so a
 * slightly diagonal first drag still moves the handle instead of scrolling the page.
 */
private suspend fun AwaitPointerEventScope.awaitSlopOrRelease(id: PointerId, start: Offset, claimAny: Boolean = false): Press {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return Press.Tap
        if (!change.pressed) return Press.Tap
        val dx = change.position.x - start.x
        val dy = change.position.y - start.y
        if (claimAny) {
            change.consume()
            if (abs(dx) > viewConfiguration.touchSlop || abs(dy) > viewConfiguration.touchSlop) return Press.Drag(dx)
            continue
        }
        if (abs(dx) > viewConfiguration.touchSlop && abs(dx) >= abs(dy)) {
            change.consume()
            return Press.Drag(dx)
        }
        if (abs(dy) > viewConfiguration.touchSlop) return Press.Vertical
    }
}

private val AXIS = 32.dp
private val ROW = 40.dp
private val PAD = 16.dp
private val HANDLE = 16.dp
private val SNAP = 6.dp

/** The right-hand column of `×` delete buttons (outside the number line). */
private val DELETE_GUTTER = 40.dp

/** From a handle's centre to its label: the handle radius and a margin. */
private val LABEL_GAP = 10.dp

/**
 * A label centred inside its bar keeps this clear of both handle centres: past [HANDLE]'s grab zone, so a drag that
 * starts on the label moves the bar rather than an end.
 */
private val LABEL_INNER = 20.dp

@Preview
@Composable
private fun IntervalsEditorPreview() {
    CounterproofPreviewTheme {
        IntervalsEditor(
            items = listOf(IntervalV(0, 30), IntervalV(30, 55), IntervalV(-40, 10)),
            lo = -100,
            hi = 100,
            minCount = 0,
            maxCount = 8,
            label = "intervals",
            onChange = {},
            onCommit = {},
            highlight = setOf(1),
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}
