package dev.counterproof.app.presentation.components.brand

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import dev.counterproof.app.presentation.audio.LaunchBeat
import kotlin.math.roundToLong

/**
 * The one knob for the launch animation's pacing: every motion window, the hold and the fade out are multiplied by it
 * (2f plays at half speed, 0.5f at double). At 1.4f the desktop motion runs 5320 ms and the phone's 4480 ms. The
 * warm-up before the clock starts and the skip fade are not scaled, so a tap / click / Esc still skips at once.
 */
const val SPEED_SCALE: Float = 1.4f

/** Which pacing sheet of the V3 launch spec runs: the phone's (Compact width) or the desktop's (Medium and Expanded). */
enum class LaunchFormat { Compact, Expanded }

/** One track of the V3 spec: an eased window `start..end` (spec ms) on the single clock. */
private class Track(val start: Float, val end: Float, val easing: Easing) {
    fun at(s: Float): Float {
        if (end <= start) return if (s >= end) 1f else 0f
        val linear = ((s - start) / (end - start)).coerceIn(0f, 1f)
        return easing.transform(linear).coerceIn(0f, 1f)
    }
}

/**
 * The V3 continuous choreography (Figma "Counterproof — Launch Animation V3 (Continuous 10-Frame Choreography)", panel
 * "V3 COMPOSE MOTION SPEC"), as pure functions of `t`: the motion clock in ms, counted from the end of the warm-up
 * ([WARM_UP_FRAMES] rendered frames, then [warmUpHoldMs] on a still, empty canvas). Every track is an eased window on that one clock, clamped to `0..1`, so the overlay samples
 * it in the draw phase with no state of its own.
 *
 * Each lane is ONE unbroken path (start cap → stepped runway → fillet → C arc) and only [trimStart] / [trimEnd] move
 * along it: the runway is never swapped for a separate C. [trimEnd] runs in two windows that meet at the split point
 * with matched px/ms velocity, so the tips glide through the coral hairline instead of braking to a crawl.
 * [trimStart] stops exactly at the C spine, so what remains of each lane IS the hero C.
 *
 * Desktop (spec ms): dots 0–250 · trimEnd 250–1150–2050 · coral 980–1100 in, 1320–1480 out · trimStart 1300–2350 ·
 * hero glide 2300–3200 · C crossfade 3150–3350 · wordmark clip 3100–3700 · tagline 3550–3800 · hold to 4250 ·
 * fade 4250–4550. Phone: the desktop trimEnd windows × 0.842 (210–970–1730) and the phone sheet's other tracks; motion
 * 3200 · hold to 3550 · fade 3550–3800, and no tagline. All of it × [SPEED_SCALE].
 */
