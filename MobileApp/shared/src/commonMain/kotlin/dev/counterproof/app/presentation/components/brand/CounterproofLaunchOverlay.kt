package dev.counterproof.app.presentation.components.brand

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.graphics.vector.PathParser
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
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.theme.CounterproofFonts
import kotlinx.coroutines.flow.takeWhile
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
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
 * [onSettled] runs once nothing covers the app any more: after the overlay finishes, or at once when it does not play.
 */
@Composable
internal fun LaunchOverlayHost(
    showLaunchAnimation: Boolean,
    once: LaunchOnce = LaunchSplashSession,
    onSettled: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var overlayVisible by remember { mutableStateOf(showLaunchAnimation && once.claim()) }
    val settled by rememberUpdatedState(onSettled)
    LaunchedEffect(overlayVisible) { if (!overlayVisible) settled() }
    Box(Modifier.fillMaxSize()) {
        content()
        if (overlayVisible) CounterproofLaunchOverlay(onFinished = { overlayVisible = false })
    }
}

/**
 * The V3 continuous launch choreography (Figma "Counterproof — Launch Animation V3"): two lanes trace their stepped
 * runways in lockstep, glide through a crimson split hairline, curl into the two-tone hero C as their tails tuck in, and
 * that C glides onto the Newsreader "C" of "Counterproof" and crossfades into it while the rest of the word unmasks
 * behind a blue-top / gold-bottom leading band. The word settles in warm off-white (plus the tagline on desktop),
 * holds, and fades into the live app. Desktop (Medium and Expanded widths) runs 3800 ms + 450 ms hold + 300 ms fade;
 * the phone (Compact) 3200 + 350 + 250 — all × [SPEED_SCALE] (1.4: 5320 / 4480 ms of motion). Before the clock starts,
 * 4 frames render and the empty canvas holds still for 450 ms (desktop) or 300 ms (phone).
 *
 * A tap or click anywhere, or Esc / Space / Enter, skips it with a short fade. With system animations off
 * ([MotionDurationScale] of 0) or [reducedMotion], it finishes at once. [onFinished] is called exactly once.
 *
 * Drawn on one [drawWithCache] canvas: lane paths, their measures and the text layouts are built per size; the draw
 * phase reads the single linear clock and allocates nothing.
 */
@Composable
fun CounterproofLaunchOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    format: LaunchFormat? = null,
    reducedMotion: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        // Locked on first composition: a window resized mid-run rescales the canvas but never swaps pacing sheets.
        val initial = format ?: if (maxWidth < COMPACT_MAX_WIDTH) LaunchFormat.Compact else LaunchFormat.Expanded
        val resolved = remember(format) { initial }
        LaunchOverlayContent(resolved, reducedMotion, onFinished)
    }
}

@Composable
private fun LaunchOverlayContent(format: LaunchFormat, reducedMotion: Boolean, onFinished: () -> Unit) {
    val timeline = LaunchTimeline.of(format)
    val geometry = LaunchGeometry.of(format)
    val currentOnFinished by rememberUpdatedState(onFinished)

    /** The single clock: motion ms since the warm-up ended, driven linearly; every track is a window on it. */
    val clock = remember { Animatable(0f) }
    val skipFade = remember { Animatable(1f) }
    var skipRequested by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val finish = {
        if (!finished) {
            finished = true
            currentOnFinished()
        }
    }
    val skip = { skipRequested = true }
    val focusRequester = remember { FocusRequester() }
    val sound = LocalStudioSound.current

    LaunchedEffect(timeline) {
        val animationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (reducedMotion || animationScale == 0f) {
            finish()
            return@LaunchedEffect
        }
        // Warm-up, all on the frame clock and with the clock at 0 (pure background, dots at scale 0): first let a few
        // frames actually render, so the desktop window's maximize, the font load and Skia's first frames are done and
        // on screen; then hold still, so the dots' scale-in is seen from its very first millisecond.
        var settledFrame = 0L
        repeat(LaunchTimeline.WARM_UP_FRAMES) { settledFrame = withFrameMillis { it } }
        do {
            val now = withFrameMillis { it }
        } while (now - settledFrame < timeline.warmUpHoldMs)
        val total = timeline.totalMs
        clock.animateTo(total.toFloat(), tween(durationMillis = total.toInt(), easing = LinearEasing))
        finish()
    }
    // Each audible beat fires as the clock crosses it (never during the warm-up, when the clock is still 0). A skip
    // restarts this effect, which then silences whatever still rings and plays nothing more.
    LaunchedEffect(timeline, skipRequested) {
        if (skipRequested) {
            sound.stopAll()
            return@LaunchedEffect
        }
        val beats = timeline.beats
        var next = 0
        snapshotFlow { clock.value }.takeWhile { next < beats.size }.collect { t ->
            if (t <= 0f) return@collect
            while (next < beats.size && t >= beats[next].second) {
                // A beat passed long ago (a stalled frame) is dropped rather than played late.
                if (t - beats[next].second < STALE_BEAT_MS) sound.launchBeat(beats[next].first)
                next++
            }
        }
    }
    LaunchedEffect(skipRequested) {
        if (!skipRequested) return@LaunchedEffect
        skipFade.animateTo(0f, tween(durationMillis = SKIP_FADE_MS, easing = LinearEasing))
        finish()
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val description = stringResource(Res.string.launch_overlay_description)
    val skipLabel = stringResource(Res.string.launch_skip)
    val wordmark = stringResource(Res.string.launch_wordmark)
    val tagline = stringResource(Res.string.launch_tagline)
    val serif = CounterproofFonts.serif
    val sans = CounterproofFonts.sans
    val textMeasurer = rememberTextMeasurer()

    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = min(timeline.overlayAlpha(clock.value), skipFade.value) }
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

                val pxDensity = Density(1f, 1f)
                val word = textMeasurer.measure(
                    text = wordmark,
                    style = TextStyle(fontFamily = serif, fontWeight = FontWeight.Medium, fontSize = (g.fontPx * scale).sp, letterSpacing = 0.sp),
                    overflow = TextOverflow.Visible,
                    softWrap = false,
                    maxLines = 1,
                    density = pxDensity,
                )
                val taglineLayout = if (timeline.hasTagline && g.taglinePx > 0f) {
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
                val frame = LaunchFrame(g, timeline, scale, originX, originY, word, taglineLayout)

                onDrawBehind {
                    drawRect(Background)
                    frame.draw(this, clock.value)
                }
            },
    )
}

