package dev.counterproof.app.presentation.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/** Notes of the D major 9 / D pentatonic anchor every cue is tuned to (Hz). */
object StudioPitch {
    const val A3 = 220.00f
    const val D4 = 293.66f
    const val E4 = 329.63f
    const val F_SHARP4 = 369.99f
    const val G4 = 392.00f
    const val A4 = 440.00f
    const val B4 = 493.88f
    const val D5 = 587.33f
    const val E5 = 659.25f
    const val F_SHARP5 = 739.99f
    const val D6 = 1174.66f
}

/**
 * The studio's procedural micro-synth: renders each [StudioCue] to 48 kHz, 16-bit, stereo-interleaved (`L, R`) PCM.
 *
 * Every voice has a raised-cosine attack and an exponential decay (no clicks at either end), the mix goes through a
 * gentle `tanh(x · 0.85)` soft clip, and each cue is then normalized to its own peak — never above [PEAK_CEILING]
 * (-6 dBFS). Cues are memoized by equality (they are quantized by their factories), so a repeated cue costs a map
 * lookup. Not thread-safe: one [StudioSynth] belongs to one audio thread.
 */
class StudioSynth {
    private val cache = HashMap<StudioCue, ShortArray>()

    /** The cue's PCM (memoized). */
    fun render(cue: StudioCue): ShortArray {
        cache[cue]?.let { return it }
        if (cache.size >= MAX_CACHED) cache.clear()
        return synthesize(cue).also { cache[cue] = it }
    }

    /** The cue's PCM, synthesized afresh. */
    fun synthesize(cue: StudioCue): ShortArray = when (cue) {
        is StudioCue.Launch -> launchBeat(cue.beat)
        is StudioCue.FaderDetent -> faderDetent(cue.step, cue.isZero)
        is StudioCue.FaderPreset -> faderPreset(cue.shape)
        is StudioCue.TestCloseness -> testCloseness(cue.percent / 100f)
        is StudioCue.CounterexampleLock -> counterexampleLock(cue.underPar)
        is StudioCue.ShrinkStep -> shrinkStep(cue.percent / 100f)
        StudioCue.ShrinkOptimalLock -> shrinkOptimalLock()
        StudioCue.TraceDivergence -> traceDivergence()
        is StudioCue.RulingCommit -> rulingCommit(cue.isSweepComplete)
        is StudioCue.ProofSeal -> proofSeal(cue.ticks, cue.rising)
        is StudioCue.AiTelemetry -> aiTelemetry(cue.stage)
    }

    // ── 1. Launch beats ─────────────────────────────────────────────────────────

    private fun launchBeat(beat: LaunchBeat): ShortArray = when (beat) {
        LaunchBeat.Armed -> mix(220f, peak = dbfs(-18f)) {
            add(tone(StudioPitch.D4, attackMs = 3f, decayMs = 150f, partials = SOFT))
            add(noise(40f, Biquad.lowPass(600f)), gain = 0.12f)
        }

        LaunchBeat.Split -> mix(560f, peak = USER_PEAK) {
            add(noise(3f, Biquad.highPass(2800f)), gain = 0.55f)
            add(tone(StudioPitch.D4, attackMs = 2f, decayMs = 380f, endFreq = StudioPitch.A4, glideMs = 120f, modRatio = 2f, modIndex = 0.6f, modIndexEnd = 0f, modMs = 160f), atMs = 2f, pan = -0.35f, gain = 0.6f)
            add(tone(StudioPitch.D4, attackMs = 2f, decayMs = 380f, modRatio = 2f, modIndex = 0.6f, modIndexEnd = 0f, modMs = 160f), atMs = 2f, pan = 0.35f, gain = 0.6f)
        }

        LaunchBeat.HeroComplete -> mix(640f, peak = 0.3f) {
            add(tone(StudioPitch.E5, attackMs = 60f, decayMs = 380f, partials = BLOOM))
        }

        LaunchBeat.Settled -> mix(20f, peak = dbfs(-14f)) {
            add(noise(2f, Biquad.bandPass(1800f, q = 4f)))
        }
    }

    // ── 2. Fader detents and presets ────────────────────────────────────────────

    private fun faderDetent(step: Int, isZero: Boolean): ShortArray = if (isZero) {
        mix(70f, peak = 0.4f) {
            add(tone(260f, attackMs = 1.5f, decayMs = 30f, endFreq = 130f, glideMs = 18f, partials = SOFT))
            add(noise(4f, Biquad.lowPass(800f)), gain = 0.7f)
        }
    } else {
        val freq = 620f * 2.0.pow(step.coerceIn(-10, 10) / 24.0).toFloat()
        mix(30f, peak = 0.28f) {
            add(tone(freq, attackMs = 1.5f, decayMs = 12f))
            add(noise(2f, Biquad.bandPass(2400f, q = 2f)), gain = 0.45f)
        }
    }