class LaunchTimeline private constructor(
    /** Lane-length fraction where the runway meets the split hairline. */
    val splitFraction: Float,
    /** Lane-length fraction of the C spine: where [trimStart] stops, so `spine..1` of each lane is the hero C. */
    val spineFraction: Float,
    motion: Float,
    hold: Float,
    fade: Float,
    /**
     * The still hold after the first [WARM_UP_FRAMES] frames and before the clock starts (real ms, not scaled): the
     * canvas is pure background and the dots sit at scale 0, so their scale-in is seen from its very first frame.
     */
    val warmUpHoldMs: Long,
    private val dot: Track,
    private val trimEnd1Start: Float,
    private val split: Float,
    private val trimEnd2End: Float,
    private val coralIn: Track,
    private val coralOut: Track,
    private val retract: Track,
    private val glide: Track,
    private val crossfade: Track,
    private val clip: Track,
    private val taglineTrack: Track?,
) {
    /** When the motion is complete and the settled wordmark starts its hold (real ms). */
    val settledAt: Long = scaled(motion)

    /** When the hold ends and the overlay starts fading into the live app (real ms). */
    val holdEnd: Long = scaled(motion + hold)

    /** The overlay is gone (fully transparent) from here on (real ms, from the end of the warm-up). */
    val totalMs: Long = scaled(motion + hold + fade)

    /** The fade into the live app at the end of the hold (real ms). */
    val fadeOutMs: Long get() = totalMs - holdEnd

    /**
     * trimEnd segment 1's ease. Its exit slope is solved from segment 2's entry slope so the tips' px/ms velocity is
     * the same on both sides of the split: `fP · E1'(1) / D1 = (1 − fP) · E2'(0) / D2`.
     */
    private val trimEnd1: Track = run {
        val d1 = split - trimEnd1Start
        val d2 = trimEnd2End - split
        val exitSlope = TRIM_END_2_ENTRY_SLOPE * (1f - splitFraction) / splitFraction * d1 / d2
        Track(trimEnd1Start, split, CubicBezierEasing(TRIM_END_1_X1, 0f, TRIM_END_1_X2, 1f - (1f - TRIM_END_1_X2) * exitSlope))
    }
    private val trimEnd2: Track = Track(split, trimEnd2End, TrimEnd2)

    /** The tips' speed through the split, in lane lengths per real ms (equal on both sides by construction). */
    val splitVelocity: Float get() = (1f - splitFraction) * TRIM_END_2_ENTRY_SLOPE / ((trimEnd2End - split) * SPEED_SCALE)

    /** The real-ms time at which the tips cross the split hairline. */
    val splitAt: Float get() = split * SPEED_SCALE

    /**
     * The audible beats on the motion clock (real ms), in order: the dots arm, the tips cross the split, the hero C is
     * complete (its tails tucked in), and the word settles. The overlay fires each as the clock crosses it, so they stay
     * locked to [SPEED_SCALE] and stop with a skip.
     */
    val beats: List<Pair<LaunchBeat, Long>> = listOf(
        LaunchBeat.Armed to 0L,
        LaunchBeat.Split to scaled(split),
        LaunchBeat.HeroComplete to scaled(retract.end),
        LaunchBeat.Settled to settledAt,
    )

    /** Armed: the round start dots scale 0 → 1. */
    fun dotScale(t: Float): Float = dot.at(spec(t))

    /** How far along each lane the trace has drawn (fraction of lane length), continuous through the split. */
    fun trimEnd(t: Float): Float {
        val s = spec(t)
        return if (s <= split) splitFraction * trimEnd1.at(s) else splitFraction + (1f - splitFraction) * trimEnd2.at(s)
    }

    /** How much of each lane's tail has been pulled forward: 0 → [spineFraction] (never further). */
    fun trimStart(t: Float): Float = spineFraction * retract.at(spec(t))

    /** The coral split hairline's alpha: in, hold, out. Not monotonic by design: it is a flash. */
    fun coral(t: Float): Float {
        val s = spec(t)
        return if (s < coralOut.start) coralIn.at(s) else 1f - coralOut.at(s)
    }

    /** The hero C's one eased translate + scale from its centre into the wordmark's C slot. */
    fun heroGlide(t: Float): Float = glide.at(spec(t))

    /** The hero C fading out as the Newsreader C fades in on the exact same footprint. */
    fun cCrossfade(t: Float): Float = crossfade.at(spec(t))

    /** The left-to-right reveal of "ounterproof" behind its blue-top / amber-bottom leading band. */
    fun wordmarkClip(t: Float): Float = clip.at(spec(t))

    /** The tagline's alpha (desktop only); always 0 on the phone. */
    fun tagline(t: Float): Float = taglineTrack?.at(spec(t)) ?: 0f

    /** Whether this pacing sheet shows the tagline at all. */
    val hasTagline: Boolean get() = taglineTrack != null

    /** The whole overlay's alpha: opaque through the hold, then a smooth fade into the live app. */
    fun overlayAlpha(t: Float): Float {
        if (t <= holdEnd) return 1f
        if (t >= totalMs) return 0f
        return 1f - Standard.transform((t - holdEnd) / (totalMs - holdEnd)).coerceIn(0f, 1f)
    }

    private fun spec(t: Float): Float = t / SPEED_SCALE

    companion object {
        /**
         * Frames rendered before the warm-up hold starts, so the desktop window's maximize, the font load and Skia's first
         * frames (or the Android splash lifting) are all on screen before anything moves.
         */
        const val WARM_UP_FRAMES: Int = 4

        private const val DESKTOP_WARM_UP_HOLD_MS: Long = 450
        private const val PHONE_WARM_UP_HOLD_MS: Long = 300
        private const val FRAME_BUDGET_MS: Long = 17

        /** The longest lead before the clock starts, at 60 fps: [WARM_UP_FRAMES] frames + the desktop's 450 ms hold. */
        const val WARM_UP_MS: Long = DESKTOP_WARM_UP_HOLD_MS + WARM_UP_FRAMES * FRAME_BUDGET_MS

        /** The phone's trimEnd windows are the desktop's scaled by this (the rest of its sheet is in the spec as-is). */
        const val PHONE_PACE: Float = 0.842f

        private const val TRIM_END_1_X1 = 0.4f
        private const val TRIM_END_1_X2 = 0.6f

        /** trimEnd segment 2 leaves the split at 1.5× its average speed, then eases out into the C terminal. */
        private const val TRIM_END_2_ENTRY_SLOPE = 1.5f
        private val TrimEnd2: Easing = CubicBezierEasing(0.2f, 0.2f * TRIM_END_2_ENTRY_SLOPE, 0.45f, 1f)

        private val Standard: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
        private val Accelerate: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
        private val Glide: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
        private val Clip: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        private val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

        private fun scaled(specMs: Float): Long = (specMs * SPEED_SCALE).roundToLong()

        private const val DESKTOP_TRIM_END_1_START = 250f
        private const val DESKTOP_SPLIT = 1150f
        private const val DESKTOP_TRIM_END_2_END = 2050f

        val Expanded: LaunchTimeline = LaunchTimeline(
            splitFraction = LaunchGeometry.Expanded.splitFraction,
            spineFraction = LaunchGeometry.Expanded.spineFraction,
            motion = 3800f,
            hold = 450f,
            fade = 300f,
            warmUpHoldMs = DESKTOP_WARM_UP_HOLD_MS,
            dot = Track(0f, 250f, Standard),
            trimEnd1Start = DESKTOP_TRIM_END_1_START,
            split = DESKTOP_SPLIT,
            trimEnd2End = DESKTOP_TRIM_END_2_END,
            coralIn = Track(980f, 1100f, Standard),
            coralOut = Track(1320f, 1480f, Accelerate),
            retract = Track(1300f, 2350f, Standard),
            glide = Track(2300f, 3200f, Glide),
            crossfade = Track(3150f, 3350f, Standard),
            clip = Track(3100f, 3700f, Clip),
            taglineTrack = Track(3550f, 3800f, Decelerate),
        )

        val Compact: LaunchTimeline = LaunchTimeline(
            splitFraction = LaunchGeometry.Compact.splitFraction,
            spineFraction = LaunchGeometry.Compact.spineFraction,
            motion = 3200f,
            hold = 350f,
            fade = 250f,
            warmUpHoldMs = PHONE_WARM_UP_HOLD_MS,
            dot = Track(0f, 210f, Standard),
            // The desktop's 250 / 1150 / 2050 × PHONE_PACE, to the nearest 10 ms.
            trimEnd1Start = 210f,
            split = 970f,
            trimEnd2End = 1730f,
            coralIn = Track(830f, 930f, Standard),
            coralOut = Track(1110f, 1250f, Accelerate),
            retract = Track(1090f, 1980f, Standard),
            glide = Track(1940f, 2690f, Glide),
            crossfade = Track(2650f, 2820f, Standard),
            clip = Track(2610f, 3120f, Clip),
            taglineTrack = null,
        )

        fun of(format: LaunchFormat): LaunchTimeline = when (format) {
            LaunchFormat.Compact -> Compact
            LaunchFormat.Expanded -> Expanded
        }
    }
}