/** Everything the overlay draws for one canvas size; built in the draw cache, so drawing allocates nothing. */
private class LaunchFrame(
    private val g: LaunchGeometry,
    private val timeline: LaunchTimeline,
    private val scale: Float,
    private val originX: Float,
    private val originY: Float,
    private val word: TextLayoutResult,
    private val taglineLayout: TextLayoutResult?,
) {
    // One unbroken path per lane; only the trim window moves along it.
    private val blueMeasure = PathMeasure().apply { setPath(lanePath(g.bluePath), false) }
    private val amberMeasure = PathMeasure().apply { setPath(lanePath(g.amberPath), false) }
    private val blueLength = blueMeasure.length
    private val amberLength = amberMeasure.length
    private val blueStart = blueMeasure.getPosition(0f)
    private val amberStart = amberMeasure.getPosition(0f)
    private val segment = Path()
    private val stroke = Stroke(width = g.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

    // The wordmark, in window px, hung on the spec baseline and centred on the spec column.
    private val fontPx = g.fontPx * scale
    private val wordLeft = originX + g.wordCenterX * scale - word.size.width / 2f
    private val baseline = originY + g.baselineY * scale
    private val wordTop = baseline - word.getLineBaseline(0)
    private val wordOrigin = Offset(wordLeft, wordTop)
    private val cBox = word.getBoundingBox(0)
    private val cRight = wordLeft + cBox.right
    private val wordRight = wordLeft + word.size.width
    private val pad = fontPx * CLIP_PAD_EM
    private val clipTop = wordTop - pad
    private val clipBottom = wordTop + word.size.height + pad
    private val midline = originY + g.midlineY * scale
    private val seamHalf = g.seam * scale / 2f
    private val band = g.band * scale

    /** Where the hero C lands: on the measured Newsreader C's ink box, so the crossfade never shifts a pixel. */
    private val landing: HeroLanding = run {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (measure in arrayOf(blueMeasure, amberMeasure)) {
            val length = measure.length
            for (i in 0..HERO_SAMPLES) {
                val p = measure.getPosition(length * (timeline.spineFraction + (1f - timeline.spineFraction) * i / HERO_SAMPLES))
                left = min(left, p.x)
                top = min(top, p.y)
                bottom = max(bottom, p.y)
            }
        }
        val half = g.stroke / 2f
        landHero(
            heroLeft = left - half,
            heroTop = top - half,
            heroBottom = bottom + half,
            heroCx = g.heroCx,
            heroCy = g.heroCy,
            glyphLeft = (wordLeft + cBox.left + NewsreaderC.INK_LEFT_EM * fontPx - originX) / scale,
            glyphTop = (baseline - NewsreaderC.INK_TOP_EM * fontPx - originY) / scale,
            glyphBottom = (baseline - NewsreaderC.INK_BOTTOM_EM * fontPx - originY) / scale,
        )
    }

    fun draw(scope: DrawScope, t: Float) = with(scope) {
        withTransform({
            translate(originX, originY)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            drawLanes(t)
        }
        drawWordmark(t)
        drawTagline(t)
    }

    /** Lanes, start dots and the split hairline, in spec coordinates (the caller applies the canvas transform). */
    private fun DrawScope.drawLanes(t: Float) {
        val trimStart = timeline.trimStart(t)
        val trimEnd = timeline.trimEnd(t)

        // Armed: the dots scale in from 0 (so the warm-up canvas is pure background) on each lane's round start cap,
        // which takes over as the trace leaves.
        val dot = timeline.dotScale(t)
        if (dot > 0f && trimStart <= 0f) {
            drawCircle(Blue, g.stroke / 2f * dot, blueStart)
            drawCircle(Gold, g.stroke / 2f * dot, amberStart)
        }

        val heroAlpha = 1f - timeline.cCrossfade(t)
        if (trimEnd > trimStart && heroAlpha > 0f) {
            val glide = timeline.heroGlide(t)
            val heroScale = 1f + (landing.scale - 1f) * glide
            withTransform({
                translate((landing.cx - g.heroCx) * glide, (landing.cy - g.heroCy) * glide)
                scale(heroScale, heroScale, pivot = Offset(g.heroCx, g.heroCy))
            }) {
                drawSegment(blueMeasure, blueLength * trimStart, blueLength * trimEnd, Blue, heroAlpha)
                drawSegment(amberMeasure, amberLength * trimStart, amberLength * trimEnd, Gold, heroAlpha)
            }
        }

        val coral = timeline.coral(t)
        if (coral > 0f) {
            drawLine(
                color = Crimson,
                start = Offset(g.splitX, g.hairlineTop),
                end = Offset(g.splitX, g.hairlineBottom),
                strokeWidth = g.hairlineWidth,
                alpha = coral,
            )
        }
    }

    /**
     * The C crossfades in on the hero's footprint; "ounterproof" slides home behind a left-to-right clip whose leading
     * band is blue on top and gold below, resolving to off-white behind it. Settled, it is one solid glyph run.
     */
    private fun DrawScope.drawWordmark(t: Float) {
        val cross = timeline.cCrossfade(t)
        val clip = timeline.wordmarkClip(t)
        if (cross <= 0f && clip <= 0f) return
        if (cross >= 1f && clip >= 1f) {
            drawText(word, color = OffWhite, topLeft = wordOrigin)
            return
        }

        if (cross > 0f) {
            clipRect(wordLeft - pad, clipTop, cRight, clipBottom) {
                drawText(word, color = OffWhite, topLeft = wordOrigin, alpha = cross)
            }
        }
        if (clip <= 0f) return

        val origin = Offset(wordLeft - g.ounterShift * scale * (1f - clip), wordTop)
        val front = cRight + (wordRight + pad - cRight + band) * clip
        val solidRight = front - band
        if (solidRight > cRight) {
            clipRect(cRight, clipTop, solidRight, clipBottom) { drawText(word, color = OffWhite, topLeft = origin) }
        }
        val bandLeft = max(cRight, solidRight)
        if (front > bandLeft) {
            clipRect(bandLeft, clipTop, front, midline - seamHalf) { drawText(word, color = Blue, topLeft = origin) }
            clipRect(bandLeft, midline + seamHalf, front, clipBottom) { drawText(word, color = Gold, topLeft = origin) }
        }
    }

    /** Desktop only: "Find where code parts ways." fades in under the settled word. */
    private fun DrawScope.drawTagline(t: Float) {
        val layout = taglineLayout ?: return
        val alpha = timeline.tagline(t)
        if (alpha <= 0f) return
        val x = originX + g.canvasWidth * scale / 2f - layout.size.width / 2f
        drawText(layout, color = Tagline, topLeft = Offset(x, originY + g.taglineTop * scale), alpha = alpha)
    }

    private fun DrawScope.drawSegment(measure: PathMeasure, from: Float, to: Float, color: Color, alpha: Float) {
        if (to <= from) return
        segment.reset()
        measure.getSegment(from, to, segment, startWithMoveTo = true)
        drawPath(segment, color, alpha = alpha, style = stroke)
    }

    private companion object {
        const val HERO_SAMPLES = 96

        fun lanePath(svg: String): Path = PathParser().parsePathString(svg).toPath()
    }
}

private const val SKIP_FADE_MS = 160

/** A launch beat crossed more than this long ago (real ms) is skipped, not played late. */
private const val STALE_BEAT_MS = 250f
private val COMPACT_MAX_WIDTH = 600.dp

/** The spec canvas is drawn at most this many px per logical px, so a 4K desktop does not get a billboard. */
private const val MAX_SCALE_PER_DP = 1.35f
private const val CLIP_PAD_EM = 0.15f

private val Background = CounterproofColors.bgCanvas
private val Blue = Color(0xFF67B7FF)

// The lower lane and the split share the app mark's brushed gold and crimson mismatch slice.
private val Gold = Color(0xFFD89A1C)
private val Crimson = Color(0xFFD63638)
private val OffWhite = Color(0xFFF4F3F6)
private val Tagline = Color(0xFF8A94A3)