    private fun faderPreset(shape: PresetShape): ShortArray {
        val notes = when (shape) {
            PresetShape.Flat -> floatArrayOf(StudioPitch.A4, StudioPitch.A4, StudioPitch.A4)
            PresetShape.Rising -> floatArrayOf(StudioPitch.D4, StudioPitch.F_SHARP4, StudioPitch.A4)
            PresetShape.Falling -> floatArrayOf(StudioPitch.A4, StudioPitch.F_SHARP4, StudioPitch.D4)
            PresetShape.Peak -> floatArrayOf(StudioPitch.D4, StudioPitch.A4, StudioPitch.D4)
            PresetShape.Valley -> floatArrayOf(StudioPitch.A4, StudioPitch.D4, StudioPitch.A4)
            PresetShape.Scatter -> floatArrayOf(StudioPitch.D4, StudioPitch.A4, StudioPitch.E4, StudioPitch.F_SHARP4)
        }
        return mix(notes.size * PRESET_SPACING_MS + 70f, peak = 0.3f) {
            notes.forEachIndexed { i, f ->
                val at = i * PRESET_SPACING_MS
                add(tone(f, attackMs = 1.5f, decayMs = 40f, partials = SOFT), atMs = at, pan = (i - (notes.size - 1) / 2f) * 0.12f)
                add(noise(2f, Biquad.bandPass(2400f, q = 2f)), atMs = at, gain = 0.25f)
            }
        }
    }

    // ── 3. Test closeness: cold → warm → near miss ──────────────────────────────

    private fun testCloseness(c: Float): ShortArray = when {
        c < 0.40f -> mix(150f, peak = 0.25f) {
            add(tone(StudioPitch.A3, attackMs = 3f, decayMs = 90f, partials = WARM, lowPassHz = 550f))
        }

        c < 0.85f -> {
            val t = ((c - 0.40f) / 0.44f).coerceIn(0f, 1f)
            val note = WARM_LADDER[min((t * WARM_LADDER.size).toInt(), WARM_LADDER.size - 1)]
            mix(260f, peak = 0.32f) {
                add(tone(note, attackMs = 3f, decayMs = 160f, partials = WARM, lowPassHz = 900f + 900f * t))
            }
        }

        else -> mix(400f, peak = 0.38f) {
            add(tone(StudioPitch.D4, attackMs = 3f, decayMs = 240f, partials = SOFT, modRatio = 1f, modIndex = 0.45f, modIndexEnd = 0f, modMs = 120f), pan = -0.12f)
            add(tone(StudioPitch.G4, attackMs = 3f, decayMs = 240f, partials = SOFT, modRatio = 1f, modIndex = 0.45f, modIndexEnd = 0f, modMs = 120f), atMs = 18f, pan = 0.12f)
        }
    }

    // ── 4. Counterexample lock ──────────────────────────────────────────────────

    private fun counterexampleLock(underPar: Boolean): ShortArray = mix(820f, peak = USER_PEAK) {
        add(noise(4f, Biquad.bandPass(2200f, q = 2f)), gain = 0.55f)
        add(tone(110f, attackMs = 1.5f, decayMs = 25f), gain = 0.7f)
        add(tone(StudioPitch.D4, attackMs = 3f, decayMs = 480f, partials = SOFT), gain = 0.5f)
        add(tone(StudioPitch.A4, attackMs = 3f, decayMs = 480f, partials = SOFT), atMs = 24f, pan = -0.3f, gain = 0.42f)
        add(tone(StudioPitch.E5, attackMs = 3f, decayMs = 480f), atMs = 52f, pan = 0.3f, gain = 0.36f)
        add(tone(StudioPitch.F_SHARP5, attackMs = 3f, decayMs = 480f), atMs = 90f, gain = 0.12f)
        if (underPar) add(tone(StudioPitch.D6, attackMs = 2f, decayMs = 200f), atMs = 80f, pan = 0.15f, gain = 0.1f)
    }

    // ── 5. Acoustic compression ─────────────────────────────────────────────────