/**
 * The V3 path & clip spec, in the spec's logical px (desktop canvas 1440 × 900, phone 390 × 844). The overlay fits the
 * canvas into the window and draws the lanes in these coordinates; the wordmark is measured at runtime.
 */
class LaunchGeometry private constructor(
    val canvasWidth: Float,
    val canvasHeight: Float,
    val stroke: Float,
    /** The blue (upper) lane: ONE SVG path, start cap → stepped runway → fillet → C arc. */
    val bluePath: String,
    /** The amber (lower) lane, the blue lane's mirror about the split axis (same length). */
    val amberPath: String,
    val splitFraction: Float,
    val spineFraction: Float,
    val splitX: Float,
    val hairlineTop: Float,
    val hairlineBottom: Float,
    val hairlineWidth: Float,
    /** The hero C's centre before it glides (the C arcs' common centre). */
    val heroCx: Float,
    val heroCy: Float,
    /** Newsreader Medium size of "Counterproof". */
    val fontPx: Float,
    /** The wordmark is centred on this x. */
    val wordCenterX: Float,
    /** The wordmark's baseline (the Figma text box top + the font's ascent). */
    val baselineY: Float,
    /** Where the leading band splits blue (above) from amber (below). */
    val midlineY: Float,
    val seam: Float,
    /** Width of the blue-top / amber-bottom leading band of the clip sweep. */
    val band: Float,
    /** "ounterproof" slides in from this many px left of home as the clip sweeps. */
    val ounterShift: Float,
    /** Tagline size; 0 when the format shows no tagline. */
    val taglinePx: Float,
    val taglineTop: Float,
) {
    companion object {
        val Expanded: LaunchGeometry = LaunchGeometry(
            canvasWidth = 1440f,
            canvasHeight = 900f,
            stroke = 20f,
            bluePath = "M40 435 L77.7 435 A10 10 0 0 0 87.7 425 L87.7 355 A40 40 0 0 1 127.7 315 L167.7 315 " +
                "A40 40 0 0 1 207.7 355 L207.7 425 A10 10 0 0 0 217.7 435 L237.7 435 A10 10 0 0 0 247.7 425 " +
                "L247.7 355 A40 40 0 0 1 287.7 315 L327.7 315 A40 40 0 0 1 367.7 355 L367.7 425 A10 10 0 0 0 377.7 435 " +
                "L397.7 435 A10 10 0 0 0 407.7 425 L407.7 355 A40 40 0 0 1 447.7 315 L487.7 315 A40 40 0 0 1 527.7 355 " +
                "L527.7 425 A10 10 0 0 0 537.7 435 L575.5 435 C589.3 435 601.6 426.1 605.9 412.9 " +
                "A120 120 0 0 1 809.2 369.7",
            amberPath = "M40 465 L77.7 465 A40 40 0 0 0 117.7 425 L117.7 355 A10 10 0 0 1 127.7 345 L167.7 345 " +
                "A10 10 0 0 1 177.7 355 L177.7 425 A40 40 0 0 0 217.7 465 L237.7 465 A40 40 0 0 0 277.7 425 " +
                "L277.7 355 A10 10 0 0 1 287.7 345 L327.7 345 A10 10 0 0 1 337.7 355 L337.7 425 A40 40 0 0 0 377.7 465 " +
                "L397.7 465 A40 40 0 0 0 437.7 425 L437.7 355 A10 10 0 0 1 447.7 345 L487.7 345 A10 10 0 0 1 497.7 355 " +
                "L497.7 425 A40 40 0 0 0 537.7 465 L575.5 465 C589.3 465 601.6 473.9 605.9 487.1 " +
                "A120 120 0 0 0 809.2 530.3",
            splitFraction = 0.7945f,
            spineFraction = 0.8228f,
            splitX = 575.5f,
            hairlineTop = 295f,
            hairlineBottom = 505f,
            hairlineWidth = 3f,
            heroCx = 720f,
            heroCy = 450f,
            fontPx = 152f,
            wordCenterX = 720f,
            baselineY = 374f + NewsreaderC.ASCENT_EM * 152f,
            midlineY = 447.1f,
            seam = 4f,
            band = 56f,
            ounterShift = 24f,
            taglinePx = 36f,
            taglineTop = 540.4f,
        )

        val Compact: LaunchGeometry = LaunchGeometry(
            canvasWidth = 390f,
            canvasHeight = 844f,
            stroke = 12f,
            bluePath = "M20 413 L33.8 413 A6 6 0 0 0 39.8 407 L39.8 383 A24 24 0 0 1 63.8 359 L83.8 359 " +
                "A24 24 0 0 1 107.8 383 L107.8 407 A6 6 0 0 0 113.8 413 L127.6 413 C133.2 413 138.1 409.4 139.8 404.1 " +
                "A58 58 0 0 1 238.1 383.2",
            amberPath = "M20 431 L33.8 431 A24 24 0 0 0 57.8 407 L57.8 383 A6 6 0 0 1 63.8 377 L83.8 377 " +
                "A6 6 0 0 1 89.8 383 L89.8 407 A24 24 0 0 0 113.8 431 L127.6 431 C133.2 431 138.1 434.6 139.8 439.9 " +
                "A58 58 0 0 0 238.1 460.8",
            splitFraction = 0.5795f,
            spineFraction = 0.6291f,
            splitX = 127.6f,
            hairlineTop = 347f,
            hairlineBottom = 455f,
            hairlineWidth = 1.8f,
            heroCx = 195f,
            heroCy = 422f,
            fontPx = 56f,
            wordCenterX = 195f,
            baselineY = 401f + NewsreaderC.ASCENT_EM * 56f,
            midlineY = 428.4f,
            seam = 1.5f,
            band = 18f,
            ounterShift = 10f,
            taglinePx = 0f,
            taglineTop = 0f,
        )

        fun of(format: LaunchFormat): LaunchGeometry = when (format) {
            LaunchFormat.Compact -> Compact
            LaunchFormat.Expanded -> Expanded
        }
    }
}

