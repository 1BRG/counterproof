package dev.counterproof.app.presentation.components.brand

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import kotlin.math.atan2

/** Which pacing sheet of the V2 launch spec runs: the phone's (Compact width) or the desktop's (Medium and Expanded). */
enum class LaunchFormat { Compact, Expanded }

/**
 * The V2 Pacing timeline (Figma "Counterproof — Adaptive Launch Animation") with Ending B, as pure functions of the
 * elapsed time in milliseconds. Every channel is eased and clamped to `0..1`, and only ever moves one way, so the
 * overlay can sample it in the draw phase with no state of its own.
 *
 * Desktop: armed 0–150 · lockstep 0–550 · split 550–850 (hairline 80/140/80) · hero C 850–1250 · C→slot 1250–1450 ·
 * blue wipe 1250–1740 · amber wipe 1310–1800 · offset snap 1800–1880 · Ending B 1800–1950 · tagline 1800–1950 ·
 * hold to 2300 · fade out 2300–2520.
 *
 * Phone: lockstep 0–380 · split 380–600 (hairline 60/100/60) · form C 600–900 · C→slot 900–1050 · blue wipe 900–1290 ·
 * amber wipe 960–1350 · offset snap at 1350 · Ending B 1350–1500 · hold to 1600 · fade out 1600–1820.
 */