    private fun shrinkStep(progress: Float): ShortArray {
        val p = progress.coerceIn(0f, 1f)
        val note = SHRINK_LADDER[(p * (SHRINK_LADDER.size - 1)).roundToInt()]
        val decay = 55f - 33f * p
        return mix(decay * 1.6f + 10f, peak = 0.33f) {
            add(tone(note, attackMs = 1.5f, decayMs = decay, modRatio = 2.76f, modIndex = 1.8f, modIndexEnd = 0f, modMs = decay))
            add(noise(1.5f, Biquad.bandPass(3000f, q = 2f)), gain = 0.2f)
        }
    }

    private fun shrinkOptimalLock(): ShortArray = mix(400f, peak = 0.4f) {
        add(tone(StudioPitch.A4, attackMs = 3f, decayMs = 220f, partials = GLASS, modRatio = 3.5f, modIndex = 0.3f, modIndexEnd = 0f, modMs = 80f), pan = -0.15f)
        add(tone(StudioPitch.D5, attackMs = 3f, decayMs = 220f, partials = GLASS, modRatio = 3.5f, modIndex = 0.3f, modIndexEnd = 0f, modMs = 80f), atMs = 28f, pan = 0.15f)
    }

    // ── 6. Trace divergence ─────────────────────────────────────────────────────

    private fun traceDivergence(): ShortArray = mix(95f, peak = 0.38f) {
        add(noise(3f, Biquad.bandPass(3000f, q = 2f)), gain = 0.55f)
        add(tone(StudioPitch.E5, attackMs = 2f, decayMs = 50f), pan = -0.45f, gain = 0.5f)
        add(tone(StudioPitch.A4, attackMs = 2f, decayMs = 50f), atMs = 12f, pan = 0.45f, gain = 0.5f)
    }

    // ── 7. Ruling commit ────────────────────────────────────────────────────────

    private fun rulingCommit(isSweepComplete: Boolean): ShortArray = if (isSweepComplete) {
        mix(340f, peak = 0.38f) {
            add(tone(StudioPitch.A4, attackMs = 3f, decayMs = 180f, partials = SOFT), pan = -0.1f)
            add(tone(StudioPitch.D5, attackMs = 3f, decayMs = 180f, partials = SOFT), atMs = 35f, pan = 0.1f)
        }
    } else {
        mix(200f, peak = 0.42f) {
            add(tone(190f, attackMs = 1.5f, decayMs = 60f, endFreq = 95f, glideMs = 28f, partials = SOFT), gain = 0.8f)
            add(noise(3f, Biquad.lowPass(1200f)), gain = 0.35f)
            add(tone(StudioPitch.A4, attackMs = 3f, decayMs = 95f, partials = SOFT), atMs = 30f, gain = 0.45f)
        }
    }

    // ── 8. Proof seal ───────────────────────────────────────────────────────────

    private fun proofSeal(ticks: Int, rising: Boolean): ShortArray {
        val n = ticks.coerceIn(StudioCue.MIN_SEAL_TICKS, StudioCue.MAX_SEAL_TICKS)
        // Ease-out spacing: the escapement slows from 30 ms to 85 ms between ticks, then the stamp lands.
        val tickAt = FloatArray(n)
        var t = 0f
        for (i in 0 until n) {
            tickAt[i] = t
            val u = i / (n - 1f)
            t += 30f + 55f * (1f - (1f - u) * (1f - u))
        }
        val stampAt = t
        return mix(stampAt + 520f, peak = USER_PEAK) {
            for (i in 0 until n) {
                val f = 1200f + if (rising) 15f * i else 0f
                add(tone(f, attackMs = 1.5f, decayMs = 10f), atMs = tickAt[i], gain = 0.3f)
                add(noise(2f, Biquad.bandPass(2400f, q = 2f)), atMs = tickAt[i], gain = 0.35f)
            }
            add(tone(165f, attackMs = 1.5f, decayMs = 120f, endFreq = 62f, glideMs = 45f, partials = SOFT), atMs = stampAt, gain = 0.9f)
            add(noise(30f, Biquad.lowPass(400f)), atMs = stampAt, gain = 0.45f)
            add(tone(StudioPitch.D4, attackMs = 3f, decayMs = 280f), atMs = stampAt + 10f, gain = 0.3f)
            add(tone(StudioPitch.A4, attackMs = 3f, decayMs = 280f), atMs = stampAt + 10f, pan = -0.2f, gain = 0.24f)
            add(tone(StudioPitch.F_SHARP5, attackMs = 3f, decayMs = 280f), atMs = stampAt + 10f, pan = 0.2f, gain = 0.12f)
        }
    }

    // ── 9. AI telemetry ─────────────────────────────────────────────────────────

