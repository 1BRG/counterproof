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
 * Every pitched sound is one warm harmonic [voice] — felt mallet, soft wood, Rhodes glass — never a bare sine: a
 * fundamental with a soft 2nd and a whisper of a 3rd harmonic that fade faster than it, through a low-pass whose cutoff
 * closes as the note decays. Onsets are at least [MIN_ATTACK_MS] (no digital click) and every tail ends in a cosine
 * fade (no note stops dead). Melodic and confirm cues then pass through [applyWarmRoom], two quiet low-passed early
 * reflections. The mix goes through a gentle `tanh(x · 0.85)` soft clip and is normalized to the cue's own peak —
 * never above [PEAK_CEILING] (-6 dBFS). Cues are memoized by equality (they are quantized by their factories), so a
 * repeated cue costs a map lookup. Not thread-safe: one [StudioSynth] belongs to one audio thread.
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

    // ── 1. Launch beats: one musical arc ─────────────────────────────────────────

    private fun launchBeat(beat: LaunchBeat): ShortArray = when (beat) {
        // A gentle warm swell: the bench powers up.
        LaunchBeat.Armed -> mix(peak = dbfs(-16f), room = true) {
            add(voice(StudioPitch.D4, attackMs = 40f, decayMs = 150f, brightHz = 1200f, darkHz = 450f))
            add(noise(60f, Biquad.lowPass(600f), attackMs = 30f), gain = 0.08f)
        }

        // A woody snap, then the lanes part: a silky legato glide D4 → A4 on the left while the right holds D4.
        LaunchBeat.Split -> mix(peak = USER_PEAK, room = true) {
            add(woodClick(1200f, ms = 4f), gain = 0.4f)
            add(voice(StudioPitch.D4, decayMs = 280f, endFreq = StudioPitch.A4, glideMs = 140f, brightHz = 1800f, darkHz = 600f), atMs = 3f, pan = -0.35f, gain = 0.6f)
            add(voice(StudioPitch.D4, decayMs = 280f, brightHz = 1800f, darkHz = 600f), atMs = 3f, pan = 0.35f, gain = 0.6f)
        }

        // A lush soft bloom of A4 under E5.
        LaunchBeat.HeroComplete -> mix(peak = 0.3f, room = true) {
            add(voice(StudioPitch.A4, attackMs = 60f, decayMs = 330f, brightHz = 1700f, darkHz = 600f), pan = -0.2f, gain = 0.7f)
            add(voice(StudioPitch.E5, attackMs = 60f, decayMs = 330f, brightHz = 2000f, darkHz = 800f), atMs = 12f, pan = 0.2f)
        }

        // A soft damped felt-wood tap: the bench is ready.
        LaunchBeat.Settled -> mix(peak = dbfs(-14f), room = true) {
            add(voice(StudioPitch.D4, attackMs = 4f, decayMs = 80f, settleHz = 6f, brightHz = 1100f, darkHz = 400f))
            add(woodClick(900f, ms = 3f), gain = 0.35f)
        }
    }

    // ── 2. Fader detents and presets: muted wooden-knob ticks ────────────────────

    private fun faderDetent(step: Int, isZero: Boolean): ShortArray = if (isZero) {
        mix(peak = 0.4f) {
            add(voice(220f, attackMs = 4f, decayMs = 60f, endFreq = 110f, glideMs = 25f, brightHz = 1000f, darkHz = 300f))
            add(noise(4f, Biquad.lowPass(700f)), gain = 0.5f)
        }
    } else {
        val freq = 520f * 2.0.pow(step.coerceIn(-10, 10) / 24.0).toFloat()
        mix(peak = 0.26f) {
            add(knobTick(freq, decayMs = 26f))
            add(woodClick(1100f, ms = 3f), gain = 0.35f)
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
        return mix(peak = 0.3f) {
            notes.forEachIndexed { i, f ->
                val at = i * PRESET_SPACING_MS
                add(knobTick(f, decayMs = 30f), atMs = at, pan = (i - (notes.size - 1) / 2f) * 0.12f)
                add(woodClick(1000f, ms = 3f), atMs = at, gain = 0.2f)
            }
        }
    }

    // ── 3. Test closeness: cold → warm → near miss, mellow Rhodes / marimba plucks ─

    private fun testCloseness(c: Float): ShortArray = when {
        c < 0.40f -> mix(peak = 0.25f, room = true) {
            add(voice(StudioPitch.A3, decayMs = 140f, settleHz = 4f, brightHz = 700f, darkHz = 350f))
        }

        c < 0.85f -> {
            val t = ((c - 0.40f) / 0.44f).coerceIn(0f, 1f)
            val note = WARM_LADDER[min((t * WARM_LADDER.size).toInt(), WARM_LADDER.size - 1)]
            mix(peak = 0.32f, room = true) {
                add(voice(note, decayMs = 150f + 30f * t, settleHz = 5f, brightHz = 900f + 700f * t, darkHz = 450f, tine = 0.25f))
            }
        }

        else -> mix(peak = 0.38f, room = true) {
            add(voice(StudioPitch.D4, decayMs = 210f, settleHz = 5f, brightHz = 1800f, darkHz = 600f, tine = 0.4f), pan = -0.12f)
            add(voice(StudioPitch.G4, decayMs = 210f, settleHz = 5f, brightHz = 1800f, darkHz = 600f, tine = 0.4f), atMs = 18f, pan = 0.12f)
        }
    }

    // ── 4. Counterexample lock: a soft roll into Dadd9 ───────────────────────────

    private fun counterexampleLock(underPar: Boolean): ShortArray = mix(peak = USER_PEAK, room = true) {
        add(woodClick(1000f, ms = 4f), gain = 0.35f)
        add(voice(110f, attackMs = 4f, decayMs = 30f, settleHz = 6f, brightHz = 500f, darkHz = 200f), gain = 0.5f)
        add(voice(StudioPitch.D4, attackMs = 8f, decayMs = 400f, brightHz = 1600f, darkHz = 550f), gain = 0.5f)
        add(voice(StudioPitch.F_SHARP4, attackMs = 8f, decayMs = 400f, brightHz = 1700f, darkHz = 600f), atMs = 30f, pan = 0.15f, gain = 0.34f)
        add(voice(StudioPitch.A4, attackMs = 8f, decayMs = 400f, brightHz = 1800f, darkHz = 650f), atMs = 60f, pan = -0.3f, gain = 0.4f)
        add(voice(StudioPitch.E5, attackMs = 8f, decayMs = 400f, brightHz = 2000f, darkHz = 800f), atMs = 95f, pan = 0.3f, gain = 0.3f)
        if (underPar) add(voice(StudioPitch.D6, attackMs = 6f, decayMs = 200f, brightHz = 2000f, darkHz = 1300f, h2 = 0.1f, h3 = 0f), atMs = 130f, pan = 0.15f, gain = 0.08f)
    }

    // ── 5. Acoustic compression: marimba pips that tighten ───────────────────────

    private fun shrinkStep(progress: Float): ShortArray {
        val p = progress.coerceIn(0f, 1f)
        val note = SHRINK_LADDER[(p * (SHRINK_LADDER.size - 1)).roundToInt()]
        // The pip's whole length tightens from 90 ms to 40 ms (attack + 1.5 × decay).
        val decay = (90f - 50f * p - MIN_ATTACK_MS) / 1.5f
        return mix(peak = 0.33f) {
            add(voice(note, attackMs = MIN_ATTACK_MS, decayMs = decay, settleHz = 6f, brightHz = 1600f, darkHz = 600f))
            add(woodClick(1200f, ms = 2f), gain = 0.18f)
        }
    }

    private fun shrinkOptimalLock(): ShortArray = mix(peak = 0.4f, room = true) {
        add(voice(StudioPitch.A4, decayMs = 200f, brightHz = 2000f, darkHz = 800f, tine = 0.2f), pan = -0.15f)
        add(voice(StudioPitch.D5, decayMs = 200f, brightHz = 2000f, darkHz = 900f, tine = 0.2f), atMs = 28f, pan = 0.15f)
    }

    // ── 6. Trace divergence ─────────────────────────────────────────────────────

    private fun traceDivergence(): ShortArray = mix(peak = 0.38f, room = true) {
        add(woodClick(1300f, ms = 3f), gain = 0.4f)
        add(voice(StudioPitch.E5, attackMs = 5f, decayMs = 45f, brightHz = 2000f, darkHz = 900f), pan = -0.45f, gain = 0.5f)
        add(voice(StudioPitch.A4, attackMs = 5f, decayMs = 45f, brightHz = 2000f, darkHz = 900f), atMs = 12f, pan = 0.45f, gain = 0.5f)
    }

    // ── 7. Ruling commit ────────────────────────────────────────────────────────

    private fun rulingCommit(isSweepComplete: Boolean): ShortArray = if (isSweepComplete) {
        mix(peak = 0.38f, room = true) {
            add(voice(StudioPitch.A4, attackMs = 5f, decayMs = 160f, brightHz = 2000f, darkHz = 700f), pan = -0.1f)
            add(voice(StudioPitch.D5, attackMs = 5f, decayMs = 160f, brightHz = 2000f, darkHz = 800f), atMs = 35f, pan = 0.1f)
        }
    } else {
        mix(peak = 0.42f, room = true) {
            add(voice(190f, attackMs = 4f, decayMs = 55f, endFreq = 95f, glideMs = 28f, brightHz = 900f, darkHz = 300f), gain = 0.8f)
            add(noise(3f, Biquad.lowPass(1000f)), gain = 0.3f)
            add(voice(StudioPitch.A4, attackMs = 5f, decayMs = 90f, brightHz = 1600f, darkHz = 600f), atMs = 30f, gain = 0.45f)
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
        return mix(peak = USER_PEAK, room = true) {
            for (i in 0 until n) {
                val f = 1000f + if (rising) 15f * i else 0f
                add(voice(f, attackMs = 4f, decayMs = 10f, brightHz = 2000f, darkHz = 1200f, h2 = 0.1f, h3 = 0f), atMs = tickAt[i], gain = 0.3f)
                add(woodClick(1400f, ms = 2f), atMs = tickAt[i], gain = 0.3f)
            }
            add(voice(165f, attackMs = 4f, decayMs = 120f, endFreq = 62f, glideMs = 45f, brightHz = 700f, darkHz = 250f), atMs = stampAt, gain = 0.9f)
            add(noise(30f, Biquad.lowPass(400f)), atMs = stampAt, gain = 0.4f)
            add(voice(StudioPitch.D4, attackMs = 6f, decayMs = 280f, brightHz = 1600f, darkHz = 550f), atMs = stampAt + 10f, gain = 0.3f)
            add(voice(StudioPitch.A4, attackMs = 6f, decayMs = 280f, brightHz = 1800f, darkHz = 650f), atMs = stampAt + 10f, pan = -0.2f, gain = 0.24f)
            add(voice(StudioPitch.F_SHARP5, attackMs = 6f, decayMs = 280f, brightHz = 2000f, darkHz = 900f), atMs = stampAt + 10f, pan = 0.2f, gain = 0.12f)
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
        return mix(peak = USER_PEAK * dbToGain(AI_ATTENUATION_DB), room = true) {
            add(voice(note, attackMs = 6f, decayMs = 70f, brightHz = 1600f, darkHz = 600f))
        }
    }

    // ── Instruments ─────────────────────────────────────────────────────────────

    /** A muted wooden-knob tick: a short, dark, slightly settling pip. */
    private fun knobTick(freq: Float, decayMs: Float): FloatArray = voice(freq, attackMs = MIN_ATTACK_MS, decayMs = decayMs, settleHz = 6f, brightHz = 1300f, darkHz = 700f)

    /** A warm woody click: band-passed noise around [hz] (900–1400 Hz), never a bright digital tick. */
    private fun woodClick(hz: Float, ms: Float): FloatArray = noise(ms, Biquad.bandPass(hz, q = 1.4f))

    // ── DSP ─────────────────────────────────────────────────────────────────────

    /** A stereo bus that mono voices are panned into; it is as long as its longest voice (no voice is ever cut). */
    private class Bus {
        private val placed = ArrayList<Placed>()

        private class Placed(val voice: FloatArray, val start: Int, val gl: Float, val gr: Float)

        /** Adds [voice] at [atMs] with an equal-power [pan] (-1 left .. 1 right). */
        fun add(voice: FloatArray, atMs: Float = 0f, pan: Float = 0f, gain: Float = 1f) {
            val angle = (pan.coerceIn(-1f, 1f) + 1f) * (PI / 4).toFloat()
            placed += Placed(voice, frames(atMs), cos(angle) * gain, sin(angle) * gain)
        }

        fun length(): Int = placed.maxOfOrNull { it.start + it.voice.size } ?: 0

        fun renderInto(left: FloatArray, right: FloatArray) {
            for (p in placed) {
                val end = min(p.voice.size, left.size - p.start)
                for (i in 0 until end) {
                    left[p.start + i] += p.voice[i] * p.gl
                    right[p.start + i] += p.voice[i] * p.gr
                }
            }
        }
    }

    /** Mixes the bus [build] fills, adds the [applyWarmRoom] tail when [room], and renders PCM normalized to [peak]. */
    private inline fun mix(peak: Float, room: Boolean = false, build: Bus.() -> Unit): ShortArray {
        val bus = Bus().apply(build)
        val n = bus.length() + if (room) frames(ROOM_TAIL_MS) else 0
        val left = FloatArray(n)
        val right = FloatArray(n)
        bus.renderInto(left, right)
        if (room) applyWarmRoom(left, right)
        var max = 0f
        for (i in 0 until n) {
            left[i] = tanh(left[i] * SOFT_CLIP_DRIVE)
            right[i] = tanh(right[i] * SOFT_CLIP_DRIVE)
            max = max(max, max(abs(left[i]), abs(right[i])))
        }
        val target = min(peak, PEAK_CEILING)
        val scale = if (max > 0f) target / max * Short.MAX_VALUE else 0f
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            out[2 * i] = (left[i] * scale).roundToInt().toShort()
            out[2 * i + 1] = (right[i] * scale).roundToInt().toShort()
        }
        return out
    }

    /**
     * A small warm room: two quiet early reflections of the mono mix, low-passed at [ROOM_LOW_PASS_HZ] — one at +32 ms
     * on the left (-15 dB), one at +68 ms on the right (-19 dB) — so the cue decays into space instead of stopping dead.
     * The bus must already end with [ROOM_TAIL_MS] of headroom.
     */
    private fun applyWarmRoom(left: FloatArray, right: FloatArray) {
        val n = left.size
        val wet = FloatArray(n)
        val lpf = Biquad.lowPass(ROOM_LOW_PASS_HZ)
        for (i in 0 until n) wet[i] = lpf.process((left[i] + right[i]) * 0.5f)
        val dl = frames(32f)
        val dr = frames(68f)
        val gl = dbToGain(-15f)
        val gr = dbToGain(-19f)
        for (i in n - 1 downTo 0) {
            if (i >= dl) left[i] += wet[i - dl] * gl
            if (i >= dr) right[i] += wet[i - dr] * gr
        }
    }

    /**
     * One warm mono voice, peak 1: a fundamental at [freq] plus a soft 2nd harmonic ([h2]) that decays twice as fast and
     * a whisper of a 3rd ([h3]) that decays three times as fast. The pitch glides exponentially to [endFreq] over
     * [glideMs] and starts [settleHz] sharp, settling over [SETTLE_MS] (a struck, physical onset). [tine] adds a
     * ratio-1 FM bark that dies in the first few ms (Rhodes). A one-pole low-pass closes from [brightHz] to [darkHz] as
     * the note decays, like felt, wood or a string. Raised-cosine attack of at least [MIN_ATTACK_MS], exponential decay
     * (-40 dB at [decayMs]), and a cosine fade over the last third of the tail, so it never cuts off.
     */
    private fun voice(
        freq: Float,
        decayMs: Float,
        attackMs: Float = DEFAULT_ATTACK_MS,
        endFreq: Float = freq,
        glideMs: Float = 0f,
        settleHz: Float = 0f,
        brightHz: Float = 2000f,
        darkHz: Float = brightHz * 0.4f,
        h2: Float = 0.22f,
        h3: Float = 0.06f,
        tine: Float = 0f,
    ): FloatArray {
        val attack = frames(max(attackMs, MIN_ATTACK_MS))
        val decayFrames = frames(decayMs * 1.5f)
        val total = attack + decayFrames
        val decayRate = 4.6f / max(1f, decayMs * SAMPLE_RATE / 1000f)
        val fadeFrames = max(TAIL_FRAMES, decayFrames / 3)
        val glideFrames = frames(glideMs)
        val settleFrames = frames(SETTLE_MS)
        val ratio = endFreq / freq
        val out = FloatArray(total)
        var phase = 0.0
        var lp = 0f
        for (i in 0 until total) {
            var f = if (glideFrames > 0 && ratio != 1f) freq * ratio.pow(min(1f, i.toFloat() / glideFrames)) else freq
            if (settleHz != 0f && i < settleFrames) f += settleHz * (0.5f + 0.5f * cos(PI.toFloat() * i / settleFrames))
            val d = if (i < attack) 1f else exp(-decayRate * (i - attack))
            val bark = if (tine > 0f) tine * d * d * d * d * sin(phase) else 0.0
            val s = sin(phase + bark) + h2 * d * d * sin(2 * phase) + h3 * d * d * d * sin(3 * phase)
            phase += TWO_PI * f / SAMPLE_RATE
            val cutoff = darkHz + (brightHz - darkHz) * d
            lp += (1f - exp(-TWO_PI_F * cutoff / SAMPLE_RATE)) * (s.toFloat() - lp)
            val a = if (i < attack) 0.5f - 0.5f * cos(PI.toFloat() * i / attack) else 1f
            val tail = total - i
            val fade = if (tail < fadeFrames) 0.5f - 0.5f * cos(PI.toFloat() * tail / fadeFrames) else 1f
            out[i] = lp * a * d * fade
        }
        return normalized(out)
    }

    /** A filtered noise burst [ms] long (deterministic), peak 1: a woody click, a thud or a breath. */
    private fun noise(ms: Float, filter: Biquad, attackMs: Float = 1f): FloatArray {
        val attack = max(1, frames(attackMs))
        val total = attack + frames(ms * 1.5f) + frames(4f)
        val decayRate = 4.6f / max(1f, ms * SAMPLE_RATE / 1000f)
        var seed = 0x2545F491
        val out = FloatArray(total)
        for (i in 0 until total) {
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val white = (seed and 0xFFFF) / 32768f - 1f
            val a = if (i < attack) 0.5f - 0.5f * cos(PI.toFloat() * i / attack) else 1f
            val d = if (i < attack) 1f else exp(-decayRate * (i - attack))
            val tail = total - i
            val fade = if (tail < TAIL_FRAMES) 0.5f - 0.5f * cos(PI.toFloat() * tail / TAIL_FRAMES) else 1f
            out[i] = filter.process(white) * a * d * fade
        }
        return normalized(out)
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
                    else -> Triple(alpha, 0.0, -alpha)
                }
                return Biquad((b0 / a0).toFloat(), (b1 / a0).toFloat(), (b2 / a0).toFloat(), (-2 * c / a0).toFloat(), ((1 - alpha) / a0).toFloat())
            }

            fun lowPass(hz: Float, q: Float = 0.707f) = of(hz, q, LOW)

            fun bandPass(hz: Float, q: Float = 1f) = of(hz, q, BAND)

            private const val LOW = 0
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

        /** The softest onset any voice has: a felt mallet, not a digital click. */
        const val MIN_ATTACK_MS = 4f

        private const val DEFAULT_ATTACK_MS = 6f
        private const val SETTLE_MS = 12f
        private const val ROOM_LOW_PASS_HZ = 1400f

        /** Headroom after the last voice for the room's latest reflection (+68 ms) to ring out. */
        private const val ROOM_TAIL_MS = 80f

        private const val SOFT_CLIP_DRIVE = 0.85f
        private const val PRESET_SPACING_MS = 22f
        private const val MAX_CACHED = 96
        private const val TAIL_FRAMES = 96
        private const val TWO_PI = 2.0 * PI
        private const val TWO_PI_F = 6.2831855f

        private val WARM_LADDER = floatArrayOf(StudioPitch.D4, StudioPitch.E4, StudioPitch.F_SHARP4, StudioPitch.A4)
        private val SHRINK_LADDER = floatArrayOf(StudioPitch.D4, StudioPitch.E4, StudioPitch.F_SHARP4, StudioPitch.A4, StudioPitch.B4, StudioPitch.D5)

        fun frames(ms: Float): Int = (ms * SAMPLE_RATE / 1000f).roundToInt().coerceAtLeast(0)

        fun dbToGain(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

        private fun dbfs(db: Float): Float = dbToGain(db)
    }
}
