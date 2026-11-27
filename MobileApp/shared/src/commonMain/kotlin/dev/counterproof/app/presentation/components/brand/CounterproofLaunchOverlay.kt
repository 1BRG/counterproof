package dev.counterproof.app.presentation.components.brand

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.launch_overlay_description
import dev.counterproof.app.generated.resources.launch_skip
import dev.counterproof.app.generated.resources.launch_tagline
import dev.counterproof.app.generated.resources.launch_wordmark
import dev.counterproof.app.presentation.theme.CounterproofFonts
import dev.counterproof.app.presentation.theme.LaneColors
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/** Test tags for the launch overlay. */
object LaunchOverlayTags {
    const val OVERLAY = "launch_overlay"
}

/**
 * Plays the overlay at most once per process: Android configuration changes and activity re-creation never replay it.
 * [claim] is true exactly once.
 */
internal open class LaunchOnce {
    var shown: Boolean = false
        private set

    fun claim(): Boolean {
        if (shown) return false
        shown = true
        return true
    }
}

/** The process-wide [LaunchOnce] behind the real app's launch overlay. */
internal object LaunchSplashSession : LaunchOnce()

/**
 * Hosts [content] (the live app) and, on the first launch of the process only, the [CounterproofLaunchOverlay] above it.
 * The app composes underneath from the first frame, so the overlay hides start-up work rather than delaying it.
 */
@Composable
internal fun LaunchOverlayHost(
    showLaunchAnimation: Boolean,
    once: LaunchOnce = LaunchSplashSession,
    content: @Composable () -> Unit,
) {
    var overlayVisible by remember { mutableStateOf(showLaunchAnimation && once.claim()) }
    Box(Modifier.fillMaxSize()) {
        content()
        if (overlayVisible) CounterproofLaunchOverlay(onFinished = { overlayVisible = false })
    }
}

/**
 * The V2 adaptive launch animation with Ending B (Figma "Counterproof — Adaptive Launch Animation"): two lanes run in
 * lockstep, split at a coral hairline, form the hero C, which settles into the wordmark's C while two clip wipes
 * unmask "Counterproof" blue-up / amber-down; the halves then resolve to a single off-white word and the overlay fades
 * into the live app. Desktop (Medium and Expanded widths) runs 1950 ms + 350 ms hold; the phone (Compact) 1350 ms +
 * 250 ms.
 *
 * A tap or click anywhere, or Esc / Space / Enter, skips it with a short fade. With system animations off
 * ([MotionDurationScale] of 0) or [reducedMotion], it finishes at once. [onFinished] is called exactly once, when the
 * overlay is gone.
 *
 * Drawn on one [drawWithCache] canvas: paths, measures and text layouts are built per size; the draw phase reads the
 * clock through a lambda and allocates nothing.
 */
@Composable
fun CounterproofLaunchOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    format: LaunchFormat? = null,
    reducedMotion: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val resolved = format ?: if (maxWidth < COMPACT_MAX_WIDTH) LaunchFormat.Compact else LaunchFormat.Expanded
        LaunchOverlayContent(resolved, reducedMotion, onFinished)
    }
}