    private fun aiTelemetry(stage: AiStage): ShortArray {
        val note = when (stage) {
            AiStage.Plan -> StudioPitch.D4
            AiStage.Probe -> StudioPitch.E4
            AiStage.Run -> StudioPitch.F_SHARP4
            AiStage.Shrink -> StudioPitch.A4
            AiStage.Prove -> StudioPitch.D5
        }
        return mix(120f, peak = USER_PEAK * dbToGain(AI_ATTENUATION_DB)) {
            add(tone(note, attackMs = 3f, decayMs = 70f, partials = SOFT))
        }
    }

    // ── DSP ─────────────────────────────────────────────────────────────────────

    /** A stereo bus [lengthMs] long that mono voices are panned into; rendered to PCM normalized to [peak]. */
    private class Bus(lengthMs: Float) {
        val left = FloatArray(frames(lengthMs))
        val right = FloatArray(left.size)

        /** Adds [voice] at [atMs] with an equal-power [pan] (-1 left .. 1 right). */
        fun add(voice: FloatArray, atMs: Float = 0f, pan: Float = 0f, gain: Float = 1f) {
            val start = frames(atMs)
            val angle = (pan.coerceIn(-1f, 1f) + 1f) * (PI / 4).toFloat()
            val gl = cos(angle) * gain
            val gr = sin(angle) * gain
            val end = min(voice.size, left.size - start)
            for (i in 0 until end) {
                left[start + i] += voice[i] * gl
                right[start + i] += voice[i] * gr
            }
        }
    }

