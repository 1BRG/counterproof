package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_add_char
import dev.counterproof.app.generated.resources.builder_allowed
import dev.counterproof.app.generated.resources.builder_allowed_description
import dev.counterproof.app.generated.resources.builder_description
import dev.counterproof.app.generated.resources.builder_remove_char
import dev.counterproof.app.generated.resources.builder_string_state
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** The arithmetic of [StringCellsEditor], free of Compose: alphabet cycling, drag steps and the tail edits. */
internal object StringCellsMath {
    /** The alphabet a cell cycles through (`"a"` when the schema gives none). */
    fun alphabetOf(alphabet: String): String = alphabet.ifEmpty { "a" }

    /** [c]'s position in the alphabet, or 0 for a character outside it. */
    fun indexOf(alphabet: String, c: Char): Int = alphabetOf(alphabet).indexOf(c).coerceAtLeast(0)

    /** [c] moved [steps] places through the alphabet, wrapping both ways. */
    fun cycle(alphabet: String, c: Char, steps: Int): Char {
        val a = alphabetOf(alphabet)
        return a[(indexOf(a, c) + steps).mod(a.length)]
    }

    /** Whole alphabet steps a vertical drag of [dyPx] has passed, one per [stepPx]; dragging up moves forward. */
    fun stepsFor(dyPx: Float, stepPx: Float): Int = if (stepPx <= 0f) 0 else (-dyPx / stepPx).toInt()

    /** The fraction of the next step a drag of [dyPx] has covered, in `(-1, 1)` (the reel offset). */
    fun reelFor(dyPx: Float, stepPx: Float): Float = if (stepPx <= 0f) 0f else -dyPx / stepPx - stepsFor(dyPx, stepPx)

    /** [text] with character [index] replaced by [c]. */
    fun setChar(text: String, index: Int, c: Char): String = if (index !in text.indices) text else text.substring(0, index) + c + text.substring(index + 1)

    /** Appends a copy of the last character (or the first letter of the alphabet) while shorter than [maxLength]. */
    fun append(text: String, alphabet: String, maxLength: Int): String {
        if (text.length >= maxLength) return text
        val a = alphabetOf(alphabet)
        val c = text.lastOrNull()?.takeIf { it in a } ?: a[0]
        return text + c
    }

    /** Drops the last character while longer than [minLength]. */
    fun removeLast(text: String, minLength: Int): String = if (text.length <= minLength || text.isEmpty()) text else text.dropLast(1)
}

/**
 * A row of character cells (blueprint Section 7.2), each at least 48 dp, scrolling horizontally when long.
 *
 * - A vertical drag on a cell rolls it through [alphabet] like a reel (up = forward), one letter per 24 dp, with a
 *   tick per letter; [onChange] follows the drag and [onCommit] fires on release.
 * - A tap, long-press or right-click opens a quick picker of the alphabet for that cell. The mouse wheel steps it.
 * - The tail `+` and `−` chips append a copy of the last letter and remove the last one, within
 *   `minLength..maxLength`.
 * - [readOnly] and [highlight] (cell indices) serve the Slice and the reduction theatre.
 *
 * Text layouts (one per alphabet letter) are measured in `drawWithCache`; the draw lambda allocates nothing.
 */