@Composable
private fun LaunchOverlayContent(format: LaunchFormat, reducedMotion: Boolean, onFinished: () -> Unit) {
    val timeline = LaunchTimeline.of(format)
    val currentTimeline by rememberUpdatedState(timeline)
    val currentOnFinished by rememberUpdatedState(onFinished)
    var elapsed by remember { mutableLongStateOf(0L) }
    var skippedAt by remember { mutableLongStateOf(NOT_SKIPPED) }
    val skip = { if (skippedAt == NOT_SKIPPED) skippedAt = elapsed }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        val animationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (reducedMotion || animationScale == 0f) {
            currentOnFinished()
            return@LaunchedEffect
        }
        var start = -1L
        while (true) {
            val done = withFrameMillis { now ->
                if (start < 0) start = now
                elapsed = now - start
                val skipped = skippedAt != NOT_SKIPPED && elapsed >= skippedAt + SKIP_FADE_MS
                skipped || elapsed >= currentTimeline.totalMs
            }
            if (done) break
        }
        currentOnFinished()
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val description = stringResource(Res.string.launch_overlay_description)
    val skipLabel = stringResource(Res.string.launch_skip)
    val wordmark = stringResource(Res.string.launch_wordmark)
    val tagline = stringResource(Res.string.launch_tagline)
    val serif = CounterproofFonts.serif
    val sans = CounterproofFonts.sans
    val textMeasurer = rememberTextMeasurer()
    val geometry = LaunchGeometry.of(format)

    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha(currentTimeline, elapsed, skippedAt) }
            .onPreviewKeyEvent { event ->
                val isSkipKey = event.key == Key.Escape || event.key == Key.Spacebar || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (event.type == KeyEventType.KeyDown && isSkipKey) skip()
                isSkipKey
            }
            .focusRequester(focusRequester)
            .focusable()
            .clickable(interactionSource = null, indication = null, onClickLabel = skipLabel, role = Role.Button, onClick = skip)
            .semantics { contentDescription = description }
            .testTag(LaunchOverlayTags.OVERLAY)
            .drawWithCache {
                val g = geometry
                val scale = min(size.width / g.canvasWidth, size.height / g.canvasHeight).coerceAtMost(density * MAX_SCALE_PER_DP)
                val originX = (size.width - g.canvasWidth * scale) / 2f
                val originY = (size.height - g.canvasHeight * scale) / 2f
                val frame = LaunchFrame(g, scale, originX, originY)

                val pxDensity = Density(1f, 1f)
                val word = textMeasurer.measure(
                    text = wordmark,
                    style = TextStyle(fontFamily = serif, fontWeight = FontWeight.Medium, fontSize = (g.fontPx * scale).sp, letterSpacing = 0.sp),
                    overflow = TextOverflow.Visible,
                    softWrap = false,
                    maxLines = 1,
                    density = pxDensity,
                )
                val taglineLayout = if (g.taglinePx > 0f) {
                    textMeasurer.measure(
                        text = tagline,
                        style = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = (g.taglinePx * scale).sp, letterSpacing = 0.sp),
                        softWrap = false,
                        maxLines = 1,
                        density = pxDensity,
                    )
                } else {
                    null
                }
                frame.placeWordmark(word)

                onDrawBehind {
                    val t = elapsed
                    drawRect(Background)
                    withTransform({
                        translate(originX, originY)
                        scale(scale, scale, pivot = Offset.Zero)
                    }) {
                        frame.drawTraces(this, currentTimeline, t)
                    }
                    frame.drawWordmark(this, currentTimeline, t, word)
                    if (taglineLayout != null) frame.drawTagline(this, currentTimeline, t, taglineLayout)
                }
            },
    )
}

/** Everything the overlay draws for one canvas size; built in the draw cache, so drawing allocates nothing. */
private class LaunchFrame(private val g: LaunchGeometry, private val scale: Float, private val originX: Float, private val originY: Float) {
    private val blueTail = runway(g.blueRunway)
    private val amberTail = runway(g.amberRunway)
    private val heroBounds = Rect(Offset(g.heroCx, g.heroCy), g.heroRadius)
    private val blueArm = Path().apply { arcTo(heroBounds, g.blueArmStart, g.blueArmSweep, forceMoveTo = true) }
    private val amberArm = Path().apply { arcTo(heroBounds, g.amberArmStart, g.amberArmSweep, forceMoveTo = true) }
    private val blueTailMeasure = PathMeasure().apply { setPath(blueTail, false) }
    private val amberTailMeasure = PathMeasure().apply { setPath(amberTail, false) }
    private val blueArmMeasure = PathMeasure().apply { setPath(blueArm, false) }
    private val amberArmMeasure = PathMeasure().apply { setPath(amberArm, false) }
    private val blueTailLength = blueTailMeasure.length
    private val amberTailLength = amberTailMeasure.length
    private val blueArmLength = blueArmMeasure.length
    private val amberArmLength = amberArmMeasure.length
    private val segment = Path()
    private val stroke = Stroke(width = g.stroke, cap = StrokeCap.Round, join = StrokeJoin.Miter)

