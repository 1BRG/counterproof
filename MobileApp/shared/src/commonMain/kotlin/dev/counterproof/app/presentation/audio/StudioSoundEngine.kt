package dev.counterproof.app.presentation.audio

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The studio's sound cues. Nine disciplined cues and nothing else: navigation, chips, copy, hover, raw fuzzing and
 * ordinary playback stay silent. Call from the main thread; rendering and output happen off it.
 *
 * Composables reach it through [LocalStudioSound], which defaults to [NoOpStudioSound]: previews, headless UI tests and
 * store screenshots never open an audio device. Only the real entry points provide a platform engine.
 */
interface StudioSoundEngine {
    /** Whether cues play (the persisted "Sound effects" setting). */
    val enabled: Boolean

    fun setEnabled(enabled: Boolean)

    /** Plays [cue] unless sound is off or the cue's rate limit drops it. */
    fun play(cue: StudioCue)

    /** Plays [cue] only the first time [key] is seen in this process (a seal that must not replay on recomposition). */
    fun playOnce(key: String, cue: StudioCue)

    /** Silences every voice now (the launch overlay was skipped). */
    fun stopAll()

    /** Closes the audio device for good. */
    fun release()

    // ── The nine cues ──

    fun launchBeat(beat: LaunchBeat) = play(StudioCue.Launch(beat))

    fun faderDetent(value: Long, isZero: Boolean = value == 0L) = play(StudioCue.faderDetent(value, isZero))

    fun faderPreset(pattern: PresetShape) = play(StudioCue.FaderPreset(pattern))

    fun testCloseness(closeness01: Float) = play(StudioCue.testCloseness(closeness01))

    fun counterexampleLock(underPar: Boolean) = play(StudioCue.CounterexampleLock(underPar))

    fun shrinkStep(progress01: Float) = play(StudioCue.shrinkStep(progress01))

    fun shrinkOptimalLock() = play(StudioCue.ShrinkOptimalLock)

    fun traceDivergence() = play(StudioCue.TraceDivergence)

    fun rulingCommit(isSweepComplete: Boolean) = play(StudioCue.RulingCommit(isSweepComplete))

    fun proofSeal(ratingDelta: Int) = play(StudioCue.proofSeal(ratingDelta))

    fun aiTelemetry(stage: AiStage) = play(StudioCue.AiTelemetry(stage))
}

/** Silence: the default everywhere a real engine is not provided. */
object NoOpStudioSound : StudioSoundEngine {
    override val enabled: Boolean get() = false

    override fun setEnabled(enabled: Boolean) = Unit

    override fun play(cue: StudioCue) = Unit

    override fun playOnce(key: String, cue: StudioCue) = Unit

    override fun stopAll() = Unit

    override fun release() = Unit
}

/** The app's [StudioSoundEngine]; [NoOpStudioSound] unless the root provides a platform engine. */
val LocalStudioSound = staticCompositionLocalOf<StudioSoundEngine> { NoOpStudioSound }

/**
 * Per-cue minimum spacing, so a fast drag or a fast reduction never machine-guns: fader detents 35 ms apart, shrink
 * steps 55 ms, AI telemetry 60 ms, trace divergence 90 ms, and any other cue repeated within 30 ms is a double trigger.
 * Each cue kind has its own clock. Not thread-safe (main thread only).
 */
class CueRateLimiter {
    private val last = HashMap<String, Long>()

    fun allow(cue: StudioCue, nowMs: Long): Boolean {
        val key = cue::class.simpleName ?: return true
        val previous = last[key]
        if (previous != null && nowMs - previous < minIntervalMs(cue)) return false
        last[key] = nowMs
        return true
    }

    fun reset() = last.clear()

    companion object {
        fun minIntervalMs(cue: StudioCue): Long = when (cue) {
            is StudioCue.FaderDetent -> 35
            is StudioCue.ShrinkStep -> 55
            is StudioCue.AiTelemetry -> 60
            StudioCue.TraceDivergence -> 90
            else -> 30
        }
    }
}