    private inline fun mix(lengthMs: Float, peak: Float, build: Bus.() -> Unit): ShortArray {
        val bus = Bus(lengthMs).apply(build)
        val n = bus.left.size
        var max = 0f
        for (i in 0 until n) {
            bus.left[i] = tanh(bus.left[i] * SOFT_CLIP_DRIVE)
            bus.right[i] = tanh(bus.right[i] * SOFT_CLIP_DRIVE)
            max = max(max, max(abs(bus.left[i]), abs(bus.right[i])))
        }
        val target = min(peak, PEAK_CEILING)
        val scale = if (max > 0f) target / max * Short.MAX_VALUE else 0f
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            out[2 * i] = (bus.left[i] * scale).roundToInt().toShort()
            out[2 * i + 1] = (bus.right[i] * scale).roundToInt().toShort()
        }
        return out
    }

    /**
     * One mono voice, peak ≈ 1: [partials] (relative amplitudes of harmonics 1, 2, 3 …) at [freq], gliding
     * exponentially to [endFreq] over [glideMs]; optional 2-op FM ([modRatio], index [modIndex] → [modIndexEnd] over
     * [modMs]) and a one-pole low-pass at [lowPassHz]. Raised-cosine attack, exponential decay to -60 dB at 1.5 ×
     * [decayMs], and a short cosine tail so the cut is silent.
     */
    private fun tone(
        freq: Float,
        attackMs: Float,
        decayMs: Float,
        endFreq: Float = freq,
        glideMs: Float = 0f,
        partials: FloatArray = PURE,
        modRatio: Float = 0f,
        modIndex: Float = 0f,
        modIndexEnd: Float = modIndex,
        modMs: Float = decayMs,
        lowPassHz: Float = 0f,
    ): FloatArray {
        val attack = max(1, frames(attackMs))
        val total = attack + frames(decayMs * 1.5f)
        val decayRate = 4.6f / max(1f, decayMs * SAMPLE_RATE / 1000f)
        val glideFrames = frames(glideMs)
        val modFrames = max(1, frames(modMs))
        val ratio = endFreq / freq
        val out = FloatArray(total)
        val phases = DoubleArray(partials.size)
        var modPhase = 0.0
        var lp = 0f
        val lpCoef = if (lowPassHz > 0f) 1f - exp(-2f * PI.toFloat() * lowPassHz / SAMPLE_RATE) else 1f
        var norm = 0f
        for (p in partials) norm += abs(p)
        for (i in 0 until total) {
            val f = if (glideFrames > 0 && ratio != 1f) freq * ratio.pow(min(1f, i.toFloat() / glideFrames)) else freq
            val index = modIndex + (modIndexEnd - modIndex) * min(1f, i.toFloat() / modFrames)
            val mod = if (modRatio > 0f && index != 0f) index * sin(modPhase) else 0.0
            modPhase += TWO_PI * f * modRatio / SAMPLE_RATE
            var s = 0.0
            for (k in partials.indices) {
                s += partials[k] * sin(phases[k] + mod * (k + 1))
                phases[k] += TWO_PI * f * (k + 1) / SAMPLE_RATE
            }
            var x = (s / norm).toFloat()
            if (lowPassHz > 0f) {
                lp += lpCoef * (x - lp)
                x = lp
            }
            out[i] = x * envelope(i, attack, decayRate, total)
        }
        return normalized(out)
    }

    /** A filtered noise burst [ms] long (deterministic), peak 1: a click, a thud or a breath. */
    private fun noise(ms: Float, filter: Biquad): FloatArray {
        val attack = max(1, frames(0.4f))
        val total = attack + frames(ms * 1.5f) + frames(4f)
        val decayRate = 4.6f / max(1f, ms * SAMPLE_RATE / 1000f)
        var seed = 0x2545F491
        val out = FloatArray(total)
        for (i in 0 until total) {
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val white = (seed and 0xFFFF) / 32768f - 1f
            out[i] = filter.process(white) * envelope(i, attack, decayRate, total)
        }
        return normalized(out)
    }

    private fun envelope(i: Int, attack: Int, decayRate: Float, total: Int): Float {
        val a = if (i < attack) 0.5f - 0.5f * cos(PI.toFloat() * i / attack) else 1f
        val d = if (i < attack) 1f else exp(-decayRate * (i - attack))
        val tail = total - i
        val t = if (tail < TAIL_FRAMES) 0.5f - 0.5f * cos(PI.toFloat() * tail / TAIL_FRAMES) else 1f
        return a * d * t
    }

    private fun normalized(x: FloatArray): FloatArray {
        var peak = 0f
        for (v in x) peak = max(peak, abs(v))
        if (peak > 0f) for (i in x.indices) x[i] /= peak
        return x
    }

    /** An RBJ-cookbook biquad. */
    private class Biquad(val b0: Float, val b1: Float, val b2: Float, val a1: Float, val a2: Float) {
        private var x1 = 0f
        private var x2 = 0f
        private var y1 = 0f
        private var y2 = 0f

        fun process(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }

        companion object {
            private fun of(hz: Float, q: Float, kind: Int): Biquad {
                val w = 2.0 * PI * hz / SAMPLE_RATE
                val alpha = sin(w) / (2.0 * q)
                val c = cos(w)
                val a0 = 1.0 + alpha
                val (b0, b1, b2) = when (kind) {
                    LOW -> Triple((1 - c) / 2, 1 - c, (1 - c) / 2)
                    HIGH -> Triple((1 + c) / 2, -(1 + c), (1 + c) / 2)
                    else -> Triple(alpha, 0.0, -alpha)
                }
                return Biquad((b0 / a0).toFloat(), (b1 / a0).toFloat(), (b2 / a0).toFloat(), (-2 * c / a0).toFloat(), ((1 - alpha) / a0).toFloat())
            }

            fun lowPass(hz: Float, q: Float = 0.707f) = of(hz, q, LOW)

            fun highPass(hz: Float, q: Float = 0.707f) = of(hz, q, HIGH)

            fun bandPass(hz: Float, q: Float = 1f) = of(hz, q, BAND)

            private const val LOW = 0
            private const val HIGH = 1
            private const val BAND = 2
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val CHANNELS = 2

        /** -6 dBFS: no cue ever peaks above this. */
        const val PEAK_CEILING = 0.5f

        /** The loudest user cues (≈ -6.9 dBFS). */
        private const val USER_PEAK = 0.45f

        /** The AI Lab's telemetry sits this far below the user's own cues. */
        const val AI_ATTENUATION_DB = -14f

        private const val SOFT_CLIP_DRIVE = 0.85f
        private const val PRESET_SPACING_MS = 22f
        private const val MAX_CACHED = 96
        private const val TAIL_FRAMES = 96
        private const val TWO_PI = 2.0 * PI

        private val PURE = floatArrayOf(1f)
        private val SOFT = floatArrayOf(1f, 0.18f, 0.05f)
        private val WARM = floatArrayOf(1f, 0.45f, 0.25f, 0.12f)
        private val BLOOM = floatArrayOf(1f, 0.22f, 0f, 0.06f)
        private val GLASS = floatArrayOf(1f, 0.12f, 0.06f, 0f, 0.03f)

        private val WARM_LADDER = floatArrayOf(StudioPitch.D4, StudioPitch.E4, StudioPitch.F_SHARP4, StudioPitch.A4)
        private val SHRINK_LADDER = floatArrayOf(StudioPitch.D4, StudioPitch.E4, StudioPitch.F_SHARP4, StudioPitch.A4, StudioPitch.B4, StudioPitch.D5)

        fun frames(ms: Float): Int = (ms * SAMPLE_RATE / 1000f).roundToInt().coerceAtLeast(0)

        fun dbToGain(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

        private fun dbfs(db: Float): Float = dbToGain(db)
    }
}