    // Wordmark placement, in window px. Centred on the spec's column, so a font that measures a little wider or
    // narrower than the Figma run stays centred; the slot C follows the same shift.
    private var wordLeft = 0f
    private var wordTop = 0f
    private var wordWidth = 0f
    private var wordHeight = 0f
    private var slotCx = g.slotCx

    fun placeWordmark(word: TextLayoutResult) {
        wordWidth = word.size.width.toFloat()
        wordHeight = word.size.height.toFloat()
        val shift = (g.wordWidth - wordWidth / scale) / 2f
        wordLeft = originX + (g.wordLeft + shift) * scale
        wordTop = originY + g.wordTop * scale
        slotCx = g.slotCx + shift
    }

    /** Runway, split hairline and hero C, in spec coordinates (the caller applies the canvas transform). */
    fun drawTraces(scope: DrawScope, timeline: LaunchTimeline, t: Long) = with(scope) {
        val lockstep = timeline.lockstep(t)
        val retract = timeline.tailRetract(t)
        val tailAlpha = 1f - retract
        if (lockstep > 0f && tailAlpha > 0f) {
            drawSegment(blueTailMeasure, blueTailLength * retract, blueTailLength * lockstep, Blue, tailAlpha)
            drawSegment(amberTailMeasure, amberTailLength * retract, amberTailLength * lockstep, Amber, tailAlpha)
        }

        // Armed: the start dots grow in, then ride the trace heads and melt into the round caps by the end of lockstep.
        val dots = timeline.dots(t)
        if (dots > 0f && lockstep < 1f) {
            val armed = g.dotRadius * (DOT_START_SCALE + (1f - DOT_START_SCALE) * dots)
            val radius = armed + (g.stroke / 2f - armed) * lockstep
            drawCircle(Blue, radius, blueTailMeasure.getPosition(blueTailLength * lockstep), alpha = dots)
            drawCircle(Amber, radius, amberTailMeasure.getPosition(amberTailLength * lockstep), alpha = dots)
        }

        val arms = timeline.arms(t)
        val heroAlpha = 1f - timeline.heroFade(t)
        if (arms > 0f && heroAlpha > 0f) {
            val slot = timeline.slot(t)
            val heroScale = 1f + (g.slotScale - 1f) * slot
            val dx = (slotCx - g.heroCx) * slot
            val dy = (g.slotCy - g.heroCy) * slot
            withTransform({
                translate(dx, dy)
                scale(heroScale, heroScale, pivot = Offset(g.heroCx, g.heroCy))
            }) {
                drawSegment(blueArmMeasure, 0f, blueArmLength * arms, Blue, heroAlpha)
                drawSegment(amberArmMeasure, 0f, amberArmLength * arms, Amber, heroAlpha)
            }
        }

        val hairline = timeline.hairline(t)
        if (hairline > 0f) {
            drawLine(
                color = Coral,
                start = Offset(g.splitX, g.heroCy - g.hairlineHalfHeight),
                end = Offset(g.splitX, g.heroCy + g.hairlineHalfHeight),
                strokeWidth = g.hairlineWidth,
                alpha = hairline,
            )
        }
    }

