package dev.counterproof.app.presentation.components.guide

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.tour_back
import dev.counterproof.app.generated.resources.tour_finish
import dev.counterproof.app.generated.resources.tour_keys
import dev.counterproof.app.generated.resources.tour_label
import dev.counterproof.app.generated.resources.tour_next
import dev.counterproof.app.generated.resources.tour_progress
import dev.counterproof.app.generated.resources.tour_skip
import dev.counterproof.app.generated.resources.tour_skip_tour
import dev.counterproof.app.generated.resources.tour_spotlight
import dev.counterproof.app.generated.resources.tour_spotlight_off
import dev.counterproof.app.generated.resources.tour_spotlight_on
import dev.counterproof.app.generated.resources.tour_start
import dev.counterproof.app.presentation.audio.LaunchBeat
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.PresetShape
import dev.counterproof.app.presentation.components.common.DesktopShortcuts
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Test tags of the guided tour. */
object TourTags {
    const val OVERLAY = "tour_overlay"
    const val SPOTLIGHT = "tour_spotlight"
    const val CARD = "tour_card"
    const val NEXT = "tour_next"
    const val BACK = "tour_back"
    const val SKIP = "tour_skip"
    const val KEYS = "tour_keys"
    const val DESKTOP_HINT = "tour_desktop_hint"
}

/**
 * Draws the tour above the app while [controller] runs it; nothing at all otherwise. Each move has a quiet tactile cue
 * on [LocalStudioSound]: a fader detent that climbs with every Next and dips on Back, the rising preset on Finish, and
 * the settled launch beat on Skip (the button or `Esc`). [isDesktop] shows the keyboard lines (Desktop only).
 */
@Composable
fun TourHost(
    controller: TourController,
    registry: TourAnchorRegistry,
    windowClass: AppWindowClass,
    reduceMotion: Boolean,
    isDesktop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val state = controller.state
    if (!state.active) return
    // An off-screen target (below the fold of a scrolled screen, or a lazy item not composed yet) scrolls into view
    // first, so the cutout lands on it instead of the card centering itself. A frame passes first, so a screen the tour
    // just switched to has composed its anchors.
    val anchor = state.step.anchor
    LaunchedEffect(state.active, state.kind, state.index) {
        if (anchor == null) return@LaunchedEffect
        withFrameNanos { }
        registry.reveal(anchor)
    }
    val sound = LocalStudioSound.current
    SpotlightOverlay(
        state = state,
        registry = registry,
        windowClass = windowClass,
        reduceMotion = reduceMotion,
        isDesktop = isDesktop,
        onNext = {
            val now = controller.state
            if (now.isLast) {
                sound.faderPreset(PresetShape.Rising)
            } else {
                val nextIndex = now.index + 1
                sound.faderDetent((nextIndex * 2 - 4).toLong(), isZero = false)
            }
            controller.next()
        },
        onBack = {
            if (!controller.state.isFirst) sound.faderDetent(-5L, isZero = false)
            controller.back()
        },
        onSkip = {
            sound.launchBeat(LaunchBeat.Settled)
            controller.skip()
        },
        modifier = modifier,
    )
}

/**
 * The in-layout spotlight: one offscreen [drawWithCache] canvas paints the scrim and clears a rounded cutout over the
 * step's anchor (with a 1.5 dp warm-white ring), and the coach card sits where [computeCardPlacement] puts it. The
 * cutout glides between anchors and fades out (the card centering itself) when the anchor is missing, tiny, or mostly
 * off screen; with [reduceMotion] every change snaps.
 *
 * It owns input while shown: the scrim swallows every pointer event, and the overlay holds keyboard focus so `Enter` /
 * `→` (next), `←` (back) and `Esc` (skip) reach it before any screen's shortcuts. The key legend and a step's
 * [TourStep.desktopHint] show only when [isDesktop] and the window is not Compact (never on an Android tablet).
 */
