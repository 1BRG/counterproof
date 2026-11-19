package dev.counterproof.app.presentation.components.rulings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.ruling_both
import dev.counterproof.app.generated.resources.ruling_class_header
import dev.counterproof.app.generated.resources.ruling_expected_label
import dev.counterproof.app.generated.resources.ruling_keep_block
import dev.counterproof.app.generated.resources.ruling_majority
import dev.counterproof.app.generated.resources.ruling_neither
import dev.counterproof.app.generated.resources.ruling_neither_expected
import dev.counterproof.app.generated.resources.ruling_neither_submit
import dev.counterproof.app.generated.resources.ruling_suggested
import dev.counterproof.app.generated.resources.ruling_swipe_hint
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** Test tag of the draggable ruling card. */
const val RULING_CARD_TAG = "ruling_card"

/** Swipe thresholds (blueprint Section 7.2). */
object RulingSwipe {
    /** A horizontal release past this share of the card's width chooses a block. */
    const val HORIZONTAL_FRACTION = 0.35f

    /** A vertical release past this share of the card's height means both acceptable (up) or neither (down). */
    const val VERTICAL_FRACTION = 0.30f

    /** A fling faster than this (dp per second) chooses a block whatever the distance. */
    const val FLING_DP_PER_SECOND = 800f

    /** Most rotation while dragging, in degrees. */
    const val MAX_ROTATION = 8f

    /** How long a decided card takes to leave. */
    const val LEAVE_MS = 200

    /** The decision a release makes, or null to spring back. [vx] is in px per second; [flingPx] the fling threshold. */
    fun decisionFor(dx: Float, dy: Float, vx: Float, width: Float, height: Float, flingPx: Float): ArbitrateDecision? {
        if (width <= 0f || height <= 0f) return null
        val horizontal = abs(dx) >= abs(dy)
        if (horizontal && (abs(dx) > HORIZONTAL_FRACTION * width || (abs(vx) > flingPx && abs(dx) > 0f && dx * vx > 0f))) {
            return if (dx < 0f) ArbitrateDecision.Block(0) else ArbitrateDecision.Block(1)
        }
        if (!horizontal && abs(dy) > VERTICAL_FRACTION * height) {
            return if (dy < 0f) ArbitrateDecision.BothAcceptable else ArbitrateDecision.Neither(null)
        }
        return null
    }
}

/**
 * The position of one ruling card: dragged with the finger, sprung back, or sent off in [RulingSwipe.LEAVE_MS] when a
 * decision is made (by swipe, button or key). One instance per card; the deck keeps it so its keys animate the same way.
 */
@Stable
class RulingSwipeState(private val scope: CoroutineScope, private val reduceMotion: Boolean) {
    val x = Animatable(0f)
    val y = Animatable(0f)
    var width = 0f
    var height = 0f
    var committed by mutableStateOf(false)
        private set

    val rotation: Float get() = if (width <= 0f) 0f else (x.value / width * RulingSwipe.MAX_ROTATION).coerceIn(-RulingSwipe.MAX_ROTATION, RulingSwipe.MAX_ROTATION)

    fun dragBy(dx: Float, dy: Float) {
        if (committed) return
        scope.launch {
            x.snapTo(x.value + dx)
            y.snapTo(y.value + dy)
        }
    }

    fun springBack() {
        scope.launch {
            if (reduceMotion) {
                x.snapTo(0f)
                y.snapTo(0f)
            } else {
                coroutineScope {
                    launch { x.animateTo(0f, spring()) }
                    launch { y.animateTo(0f, spring()) }
                }
            }
        }
    }

    /** Sends the card off in the decision's direction, then calls [onDecide] once. */
    fun commit(decision: ArbitrateDecision, onDecide: (ArbitrateDecision) -> Unit) {
        if (committed) return
        committed = true
        val w = if (width > 0f) width else 1000f
        val h = if (height > 0f) height else 1000f
        val (tx, ty) = when (decision) {
            is ArbitrateDecision.Block -> (if (decision.index == 0) -1.5f * w else 1.5f * w) to 0f
            ArbitrateDecision.BothAcceptable -> 0f to -1.5f * h
            is ArbitrateDecision.Neither -> 0f to 1.5f * h
        }
        scope.launch {
            if (reduceMotion) {
                x.snapTo(tx)
                y.snapTo(ty)
            } else {
                coroutineScope {
                    launch { x.animateTo(tx, tween(RulingSwipe.LEAVE_MS)) }
                    launch { y.animateTo(ty, tween(RulingSwipe.LEAVE_MS)) }
                }
            }
            onDecide(decision)
        }
    }
}

@Composable
fun rememberRulingSwipeState(key: Any?, reduceMotion: Boolean): RulingSwipeState {
    val scope = rememberCoroutineScope()
    return remember(key, reduceMotion) { RulingSwipeState(scope, reduceMotion) }
}

