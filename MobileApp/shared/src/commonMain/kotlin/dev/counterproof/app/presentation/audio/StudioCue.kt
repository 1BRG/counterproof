package dev.counterproof.app.presentation.audio

import kotlin.math.abs
import kotlin.math.roundToInt

/** The V3 launch choreography's audible beats, in timeline order. */
enum class LaunchBeat { Armed, Split, HeroComplete, Settled }

/** The silhouette a one-tap input preset traces with its micro-ticks. */
enum class PresetShape {
    Flat,
    Rising,
    Falling,
    Peak,
    Valley,
    Scatter,
    ;

    companion object {
        /** Guesses a preset's silhouette from its id or label (`all-equal`, `sorted-up`, `Organ pipe` …). */
        fun of(presetId: String): PresetShape {
            val text = presetId.lowercase()
            val words = text.split(NON_WORD).filter { it.isNotEmpty() }.toSet()
            fun any(vararg w: String) = w.any { it in words }
            return when {
                any("equal", "same", "constant", "flat", "uniform") -> Flat
                any("organ", "pipe", "peak", "mountain") -> Peak
                any("valley") -> Valley
                any("down", "desc", "descending", "decreasing", "reverse", "reversed") || '↓' in text -> Falling
                any("up", "asc", "ascending", "increasing", "sorted") || '↑' in text -> Rising
                else -> Scatter
            }
        }

        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    }
}

/** The AI Lab Bug Hunter's strategy stages, each with its own quiet pentatonic note. */
enum class AiStage { Plan, Probe, Run, Shrink, Prove }

/**
 * One sound cue, already quantized: equal cues render identical PCM, so [StudioSynth] memoizes them by equality. Build
 * them through the companion factories, which clamp and quantize the raw UI values.
 */
sealed interface StudioCue {
    data class Launch(val beat: LaunchBeat) : StudioCue

    /** A fader detent: [step] is the value clamped to -10..10; [isZero] is the zero-crossing notch. */
    data class FaderDetent(val step: Int, val isZero: Boolean) : StudioCue

    data class FaderPreset(val shape: PresetShape) : StudioCue

    /** A test run's closeness in whole percent, 0..99. */
    data class TestCloseness(val percent: Int) : StudioCue

    data class CounterexampleLock(val underPar: Boolean) : StudioCue

    /** One reduction step; [percent] is the reduction's progress in steps of 5. */
    data class ShrinkStep(val percent: Int) : StudioCue

    data object ShrinkOptimalLock : StudioCue

    data object TraceDivergence : StudioCue

    data class RulingCommit(val isSweepComplete: Boolean) : StudioCue

    /** The seal: [ticks] escapement ticks (6..9) that climb when [rising]. */
    data class ProofSeal(val ticks: Int, val rising: Boolean) : StudioCue

    data class AiTelemetry(val stage: AiStage) : StudioCue

    companion object {
        fun faderDetent(value: Long, isZero: Boolean = value == 0L): StudioCue = FaderDetent(value.coerceIn(-10L, 10L).toInt(), isZero)

        fun testCloseness(closeness01: Float): StudioCue = TestCloseness(if (closeness01.isNaN()) 0 else (closeness01 * 100f).toInt().coerceIn(0, 99))

        fun shrinkStep(progress01: Float): StudioCue {
            val p = if (progress01.isNaN()) 0f else progress01.coerceIn(0f, 1f)
            return ShrinkStep((p * 20f).roundToInt() * 5)
        }

        fun proofSeal(ratingDelta: Int): StudioCue = ProofSeal(ticks = (MIN_SEAL_TICKS + abs(ratingDelta) / 10).coerceIn(MIN_SEAL_TICKS, MAX_SEAL_TICKS), rising = ratingDelta > 0)

        const val MIN_SEAL_TICKS = 6
        const val MAX_SEAL_TICKS = 9
    }
}