/**
 * Ink metrics of the bundled `newsreader_medium.ttf` (unitsPerEm 2000), in ems: the "C" glyph's bounding box
 * (xMin 93, yMin −22, yMax 1417) and the font's hhea ascent (1470). The text layout gives the C's advance box and
 * baseline; these turn that into the glyph's ink box, which is what the hero C lands on.
 */
internal object NewsreaderC {
    const val ASCENT_EM: Float = 1470f / 2000f
    const val INK_LEFT_EM: Float = 93f / 2000f
    const val INK_TOP_EM: Float = 1417f / 2000f
    const val INK_BOTTOM_EM: Float = -22f / 2000f
}

/** Where (and how big) the hero C ends its glide: its centre and uniform scale, in spec px. */
internal class HeroLanding(val cx: Float, val cy: Float, val scale: Float)

/**
 * Lands the hero C (ink box [heroLeft]..[heroBottom] about centre [heroCx], [heroCy]) on the glyph's ink box: the
 * heights match, and the left and top edges coincide, so the crossfade swaps two shapes on one footprint.
 */
internal fun landHero(
    heroLeft: Float,
    heroTop: Float,
    heroBottom: Float,
    heroCx: Float,
    heroCy: Float,
    glyphLeft: Float,
    glyphTop: Float,
    glyphBottom: Float,
): HeroLanding {
    val scale = (glyphBottom - glyphTop) / (heroBottom - heroTop)
    return HeroLanding(
        cx = glyphLeft - (heroLeft - heroCx) * scale,
        cy = glyphTop - (heroTop - heroCy) * scale,
        scale = scale,
    )
}