/**
 * One ruling card (blueprint Section 7.2): the class representative in a compact read-only builder, then one answer
 * block per partition block with its output, lane chips, lane count, majority tag and guard badge. The clean block is
 * preselected when guards flag the others.
 *
 * With two blocks the card follows the finger (up to 8 degrees of rotation): left / right past 35% of the width or
 * 800 dp/s choose that block, up / down past 30% of the height mean both acceptable / neither; anything less springs
 * back. With three or more blocks there is no swipe and each block is a button. Buttons for every block, Both
 * acceptable and Neither (with an optional expected output) are always present. [onTypingChanged] reports when the
 * expected-output field has focus, so the deck's keys stay out of the way.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulingCard(
    card: RulingCardUi,
    lanes: List<RulingLaneUi>,
    onDecide: (ArbitrateDecision) -> Unit,
    modifier: Modifier = Modifier,
    swipe: RulingSwipeState = rememberRulingSwipeState(card.classId, reduceMotion = false),
    enabled: Boolean = true,
    onTypingChanged: (Boolean) -> Unit = {},
) {
    val decide by rememberUpdatedState(onDecide)
    val flingPx = with(LocalDensity.current) { RulingSwipe.FLING_DP_PER_SECOND.dp.toPx() }
    val choose: (ArbitrateDecision) -> Unit = { d -> if (enabled) swipe.commit(d) { decide(it) } }
    val stateText = buildList {
        add("${card.blocks.size} blocks")
        card.preselected?.let { add("suggested block ${it + 1}") }
        if (card.swipeable) add("swipeable")
    }.joinToString(" · ")

    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged {
                swipe.width = it.width.toFloat()
                swipe.height = it.height.toFloat()
            }
            .testTag(RULING_CARD_TAG)
            .semantics {
                contentDescription = "Ruling card"
                stateDescription = stateText
            }
            .then(
                if (card.swipeable && enabled) {
                    Modifier.pointerInput(card.classId, flingPx) {
                        val tracker = VelocityTracker()
                        detectDragGestures(
                            onDragStart = { tracker.resetTracking() },
                            onDragCancel = { swipe.springBack() },
                            onDragEnd = {
                                val v = tracker.calculateVelocity()
                                val d = RulingSwipe.decisionFor(swipe.x.value, swipe.y.value, v.x, swipe.width, swipe.height, flingPx)
                                if (d == null) swipe.springBack() else choose(d)
                            },
                        ) { change, drag ->
                            tracker.addPosition(change.uptimeMillis, change.position)
                            change.consume()
                            swipe.dragBy(drag.x, drag.y)
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = swipe.x.value
                    translationY = swipe.y.value
                    rotationZ = swipe.rotation
                }
                .background(BenchTokens.SurfaceRaised, RoundedCornerShape(14.dp))
                .border(1.dp, BenchTokens.Grid, RoundedCornerShape(14.dp))
                .padding(12.dp)
                .then(if (card.swipeable) Modifier else Modifier.verticalScroll(rememberScrollState())),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MonoText(stringResource(Res.string.ruling_class_header, card.classId, card.hits), style = MonoType.caption, maxLines = 1)
            Representative(card)
            if (card.swipeable) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    card.blocks.forEach { b -> AnswerBlock(b, lanes, card.preselected == b.index, onClick = { choose(ArbitrateDecision.Block(b.index)) }, enabled) }
                }
                MonoText(stringResource(Res.string.ruling_swipe_hint), style = MonoType.caption, maxLines = 2)
            } else {
                card.blocks.forEach { b ->
                    Row(Modifier.fillMaxWidth()) { AnswerBlock(b, lanes, card.preselected == b.index, onClick = { choose(ArbitrateDecision.Block(b.index)) }, enabled) }
                }
            }
            DecisionButtons(card, enabled, choose, onTypingChanged)
        }
    }
}

@Composable
private fun Representative(card: RulingCardUi) {
    var selected by remember(card.classId) { mutableIntStateOf(0) }
    if (card.params.isNotEmpty()) {
        Box(Modifier.fillMaxWidth().heightIn(max = 168.dp).clipToBounds()) {
            StructureBuilder(
                params = card.params,
                selected = selected,
                onSelect = { selected = it },
                onChange = { _, _ -> },
                onCommit = {},
                onBrush = { _, _ -> },
                enabled = false,
            )
        }
    }
    MonoText(card.representativeText, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 2)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowScope.AnswerBlock(block: AnswerBlockUi, lanes: List<RulingLaneUi>, preselected: Boolean, onClick: () -> Unit, enabled: Boolean) {
    val shape = RoundedCornerShape(10.dp)
    val badge = block.badge
    val majority = stringResource(Res.string.ruling_majority)
    val suggested = stringResource(Res.string.ruling_suggested)
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = BenchTokens.MinTouch)
            .background(BenchTokens.Surface, shape)
            .border(if (preselected) 2.dp else 1.dp, if (preselected) BenchTokens.TextPrimary else BenchTokens.Grid, shape)
            .clickable(enabled = enabled, onClickLabel = "Keep block ${block.index + 1}", onClick = onClick)
            .padding(8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Block ${block.index + 1}"
                stateDescription = listOfNotNull(if (block.majority) majority else null, badge, if (preselected) suggested else null).joinToString(" · ")
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MonoText(block.output.ifEmpty { "–" }, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 3)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            block.lanes.forEach { lane -> LaneChip(lane, lanes.firstOrNull { it.index == lane }) }
        }
        val count = if (block.lanes.size == 1) "1 lane" else "${block.lanes.size} lanes"
        MonoText(listOfNotNull(count, if (block.majority) majority else null, if (preselected) suggested else null).joinToString(" · "), style = MonoType.caption, maxLines = 1)
        if (badge != null) {
            MonoText(
                "⚠ $badge",
                modifier = Modifier.border(1.dp, BenchTokens.TextMuted, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                maxLines = 2,
            )
        }
    }
}

/** A lane chip: the lane's hue (35% and struck through once struck) and its number; colour is never the only signal. */
@Composable
fun LaneChip(index: Int, lane: RulingLaneUi?, modifier: Modifier = Modifier) {
    val struck = lane?.struck == true
    val color = if (struck) LaneColors.struck(index) else LaneColors.of(index)
    Row(
        modifier
            .border(1.dp, color, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Lane $index" + (lane?.label?.let { ": $it" } ?: "")
                stateDescription = if (struck) "struck" else "active"
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        MonoText(
            "L$index",
            style = MonoType.caption.copy(color = if (struck) BenchTokens.TextMuted else BenchTokens.TextPrimary, textDecoration = if (struck) TextDecoration.LineThrough else null),
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecisionButtons(card: RulingCardUi, enabled: Boolean, choose: (ArbitrateDecision) -> Unit, onTypingChanged: (Boolean) -> Unit) {
    var expecting by remember(card.classId) { mutableStateOf(false) }
    var expected by remember(card.classId) { mutableStateOf("") }
    val touch = Modifier.heightIn(min = BenchTokens.MinTouch)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        card.blocks.forEach { b ->
            val label = stringResource(Res.string.ruling_keep_block, b.index + 1) + keyHint(card, b.index)
            if (card.preselected == b.index) {
                Button(
                    onClick = { choose(ArbitrateDecision.Block(b.index)) },
                    enabled = enabled,
                    modifier = touch,
                    colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
                ) { Text(label, style = MonoType.caption, color = BenchTokens.Surface, maxLines = 1) }
            } else {
                OutlinedButton(onClick = { choose(ArbitrateDecision.Block(b.index)) }, enabled = enabled, modifier = touch) {
                    Text(label, style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
                }
            }
        }
        OutlinedButton(onClick = { choose(ArbitrateDecision.BothAcceptable) }, enabled = enabled, modifier = touch) {
            Text(stringResource(Res.string.ruling_both) + " (W)", style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
        OutlinedButton(onClick = { choose(ArbitrateDecision.Neither(null)) }, enabled = enabled, modifier = touch) {
            Text(stringResource(Res.string.ruling_neither) + " (S)", style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
        TextButton(onClick = { expecting = !expecting }, enabled = enabled, modifier = touch) {
            Text(stringResource(Res.string.ruling_neither_expected), style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
    if (expecting) {
        // Collapsing the field, or the card leaving (decided, re-keyed), while it has focus must not leave the deck's
        // keys switched off: no focus change is reported for a field that leaves the composition.
        DisposableEffect(Unit) { onDispose { onTypingChanged(false) } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = expected,
                onValueChange = { expected = it },
                modifier = Modifier.weight(1f).testTag(RULING_EXPECTED_TAG).textEntry().onFocusChanged { onTypingChanged(it.isFocused) },
                label = { Text(stringResource(Res.string.ruling_expected_label), style = MonoType.caption) },
                textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
                singleLine = true,
                enabled = enabled,
            )
            Button(
                onClick = {
                    onTypingChanged(false)
                    choose(ArbitrateDecision.Neither(expected.trim().ifEmpty { null }))
                },
                enabled = enabled,
                modifier = touch,
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) { Text(stringResource(Res.string.ruling_neither_submit), style = MonoType.caption, color = BenchTokens.Surface, maxLines = 1) }
        }
    }
}

private fun keyHint(card: RulingCardUi, block: Int): String = when {
    block == 0 -> " (A)"
    block == 1 -> " (D)"
    else -> ""
}

/** Test tag of the expected-output field of Neither. */
const val RULING_EXPECTED_TAG = "ruling_expected"

@Preview
@Composable
private fun RulingCardPreview() {
    AppTheme(isDarkMode = true) {
        Box(Modifier.background(BenchTokens.Surface).padding(12.dp)) {
            RulingCard(RulingsPreviewCards.touching, RulingsPreviewCards.lanes, onDecide = {})
        }
    }
}

@Preview
@Composable
private fun RulingCardThreeBlocksPreview() {
    AppTheme(isDarkMode = true) {
        Box(Modifier.background(BenchTokens.Surface).padding(12.dp)) {
            RulingCard(RulingsPreviewCards.threeBlocks, RulingsPreviewCards.lanes, onDecide = {})
        }
    }
}