@Composable
fun SpotlightOverlay(
    state: TourUiState,
    registry: TourAnchorRegistry,
    windowClass: AppWindowClass,
    reduceMotion: Boolean,
    isDesktop: Boolean = true,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(Size.Zero) }
    val focus = remember { FocusRequester() }
    val step = state.step

    val viewport = Rect(Offset.Zero, viewportSize)
    val spot: Rect? = step.anchor?.let { id ->
        if (viewportSize == Size.Zero) return@let null
        visibleSpotlight(registry[id]?.translate(-origin), registry.fullBoundsOf(id)?.translate(-origin), viewport)
            ?.inflate(with(density) { SPOT_PADDING.toPx() })
            ?.intersect(viewport)
    }
    // While the cutout fades out it stays where it was instead of flying to a corner.
    val held = remember { HeldRect() }
    if (spot != null) held.rect = spot
    val target = held.rect ?: Rect(viewport.center, viewport.center)
    val rect = animateRectAsState(
        targetValue = target,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow),
        label = "tourSpot",
    )
    val cutout = animateFloatAsState(
        targetValue = if (spot != null) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(SPOT_FADE_MS),
        label = "tourCutout",
    )

    val spotlightName = stringResource(Res.string.tour_spotlight)
    val spotlightState = if (spot != null && step.anchor != null) {
        stringResource(Res.string.tour_spotlight_on, stringResource(TourScript.anchorLabel(step.anchor)))
    } else {
        stringResource(Res.string.tour_spotlight_off)
    }

    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInRoot()
                viewportSize = it.size.toSize()
            }
            .testTag(TourTags.OVERLAY)
            .onPreviewKeyEvent { event -> handleTourKey(event, onNext, onBack, onSkip) }
            .focusRequester(focus)
            .focusable(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .testTag(TourTags.SPOTLIGHT)
                .semantics {
                    contentDescription = spotlightName
                    stateDescription = spotlightState
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val ring = Stroke(width = RING_WIDTH.toPx())
                    val corner = CornerRadius(SPOT_RADIUS.toPx())
                    onDrawBehind {
                        drawRect(SCRIM)
                        val a = cutout.value
                        if (a > 0f) {
                            val r = rect.value
                            drawRoundRect(Color.Black, r.topLeft, r.size, corner, blendMode = BlendMode.Clear)
                            // Fading: lay the scrim back over the hole in proportion.
                            if (a < 1f) drawRoundRect(SCRIM, r.topLeft, r.size, corner, alpha = 1f - a)
                            drawRoundRect(CounterproofColors.ctaPrimaryFill, r.topLeft, r.size, corner, style = ring, alpha = a)
                        }
                    }
                },
        )
        CoachCardLayer(state, spot, windowClass, reduceMotion, isDesktop, onNext, onBack, onSkip)
    }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(state.index) { runCatching { focus.requestFocus() } }
}

private class HeldRect {
    var rect: Rect? = null
}

private fun handleTourKey(event: KeyEvent, onNext: () -> Unit, onBack: () -> Unit, onSkip: () -> Unit): Boolean {
    val action = when (event.key) {
        Key.Enter, Key.NumPadEnter, Key.DirectionRight -> onNext
        Key.DirectionLeft -> onBack
        Key.Escape -> onSkip
        else -> return false
    }
    // Both halves of the key are consumed so a focused button never sees a stray key-up.
    if (event.type == KeyEventType.KeyDown) action()
    return true
}

/**
 * Measures the coach card first, then places it with [computeCardPlacement] against the viewport inside the status and
 * navigation bars: a full-width dock on Compact (at most half the height, its body scrolling), a 360 dp card on Medium
 * and Expanded.
 */
@Composable
private fun CoachCardLayer(
    state: TourUiState,
    spot: Rect?,
    windowClass: AppWindowClass,
    reduceMotion: Boolean,
    isDesktop: Boolean,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val compact = windowClass == AppWindowClass.Compact
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.getTop(density)
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    Layout(
        content = { CoachCard(state, compact, showKeys = isDesktop && !compact, reduceMotion, onNext, onBack, onSkip) },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val margin = CARD_MARGIN.roundToPx()
        val viewport = Rect(0f, topInset.toFloat(), w.toFloat(), (h - bottomInset).toFloat())
        val cardWidth = max(0, if (compact) w - margin * 2 else min(CARD_WIDTH.roundToPx(), w - margin * 2))
        val usable = (viewport.height - margin * 2).roundToInt()
        val cardMaxHeight = max(0, if (compact && spot != null) (viewport.height * COMPACT_DOCK_MAX_FRACTION).roundToInt() else usable)
        val card = measurables.first().measure(Constraints(minWidth = cardWidth, maxWidth = cardWidth, minHeight = 0, maxHeight = cardMaxHeight))
        val placement = computeCardPlacement(
            viewport = viewport,
            anchorRect = spot,
            isCompact = compact,
            cardSize = Size(card.width.toFloat(), card.height.toFloat()),
            margin = margin.toFloat(),
            minClearance = MIN_CLEARANCE.toPx(),
        )
        layout(w, h) { card.place(placement.offset.x.roundToInt(), placement.offset.y.roundToInt()) }
    }
}