class LaunchTimeline private constructor(
    private val dotsEnd: Long,
    private val lockstepEnd: Long,
    private val splitEnd: Long,
    private val hairlineIn: Long,
    private val hairlineHold: Long,
    private val hairlineOut: Long,
    private val heroEnd: Long,
    private val slotEnd: Long,
    private val blueWipe: LongRange,
    private val amberWipe: LongRange,
    private val snapEnd: Long,
    private val tagline: LongRange?,
    /** When the animation proper (with its Ending B resolve) is complete: the start of the settle hold. */
    val settledAt: Long,
    /** When the hold ends and the overlay starts fading into the live app. */
    val holdEnd: Long,
) {
    /** The fade into the live app, both at the end of the hold and after a skip. */
    val fadeOutMs: Long get() = FADE_OUT_MS

    /** The overlay is gone (fully transparent) from here on. */
    val totalMs: Long get() = holdEnd + FADE_OUT_MS

    /** Armed: the start dots scale 0.6 → 1 and fade in. */
    fun dots(t: Long): Float = ease(t, 0, dotsEnd, FastOutSlowInEasing)

    /** Lockstep: both lanes draw through their 90° steps (trimEnd of the runway). */
    fun lockstep(t: Long): Float = ease(t, 0, lockstepEnd, Standard)

    /** The arms: 0 → 0.35 on the split, 0.35 → 1 while the hero C forms. */
    fun arms(t: Long): Float = if (t < lockstepEnd) {
        0f
    } else if (t < splitEnd) {
        ARMS_AT_SPLIT * ease(t, lockstepEnd, splitEnd, SplitBreak)
    } else {
        ARMS_AT_SPLIT + (1f - ARMS_AT_SPLIT) * ease(t, splitEnd, heroEnd, FastOutSlowInEasing)
    }

    /** The coral split hairline's alpha: in, hold, out. Not monotonic by design: it is a flash. */
    fun hairline(t: Long): Float {
        val inEnd = lockstepEnd + hairlineIn
        val flashEnd = inEnd + hairlineHold
        return when {
            t < lockstepEnd -> 0f
            t < inEnd -> ease(t, lockstepEnd, inEnd, LinearEase)
            t < flashEnd -> 1f
            else -> 1f - ease(t, flashEnd, flashEnd + hairlineOut, LinearEase)
        }
    }

    /** The runway tail retracting into the spine (trimStart 0 → 1, alpha 1 → 0). */
    fun tailRetract(t: Long): Float = ease(t, splitEnd, heroEnd, FastOutSlowInEasing)

    /** The hero C scaling down and moving into the wordmark's C slot. */
    fun slot(t: Long): Float = ease(t, heroEnd, slotEnd, FastOutSlowInEasing)

    /** The hero C hands over to the wordmark's own C as it lands. */
    fun heroFade(t: Long): Float = ease(t, slotEnd - HERO_HANDOFF_LEAD_MS, slotEnd + HERO_HANDOFF_TAIL_MS, FastOutSlowInEasing)

    /** The blue (upper-half) clip wipe, left → right. */
    fun blueWipe(t: Long): Float = ease(t, blueWipe.first, blueWipe.last, Wipe)

    /** The amber (lower-half) clip wipe, 60 ms behind blue. */
    fun amberWipe(t: Long): Float = ease(t, amberWipe.first, amberWipe.last, Wipe)

    /** The amber half's micro-offset snapping home (offset = microOffset · (1 − settle)). */
    fun settle(t: Long): Float = ease(t, amberWipe.last, snapEnd, Snap)

    /** Ending B: both halves' colour → #F4F3F6 and the seam collapses, once amber has landed. */
    fun resolve(t: Long): Float = ease(t, amberWipe.last, amberWipe.last + RESOLVE_MS, FastOutSlowInEasing)

    /** The tagline (desktop only): alpha 0 → 1 and y +8 → 0. Always 0 on the phone. */
    fun tagline(t: Long): Float = tagline?.let { ease(t, it.first, it.last, LinearOutSlowInEasing) } ?: 0f

    /** The whole overlay's alpha: opaque through the hold, then the quick fade into the live app. */
    fun overlayAlpha(t: Long): Float = 1f - ease(t, holdEnd, totalMs, FastOutSlowInEasing)

    companion object {
        const val FADE_OUT_MS: Long = 220
        const val RESOLVE_MS: Long = 150
        const val ARMS_AT_SPLIT: Float = 0.35f
        private const val HERO_HANDOFF_LEAD_MS: Long = 70
        private const val HERO_HANDOFF_TAIL_MS: Long = 50

        private val Standard: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
        private val SplitBreak: Easing = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)
        private val Wipe: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
        private val Snap: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        private val LinearEase: Easing = Easing { it }

        val Expanded: LaunchTimeline = LaunchTimeline(
            dotsEnd = 150,
            lockstepEnd = 550,
            splitEnd = 850,
            hairlineIn = 80,
            hairlineHold = 140,
            hairlineOut = 80,
            heroEnd = 1250,
            slotEnd = 1450,
            blueWipe = 1250L..1740L,
            amberWipe = 1310L..1800L,
            snapEnd = 1880,
            tagline = 1800L..1950L,
            settledAt = 1950,
            holdEnd = 2300,
        )

        val Compact: LaunchTimeline = LaunchTimeline(
            dotsEnd = 100,
            lockstepEnd = 380,
            splitEnd = 600,
            hairlineIn = 60,
            hairlineHold = 100,
            hairlineOut = 60,
            heroEnd = 900,
            slotEnd = 1050,
            blueWipe = 900L..1290L,
            amberWipe = 960L..1350L,
            snapEnd = 1350,
            tagline = null,
            settledAt = 1350,
            holdEnd = 1600,
        )

        fun of(format: LaunchFormat): LaunchTimeline = when (format) {
            LaunchFormat.Compact -> Compact
            LaunchFormat.Expanded -> Expanded
        }

        /** Eased progress of [t] through `start..end`, clamped to `0..1`; a zero-length span is a step at [end]. */
        private fun ease(t: Long, start: Long, end: Long, easing: Easing): Float {
            if (end <= start) return if (t >= end) 1f else 0f
            val linear = ((t - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
            return easing.transform(linear).coerceIn(0f, 1f)
        }
    }
}

/**
 * The V2 "Compose Path & Clip Spec", in the spec's logical px (desktop canvas 1440 × 900, phone 390 × 823). The
 * overlay fits the canvas into the window and draws everything in these coordinates.
 */
class LaunchGeometry private constructor(
    val canvasWidth: Float,
    val canvasHeight: Float,
    val stroke: Float,
    val dotRadius: Float,
    /** Runway vertices `x0, y0, x1, y1, …` of the blue (upper) lane, ending on the split line. */
    val blueRunway: FloatArray,
    /** Runway vertices of the amber (lower) lane, ending on the split line. */
    val amberRunway: FloatArray,
    val splitX: Float,
    val hairlineHalfHeight: Float,
    val hairlineWidth: Float,
    val heroCx: Float,
    val heroCy: Float,
    val heroRadius: Float,
    val wordLeft: Float,
    val wordTop: Float,
    val wordWidth: Float,
    val fontPx: Float,
    val slotCx: Float,
    val slotCy: Float,
    val slotScale: Float,
    val midlineY: Float,
    val seam: Float,
    val microOffset: Float,
    val taglinePx: Float,
    val taglineTop: Float,
) {
    /** Where the blue lane meets the split line, in degrees clockwise from +x about the hero C centre (≈ 192°). */
    val blueArmStart: Float get() = angleTo(blueRunway[blueRunway.size - 2], blueRunway[blueRunway.size - 1])

    /** Blue sweeps clockwise up and over to the upper terminal (318°). */
    val blueArmSweep: Float get() = (360f - TERMINAL_DEGREES) - blueArmStart

    /** Where the amber lane meets the split line (≈ 168°). */
    val amberArmStart: Float get() = angleTo(amberRunway[amberRunway.size - 2], amberRunway[amberRunway.size - 1])

    /** Amber sweeps counter-clockwise down and under to the lower terminal (42°). */
    val amberArmSweep: Float get() = TERMINAL_DEGREES - amberArmStart

    private fun angleTo(x: Float, y: Float): Float {
        val degrees = (atan2((y - heroCy).toDouble(), (x - heroCx).toDouble()) * 180.0 / kotlin.math.PI).toFloat()
        return if (degrees < 0f) degrees + 360f else degrees
    }

    companion object {
        /** The arms end on the open side of the C, at ±42° from the +x axis (terminals 318° / 42°). */
        const val TERMINAL_DEGREES: Float = 42f

        val Expanded: LaunchGeometry = LaunchGeometry(
            canvasWidth = 1440f,
            canvasHeight = 900f,
            stroke = 28f,
            dotRadius = 17.4f,
            blueRunway = floatArrayOf(
                96f, 419f, 130f, 419f, 130f, 364f, 231f, 364f, 231f, 419f, 265f, 419f, 265f, 364f,
                366f, 364f, 366f, 419f, 400f, 419f, 400f, 364f, 501f, 364f, 501f, 419f, 602.2f, 419f,
            ),
            amberRunway = floatArrayOf(
                96f, 461f, 172f, 461f, 172f, 406f, 189f, 406f, 189f, 461f, 307f, 461f, 307f, 406f,
                324f, 406f, 324f, 461f, 442f, 461f, 442f, 406f, 459f, 406f, 459f, 461f, 602.2f, 461f,
            ),
            splitX = 602.2f,
            hairlineHalfHeight = 136.5f,
            hairlineWidth = 4f,
            heroCx = 700f,
            heroCy = 440f,
            heroRadius = 100f,
            wordLeft = 237f,
            wordTop = 363.7f,
            wordWidth = 966f,
            fontPx = 152f,
            slotCx = 301f,
            slotCy = 420f,
            slotScale = 0.488f,
            midlineY = 436.8f,
            seam = 4f,
            microOffset = 3f,
            taglinePx = 36f,
            taglineTop = 530f,
        )

        val Compact: LaunchGeometry = LaunchGeometry(
            canvasWidth = 390f,
            canvasHeight = 823f,
            stroke = 12f,
            dotRadius = 7.5f,
            blueRunway = floatArrayOf(40f, 390.5f, 82.6f, 390.5f, 82.6f, 365.5f, 127.6f, 365.5f, 127.6f, 390.5f, 199f, 390.5f),
            amberRunway = floatArrayOf(40f, 409.5f, 101.6f, 409.5f, 101.6f, 384.5f, 108.6f, 384.5f, 108.6f, 409.5f, 199f, 409.5f),
            splitX = 199f,
            hairlineHalfHeight = 63f,
            hairlineWidth = 2f,
            heroCx = 244f,
            heroCy = 400f,
            heroRadius = 46f,
            wordLeft = 48.5f,
            wordTop = 382.1f,
            wordWidth = 293f,
            fontPx = 48f,
            slotCx = 68.3f,
            slotCy = 400f,
            slotScale = 0.326f,
            midlineY = 405.7f,
            seam = 1.5f,
            microOffset = 1f,
            taglinePx = 0f,
            taglineTop = 0f,
        )

        fun of(format: LaunchFormat): LaunchGeometry = when (format) {
            LaunchFormat.Compact -> Compact
            LaunchFormat.Expanded -> Expanded
        }
    }
}
