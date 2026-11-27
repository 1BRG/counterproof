package dev.counterproof.app.presentation.components.rulings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.auto_check
import dev.counterproof.app.generated.resources.option_letter
import dev.counterproof.app.generated.resources.ruling_badge_pick
import dev.counterproof.app.generated.resources.ruling_badge_suggested
import dev.counterproof.app.generated.resources.ruling_both
import dev.counterproof.app.generated.resources.ruling_class_header
import dev.counterproof.app.generated.resources.ruling_expected_label
import dev.counterproof.app.generated.resources.ruling_input
import dev.counterproof.app.generated.resources.ruling_keys_hint
import dev.counterproof.app.generated.resources.ruling_majority
import dev.counterproof.app.generated.resources.ruling_neither
import dev.counterproof.app.generated.resources.ruling_neither_expected
import dev.counterproof.app.generated.resources.ruling_neither_submit
import dev.counterproof.app.generated.resources.ruling_options_letters
import dev.counterproof.app.generated.resources.ruling_pick
import dev.counterproof.app.generated.resources.ruling_prompt
import dev.counterproof.app.generated.resources.ruling_suggested
import dev.counterproof.app.generated.resources.ruling_swipe_hint
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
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

/** `Option A` for lane index 0. */
@Composable
fun optionName(index: Int): String = stringResource(Res.string.option_letter, optionLetter(index))

/** `A` for lane index 0. */
fun optionLetter(index: Int): String = if (index in 0..25) ('A' + index).toString() else (index + 1).toString()

/** The accent of the n-th answer block: blue, amber, then violet. */
fun blockAccent(index: Int): Color = when (index) {
    0 -> CounterproofColors.buggyAccent
    1 -> CounterproofColors.warning
    else -> CounterproofColors.rootCause
}

/**
 * One disagreement card (blueprint Section 7.2) on the North Star surface: `Disagreement 1 of N` ([position]), the
 * input in JetBrains Mono, *"Which output matches the spec?"*, then one borderless `bgElevated` block per answer
 * (`Option A, Option B` in the block's accent, an `Auto-Check` badge when a guard flags it, the output and a tonal
 * `Pick A, B`), and the quiet footer pills `Both valid`, `Neither valid` and `Expected…` (an inline expected-output
 * field). The suggested block carries the 2 dp `buggyAccent` selection ring.
 *
 * With two blocks the card follows the finger (up to 8 degrees of rotation): left / right past 35% of the width or
 * 800 dp/s choose that block, up / down past 30% of the height mean both acceptable / neither; anything less springs
 * back. With three or more blocks there is no swipe and each block is a button. [onTypingChanged] reports when the
 * expected-output field has focus, so the deck's keys stay out of the way.
 */
@Composable
fun RulingCard(
    card: RulingCardUi,
    lanes: List<RulingLaneUi>,
    onDecide: (ArbitrateDecision) -> Unit,
    modifier: Modifier = Modifier,
    swipe: RulingSwipeState = rememberRulingSwipeState(card.classId, reduceMotion = false),
    enabled: Boolean = true,
    onTypingChanged: (Boolean) -> Unit = {},
    position: String? = null,
) {
    val decide by rememberUpdatedState(onDecide)
    val flingPx = with(LocalDensity.current) { RulingSwipe.FLING_DP_PER_SECOND.dp.toPx() }
    val choose: (ArbitrateDecision) -> Unit = { d -> if (enabled) swipe.commit(d) { decide(it) } }
    val scroll = rememberScrollState()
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
                contentDescription = "Vote card"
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
                .clip(RoundedCornerShape(16.dp))
                .background(CounterproofColors.bgSurface)
                .scrollFadeBottom(scroll)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                // Whatever the viewport, the option blocks, badges and the `Both valid · Neither valid · Expected…`
                // footer are reachable: the card scrolls inside its slot instead of clipping, and a soft fade along
                // the bottom edge says there is more below.
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    position ?: stringResource(Res.string.ruling_class_header, card.classId, card.hits),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textSecondary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                if (position != null) {
                    Text(stringResource(Res.string.ruling_class_header, card.classId, card.hits), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.ruling_input), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
                Text(
                    card.representativeText,
                    style = CounterproofTypography.codeInline,
                    color = CounterproofColors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(CounterproofColors.bgElevated).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Representative(card)
            Text(stringResource(Res.string.ruling_prompt), style = CounterproofTypography.bodySpecPhone, color = CounterproofColors.textPrimary)
            card.blocks.forEach { b ->
                AnswerBlock(b, lanes, card.preselected == b.index, onClick = { choose(ArbitrateDecision.Block(b.index)) }, enabled)
            }
            DecisionButtons(card, enabled, choose, onTypingChanged)
            Text(
                stringResource(if (card.swipeable) Res.string.ruling_swipe_hint else Res.string.ruling_keys_hint),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                maxLines = 2,
            )
        }
    }
}