    /** The dual-trace wipe: blue clips the upper half, amber (micro-offset, 60 ms behind) the lower; Ending B resolves. */
    fun drawWordmark(scope: DrawScope, timeline: LaunchTimeline, t: Long, word: TextLayoutResult) = with(scope) {
        val blue = timeline.blueWipe(t)
        if (blue <= 0f) return@with
        val amber = timeline.amberWipe(t)
        val resolve = timeline.resolve(t)
        val topLeft = Offset(wordLeft, wordTop)
        if (resolve >= 1f && amber >= 1f) {
            // Ending B, settled: one solid glyph run (no abutting clips, so no anti-aliased seam).
            drawText(word, color = OffWhite, topLeft = topLeft)
            return@with
        }

        val pad = g.fontPx * scale * CLIP_PAD_EM
        val midline = originY + g.midlineY * scale
        val seamHalf = g.seam * scale / 2f * (1f - resolve)
        val top = wordTop - pad
        val bottom = wordTop + wordHeight + pad
        val left = wordLeft - pad
        val blueRight = wordLeft + (wordWidth + pad) * blue
        clipRect(left, top, blueRight, midline - seamHalf) {
            drawText(word, color = mix(Blue, OffWhite, resolve), topLeft = topLeft)
        }

        val headWidth = g.fontPx * scale * WIPE_HEAD_EM
        if (blue < 1f) {
            val headTop = wordTop + g.fontPx * scale * BLUE_HEAD_TOP_EM
            drawRect(Blue, Offset(blueRight, headTop), Size(headWidth, midline - seamHalf - headTop))
        }
        if (amber <= 0f) return@with

        val offset = g.microOffset * scale * (1f - timeline.settle(t))
        val amberRight = wordLeft + (wordWidth + pad) * amber + offset
        clipRect(left + offset, midline + seamHalf, amberRight, bottom) {
            drawText(word, color = mix(Amber, OffWhite, resolve), topLeft = Offset(wordLeft + offset, wordTop))
        }
        if (amber < 1f) {
            val headTop = midline + seamHalf
            drawRect(Amber, Offset(amberRight, headTop), Size(headWidth, wordTop + g.fontPx * scale * AMBER_HEAD_BOTTOM_EM - headTop))
        }
    }

    /** Desktop only: "Find where code parts ways." fades in and rises 8 px under the settled word. */
    fun drawTagline(scope: DrawScope, timeline: LaunchTimeline, t: Long, layout: TextLayoutResult) = with(scope) {
        val progress = timeline.tagline(t)
        if (progress <= 0f) return@with
        val x = originX + g.canvasWidth * scale / 2f - layout.size.width / 2f
        val y = originY + (g.taglineTop + TAGLINE_RISE * (1f - progress)) * scale
        drawText(layout, color = Tagline, topLeft = Offset(x, y), alpha = progress)
    }

    private fun DrawScope.drawSegment(measure: PathMeasure, from: Float, to: Float, color: Color, alpha: Float) {
        if (to <= from) return
        segment.reset()
        measure.getSegment(from, to, segment, startWithMoveTo = true)
        drawPath(segment, color, alpha = alpha, style = stroke)
    }

    private companion object {
        fun runway(points: FloatArray): Path = Path().apply {
            moveTo(points[0], points[1])
            var i = 2
            while (i < points.size) {
                lineTo(points[i], points[i + 1])
                i += 2
            }
        }

        /** Straight sRGB mix: allocation-free, and the halves only ever travel toward the same off-white. */
        fun mix(from: Color, to: Color, fraction: Float): Color = Color(
            red = from.red + (to.red - from.red) * fraction,
            green = from.green + (to.green - from.green) * fraction,
            blue = from.blue + (to.blue - from.blue) * fraction,
            alpha = 1f,
        )
    }
}

private fun overlayAlpha(timeline: LaunchTimeline, elapsed: Long, skippedAt: Long): Float {
    val natural = timeline.overlayAlpha(elapsed)
    if (skippedAt == NOT_SKIPPED) return natural
    val skipFade = 1f - ((elapsed - skippedAt).toFloat() / SKIP_FADE_MS).coerceIn(0f, 1f)
    return min(natural, skipFade)
}

private const val NOT_SKIPPED = -1L
private const val SKIP_FADE_MS = 160L
private val COMPACT_MAX_WIDTH = 600.dp

/** The spec canvas is drawn at most this many px per logical px, so a 4K desktop does not get a billboard. */
private const val MAX_SCALE_PER_DP = 1.35f
private const val DOT_START_SCALE = 0.6f
private const val CLIP_PAD_EM = 0.15f
private const val WIPE_HEAD_EM = 0.04f
private const val BLUE_HEAD_TOP_EM = 0.092f
private const val AMBER_HEAD_BOTTOM_EM = 0.8f
private const val TAGLINE_RISE = 8f

private val Background = CounterproofColors.bgCanvas
private val Blue = LaneColors.of(0)
private val Amber = LaneColors.of(1)
private val Coral = Color(0xFFFF5A36)
private val OffWhite = Color(0xFFF4F3F6)
private val Tagline = Color(0xFF8A94A3)