@Composable
fun StringCellsEditor(
    value: String,
    alphabet: String,
    minLength: Int,
    maxLength: Int,
    label: String,
    onChange: (String) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    highlight: Set<Int> = emptySet(),
) {
    val letters = StringCellsMath.alphabetOf(alphabet)
    val measurer = rememberTextMeasurer()
    val glyphStyle = CounterproofTypography.codeBodyDesktop.copy(color = CounterproofColors.textPrimary, fontSize = 16.sp)
    val indexStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textMuted)
    val selectedIndexStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.buggyAccent)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    var dragging by remember { mutableIntStateOf(-1) }
    var reel by remember { mutableFloatStateOf(0f) }
    var pickerFor by remember { mutableIntStateOf(-1) }
    var wheelCommit by remember { mutableStateOf<Job?>(null) }

    val canAdd = !readOnly && value.length < maxLength
    val canRemove = !readOnly && value.length > minLength && value.isNotEmpty()
    val description = stringResource(Res.string.builder_description, label)
    val state = stringResource(Res.string.builder_string_state, value.length, "\"$value\"")
    val addLabel = stringResource(Res.string.builder_add_char)
    val removeLabel = stringResource(Res.string.builder_remove_char)

    fun append() {
        val next = StringCellsMath.append(current, letters, maxLength)
        if (next != current) {
            change(next)
            commit()
        }
    }

    fun removeLast() {
        val next = StringCellsMath.removeLast(current, minLength)
        if (next != current) {
            change(next)
            commit()
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = CELL_HEIGHT), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) {
                Spacer(
                    Modifier
                        .width(CELL_WIDTH * value.length.coerceAtLeast(1))
                        .height(CELL_HEIGHT + INDEX_BAND)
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
                                    if (canRemove) {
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
                                Modifier
                                    .pointerInput(letters) {
                                        val cellPx = CELL_WIDTH.toPx()
                                        val stepPx = STEP.toPx()
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val index = (down.position.x / cellPx).toInt()
                                            val start = current
                                            if (index !in start.indices) return@awaitEachGesture
                                            if (currentEvent.buttons.isSecondaryPressed) {
                                                pickerFor = index
                                                return@awaitEachGesture
                                            }
                                            when (withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitCellSlop(down.id, down.position) }) {
                                                null, CellPress.Tap -> pickerFor = index

                                                CellPress.Horizontal -> Unit

                                                // the scroll container takes it
                                                CellPress.Vertical -> {
                                                    dragging = index
                                                    val from = start[index]
                                                    var shown = from
                                                    try {
                                                        while (true) {
                                                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                                            if (!c.pressed) break
                                                            c.consume()
                                                            val dy = c.position.y - down.position.y
                                                            val ch = StringCellsMath.cycle(letters, from, StringCellsMath.stepsFor(dy, stepPx))
                                                            reel = StringCellsMath.reelFor(dy, stepPx)
                                                            if (ch != shown) {
                                                                shown = ch
                                                                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                                                val text = current
                                                                if (index < text.length) change(StringCellsMath.setChar(text, index, ch))
                                                            }
                                                        }
                                                    } finally {
                                                        dragging = -1
                                                        reel = 0f
                                                    }
                                                    commit()
                                                }
                                            }
                                        }
                                    }
                                    .pointerInput(letters) {
                                        val cellPx = CELL_WIDTH.toPx()
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                if (event.type != PointerEventType.Scroll) continue
                                                val c = event.changes.firstOrNull() ?: continue
                                                val index = (c.position.x / cellPx).toInt()
                                                val text = current
                                                if (index !in text.indices || c.scrollDelta.y == 0f) continue
                                                c.consume()
                                                change(StringCellsMath.setChar(text, index, StringCellsMath.cycle(letters, text[index], if (c.scrollDelta.y < 0f) 1 else -1)))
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
                            val cellPx = CELL_WIDTH.toPx()
                            val cellH = CELL_HEIGHT.toPx()
                            val inset = 2.dp.toPx()
                            val stepPx = STEP.toPx()
                            val n = value.length
                            val glyphs = Array(letters.length) { measurer.measure(letters[it].toString(), glyphStyle) }
                            val codes = IntArray(n) { StringCellsMath.indexOf(letters, value[it]) }
                            val outside = BooleanArray(n) { value[it] !in letters }
                            val stray = arrayOfNulls<TextLayoutResult>(n)
                            for (i in 0 until n) if (outside[i]) stray[i] = measurer.measure(value[i].toString(), glyphStyle)
                            val indexLabels = Array(n) { measurer.measure(it.toString(), indexStyle) }
                            val selectedLabels = Array(n) { measurer.measure(it.toString(), selectedIndexStyle) }
                            val marked = BooleanArray(n) { it in highlight }
                            val radius = CornerRadius(10.dp.toPx())
                            val ring = BuilderStyle.Ring.toPx()
                            val outline = Stroke(width = ring)
                            val empty = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                            // A tile is 44 x 48 dp: the 48 dp pitch less a 2 dp gap each side; the top keeps the full height.
                            val cellSize = Size(cellPx - 2f * inset, cellH)
                            val ringSize = Size(cellSize.width - ring, cellSize.height - ring)
                            val chosen = if (dragging >= 0) dragging else pickerFor
                            onDrawBehind {
                                if (n == 0) drawRoundRect(BuilderStyle.Ghost, Offset(inset, 0f), cellSize, radius, style = empty)
                                for (i in 0 until n) {
                                    val left = i * cellPx + inset
                                    val active = i == dragging
                                    drawRoundRect(
                                        when {
                                            marked[i] -> BuilderStyle.RootCauseFill
                                            active -> BuilderStyle.Shape
                                            else -> BuilderStyle.Tile
                                        },
                                        Offset(left, 0f),
                                        cellSize,
                                        radius,
                                    )
                                    val ringColor = when {
                                        marked[i] -> BuilderStyle.RootCause
                                        i == chosen -> BuilderStyle.Selected
                                        else -> null
                                    }
                                    if (ringColor != null) drawRoundRect(ringColor, Offset(left + ring / 2f, ring / 2f), ringSize, radius, style = outline)
                                    val cx = i * cellPx + cellPx / 2f
                                    val cy = cellH / 2f
                                    val glyph = stray[i] ?: glyphs[codes[i]]
                                    if (active && reel != 0f) {
                                        val shift = -reel * stepPx
                                        val neighbour = glyphs[(codes[i] + if (reel > 0f) 1 else -1).mod(glyphs.size)]
                                        val toward = if (reel > 0f) stepPx else -stepPx
                                        clipRect(left, inset, left + cellSize.width, inset + cellSize.height) {
                                            drawText(glyph, topLeft = Offset(cx - glyph.size.width / 2f, cy - glyph.size.height / 2f + shift))
                                            drawText(neighbour, topLeft = Offset(cx - neighbour.size.width / 2f, cy - neighbour.size.height / 2f + shift + toward), alpha = abs(reel))
                                        }
                                    } else {
                                        drawText(glyph, topLeft = Offset(cx - glyph.size.width / 2f, cy - glyph.size.height / 2f))
                                    }
                                    val t = if (i == chosen) selectedLabels[i] else indexLabels[i]
                                    drawText(t, topLeft = Offset(cx - t.size.width / 2f, cellH + 2.dp.toPx()))
                                }
                            }
                        },
                )
                if (pickerFor >= 0 && pickerFor < value.length) {
                    val index = pickerFor
                    DropdownMenu(expanded = true, onDismissRequest = { pickerFor = -1 }, offset = DpOffset(CELL_WIDTH * index, 0.dp)) {
                        for (c in letters) {
                            DropdownMenuItem(
                                text = { Text(c.toString(), style = CounterproofTypography.codeBodyDesktop, color = if (c == value[index]) CounterproofColors.buggyAccent else CounterproofColors.textPrimary) },
                                onClick = {
                                    pickerFor = -1
                                    val text = current
                                    if (index < text.length && text[index] != c) {
                                        change(StringCellsMath.setChar(text, index, c))
                                        commit()
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (!readOnly) {
                // The dashed `+` ghost tile appends a copy of the last letter; the round `−` removes the last one.
                Box(
                    Modifier
                        .size(CELL_WIDTH - 4.dp, CELL_HEIGHT)
                        .clip(RoundedCornerShape(10.dp))
                        .ghostSlot(10.dp)
                        .clickable(enabled = canAdd, role = Role.Button) { append() }
                        .semantics { contentDescription = addLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+", style = CounterproofTypography.titleCard, color = if (canAdd) CounterproofColors.textSecondary else CounterproofColors.textMuted)
                }
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(CounterproofColors.bgElevated)
                        .clickable(enabled = canRemove, role = Role.Button) { removeLast() }
                        .semantics { contentDescription = removeLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("−", style = CounterproofTypography.uiLabel, color = if (canRemove) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
                }
            }
        }
        if (letters.isNotEmpty()) AllowedLetters(letters)
    }
}

/**
 * `Allowed:` and the alphabet as quiet borderless pills. Its semantics are one plain description, so the letters never
 * compete with the picker's items for a text lookup.
 */
@Composable
private fun AllowedLetters(letters: String) {
    val label = stringResource(Res.string.builder_allowed)
    val description = stringResource(Res.string.builder_allowed_description, letters)
    Row(
        Modifier.clearAndSetSemantics { contentDescription = description }.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        for (c in letters) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(CounterproofColors.bgElevated), contentAlignment = Alignment.Center) {
                Text(c.toString(), style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary)
            }
        }
    }
}

/** How a press on a cell ended its slop phase. */
private enum class CellPress { Tap, Vertical, Horizontal }

/**
 * After a down on a cell: a tap, a vertical reel drag or a horizontal move (left to the horizontal scroller). The move
 * that starts a reel drag is consumed, so a vertically scrolling parent crossing its own slop on it does not jump.
 */
private suspend fun AwaitPointerEventScope.awaitCellSlop(id: PointerId, start: Offset): CellPress {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return CellPress.Tap
        if (!change.pressed) return CellPress.Tap
        val dx = change.position.x - start.x
        val dy = change.position.y - start.y
        if (abs(dy) > viewConfiguration.touchSlop && abs(dy) >= abs(dx)) {
            change.consume()
            return CellPress.Vertical
        }
        if (abs(dx) > viewConfiguration.touchSlop) return CellPress.Horizontal
    }
}

private val CELL_WIDTH = 48.dp
private val CELL_HEIGHT = 48.dp
private val INDEX_BAND = 18.dp
private val STEP = 24.dp
private const val WHEEL_COMMIT_DELAY_MS = 450L

@Preview
@Composable
private fun StringCellsEditorPreview() {
    CounterproofPreviewTheme {
        StringCellsEditor(
            value = "badge",
            alphabet = "abcdefgh",
            minLength = 0,
            maxLength = 10,
            label = "s",
            onChange = {},
            onCommit = {},
            highlight = setOf(2),
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}