/**
 * A 28 dp `bgSurface` fade over the bottom edge while [scroll] can still move forward (read in the draw phase only;
 * the brush is cached per size, so drawing allocates nothing).
 */
private fun Modifier.scrollFadeBottom(scroll: ScrollState): Modifier = drawWithCache {
    val fade = 28.dp.toPx().coerceAtMost(size.height)
    val brush = Brush.verticalGradient(
        0f to Color.Transparent,
        1f to CounterproofColors.bgSurface,
        startY = size.height - fade,
        endY = size.height,
    )
    onDrawWithContent {
        drawContent()
        if (scroll.canScrollForward) drawRect(brush, topLeft = Offset(0f, size.height - fade), size = Size(size.width, fade))
    }
}

/**
 * The disagreement input drawn read-only in its own builder (bars, intervals, a tree or graph) on a compact canvas
 * (104 dp on phone, 120 dp wider), clipped to 168 dp, so the answer blocks below it stay in view.
 */
@Composable
private fun Representative(card: RulingCardUi) {
    if (card.params.isEmpty()) return
    var selected by remember(card.classId) { mutableIntStateOf(0) }
    val canvasHeight = if (LocalAppWindowClass.current == AppWindowClass.Compact) 104.dp else 120.dp
    Box(Modifier.fillMaxWidth().heightIn(max = 168.dp).clipToBounds()) {
        StructureBuilder(
            params = card.params,
            selected = selected,
            onSelect = { selected = it },
            onChange = { _, _ -> },
            onCommit = {},
            onBrush = { _, _ -> },
            enabled = false,
            showBrushes = false,
            canvasHeight = canvasHeight,
        )
    }
}

@Composable
private fun AnswerBlock(block: AnswerBlockUi, lanes: List<RulingLaneUi>, preselected: Boolean, onClick: () -> Unit, enabled: Boolean) {
    val badge = block.badge
    val majority = stringResource(Res.string.ruling_majority)
    val suggested = stringResource(Res.string.ruling_suggested)
    val accent = blockAccent(block.index)
    val letters = block.lanes.joinToString(", ") { optionLetter(it) }
    // `Options A, B, C, E, F` (one word, then letters) instead of `Option A, Option B, …`, so it never truncates.
    val title = if (block.lanes.size == 1) optionName(block.lanes.first()) else stringResource(Res.string.ruling_options_letters, letters)
    val pick = stringResource(Res.string.ruling_pick, letters)
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CounterproofTokens.MinTouch)
            .clip(shape)
            .background(if (preselected) accent.copy(alpha = SUGGESTED_WASH).compositeOver(CounterproofColors.bgElevated) else CounterproofColors.bgElevated)
            .then(if (preselected) Modifier.border(CounterproofTokens.SelectionRing, CounterproofColors.buggyAccent, shape) else Modifier)
            // The whole option card is the choice: one tap target, no nested button.
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = pick, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "Block ${block.index + 1}"
                stateDescription = listOfNotNull(if (block.majority) majority else null, badge, if (preselected) suggested else null).joinToString(" · ")
            }
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val struck = block.lanes.isNotEmpty() && block.lanes.all { l -> lanes.firstOrNull { it.index == l }?.struck == true }
            Text(
                title,
                style = CounterproofTypography.uiLabel.copy(textDecoration = if (struck) TextDecoration.LineThrough else null),
                color = accent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badge != null) MetaPill(stringResource(Res.string.auto_check), fill = CounterproofColors.warningTint, ink = CounterproofColors.warning, height = 22.dp)
            // A compact tinted selection badge (tier 1, read-only): the card around it is what you tap.
            MetaPill(
                if (preselected) stringResource(Res.string.ruling_badge_suggested) else stringResource(Res.string.ruling_badge_pick),
                fill = accent.copy(alpha = if (preselected) 0.28f else 0.14f),
                ink = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
                dot = if (preselected) accent else null,
                height = 22.dp,
            )
        }
        Text(block.output.ifEmpty { "–" }, style = CounterproofTypography.codeBodyDesktop, color = CounterproofColors.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (badge != null) Text(badge, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 2)
    }
}