@Composable
private fun CoachCard(
    state: TourUiState,
    compact: Boolean,
    showKeys: Boolean,
    reduceMotion: Boolean,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val label = stringResource(Res.string.tour_label)
    Column(
        Modifier
            .clip(shape)
            .background(CounterproofColors.bgElevated)
            .border(1.dp, CounterproofColors.borderSubtle, shape)
            .testTag(TourTags.CARD)
            .semantics { paneTitle = label }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.tour_progress, state.index + 1, state.total),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                modifier = Modifier.weight(1f),
            )
            if (!state.isFirst && !state.isLast) {
                Text(
                    stringResource(Res.string.tour_skip_tour),
                    style = CounterproofTypography.uiLabel,
                    color = CounterproofColors.textSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onSkip)
                        .testTag(TourTags.SKIP)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        // The safety valve: a long body on a short dock scrolls; the header and the buttons stay put.
        Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            // Keyed on the step itself, never its index: a tour switched mid-run may be shorter than the outgoing one.
            AnimatedContent(
                targetState = state.step,
                transitionSpec = {
                    if (reduceMotion) {
                        ContentTransform(EnterTransition.None, ExitTransition.None)
                    } else {
                        fadeIn(tween(CONTENT_FADE_MS)) togetherWith fadeOut(tween(CONTENT_FADE_MS))
                    }
                },
                label = "tourCopy",
            ) { step ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(step.title), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
                    Text(stringResource(step.body), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
                    val hint = step.desktopHint
                    if (showKeys && hint != null) {
                        val key = step.desktopHintKey
                        val text = if (key != null) stringResource(hint, DesktopShortcuts.label(key)) else stringResource(hint)
                        Text(text, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, modifier = Modifier.testTag(TourTags.DESKTOP_HINT))
                    }
                }
            }
        }
        ProgressDots(state.index, state.total)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (state.isFirst) {
                TonalPillButton(stringResource(Res.string.tour_skip), onSkip, Modifier.testTag(TourTags.SKIP), height = 40.dp)
            } else {
                TonalPillButton(stringResource(Res.string.tour_back), onBack, Modifier.testTag(TourTags.BACK), height = 40.dp)
            }
            Spacer(Modifier.weight(1f))
            val primary = when {
                // Only the Quick Overview announces its length; a chapter just moves on.
                state.isFirst && state.kind == TourKind.QuickOverview -> Res.string.tour_start

                state.isFirst && !state.isLast -> Res.string.tour_next

                state.isLast -> Res.string.tour_finish

                else -> Res.string.tour_next
            }
            PrimaryPillButton(stringResource(primary), onNext, Modifier.testTag(TourTags.NEXT), height = 40.dp)
        }
        if (showKeys) {
            Text(stringResource(Res.string.tour_keys), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, modifier = Modifier.testTag(TourTags.KEYS))
        }
    }
}

@Composable
private fun ProgressDots(index: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(total) { i ->
            Box(
                Modifier
                    .size(width = if (i == index) 18.dp else 6.dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(if (i == index) CounterproofColors.ctaPrimaryFill else CounterproofColors.bgHover),
            )
        }
    }
}

private val SCRIM = Color(0xB3000000)
private val SPOT_PADDING = 8.dp
private val SPOT_RADIUS = 14.dp
private val RING_WIDTH = 1.5.dp
private val CARD_WIDTH = 360.dp
private val CARD_MARGIN = 16.dp
private val MIN_CLEARANCE = 200.dp
private const val COMPACT_DOCK_MAX_FRACTION = 0.5f
private const val SPOT_FADE_MS = 220
private const val CONTENT_FADE_MS = 160

@Preview
@Composable
private fun SpotlightOverlayPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.size(1024.dp, 700.dp).background(CounterproofColors.bgCanvas)) {
            SpotlightOverlay(
                state = TourUiState(active = true, index = 0),
                registry = TourAnchorRegistry(),
                windowClass = AppWindowClass.Expanded,
                reduceMotion = true,
                onNext = {},
                onBack = {},
                onSkip = {},
            )
        }
    }
}