/** How strongly the suggested option card is washed with its accent. */
private const val SUGGESTED_WASH = 0.08f

/** A 32 dp borderless pill button (the footer actions). */
@Composable
private fun SmallPill(text: String, enabled: Boolean, fill: Color, ink: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = CounterproofTypography.uiCaption, color = if (enabled) ink else CounterproofColors.textSecondary, maxLines = 1)
    }
}

/**
 * A borderless option chip: the option's accent dot and `Option A`, struck through once the option is ruled out;
 * colour is never the only signal.
 */
@Composable
fun LaneChip(index: Int, lane: RulingLaneUi?, modifier: Modifier = Modifier) {
    val struck = lane?.struck == true
    val name = optionName(index)
    Row(
        modifier
            .height(26.dp)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .semantics(mergeDescendants = true) {
                contentDescription = name + (lane?.label?.let { ": $it" } ?: "")
                stateDescription = if (struck) "ruled out" else "in"
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(if (struck) CounterproofColors.textSecondary else CounterproofColors.buggyAccent)
        Spacer(Modifier.width(6.dp))
        Text(
            name,
            style = CounterproofTypography.uiCaption.copy(textDecoration = if (struck) TextDecoration.LineThrough else null),
            color = if (struck) CounterproofColors.textSecondary else CounterproofColors.textPrimary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecisionButtons(card: RulingCardUi, enabled: Boolean, choose: (ArbitrateDecision) -> Unit, onTypingChanged: (Boolean) -> Unit) {
    var expecting by remember(card.classId) { mutableStateOf(false) }
    var expected by remember(card.classId) { mutableStateOf("") }
    val quiet = CounterproofColors.bgElevated
    val ink = CounterproofColors.textSecondary
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SmallPill(stringResource(Res.string.ruling_both), enabled, quiet, ink) { choose(ArbitrateDecision.BothAcceptable) }
        SmallPill(stringResource(Res.string.ruling_neither), enabled, quiet, ink) { choose(ArbitrateDecision.Neither(null)) }
        SmallPill(stringResource(Res.string.ruling_neither_expected), enabled, if (expecting) CounterproofColors.bgHover else quiet, ink) { expecting = !expecting }
    }
    if (expecting) {
        // Collapsing the field, or the card leaving (decided, re-keyed), while it has focus must not leave the deck's
        // keys switched off: no focus change is reported for a field that leaves the composition.
        DisposableEffect(Unit) { onDispose { onTypingChanged(false) } }
        val label = stringResource(Res.string.ruling_expected_label)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicTextField(
                value = expected,
                onValueChange = { expected = it },
                enabled = enabled,
                singleLine = true,
                textStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textPrimary),
                cursorBrush = SolidColor(CounterproofColors.buggyAccent),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CounterproofColors.bgElevated)
                    .testTag(RULING_EXPECTED_TAG)
                    .textEntry()
                    .onFocusChanged { onTypingChanged(it.isFocused) },
                decorationBox = { inner ->
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), contentAlignment = Alignment.CenterStart) {
                        if (expected.isEmpty()) Text(label, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
                        inner()
                    }
                },
            )
            SmallPill(stringResource(Res.string.ruling_neither_submit), enabled, CounterproofColors.bgHover, CounterproofColors.textPrimary) {
                onTypingChanged(false)
                choose(ArbitrateDecision.Neither(expected.trim().ifEmpty { null }))
            }
        }
    }
}

/** Test tag of the expected-output field of Neither. */
const val RULING_EXPECTED_TAG = "ruling_expected"

@Preview
@Composable
private fun RulingCardPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.background(CounterproofColors.bgRail).padding(16.dp)) {
            RulingCard(RulingsPreviewCards.touching, RulingsPreviewCards.lanes, onDecide = {}, position = "Disagreement 1 of 3")
        }
    }
}

@Preview
@Composable
private fun RulingCardThreeBlocksPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.background(CounterproofColors.bgRail).padding(16.dp)) {
            RulingCard(RulingsPreviewCards.threeBlocks, RulingsPreviewCards.lanes, onDecide = {})
        }
    }
}
