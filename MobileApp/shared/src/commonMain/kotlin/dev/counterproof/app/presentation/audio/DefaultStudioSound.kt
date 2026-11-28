package dev.counterproof.app.presentation.audio

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh
import kotlin.time.TimeSource

/**
 * A platform PCM output: 48 kHz, 16-bit, stereo interleaved. [write] blocks until the device has room, which paces the
 * mixer. Every call fails silently: no audio hardware means [open] returns false, never a crash.
 */
interface AudioSink {
    /** Opens (or reopens) the device; false when there is none. */
    fun open(sampleRate: Int, channels: Int): Boolean

    /** Writes [frames] stereo frames of [pcm] (blocking). */
    fun write(pcm: ShortArray, frames: Int)

    /** Drops whatever is queued but not yet played. */
    fun flush()

    /** Stops and releases the device (idempotent). */
    fun close()
}

/** The real engine of the current platform, or null where there is none. Only the app's entry points call this. */
expect fun createPlatformStudioSound(): StudioSoundEngine

/**
 * The polyphonic engine: up to [MAX_VOICES] voices mixed in small chunks on one audio coroutine ([dispatcher] must run
 * one task at a time) into a single lazily-opened [sink], which starts with [WAKE_SILENCE_MS] of silence. After
 * [IDLE_CLOSE_MS] of silence the sink is closed: no device is held, and no battery spent, between sessions of cues. [play] only checks the rate limit and posts the cue; rendering
 * (memoized by [StudioSynth]) and mixing happen on the audio coroutine.
 */
class DefaultStudioSound(
    private val sink: AudioSink,
    dispatcher: CoroutineDispatcher,
    private val nowMs: () -> Long = monotonicMillis(),
    initiallyEnabled: Boolean = true,
) : StudioSoundEngine {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val commands = Channel<Command>(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val limiter = CueRateLimiter()
    private val played = HashSet<String>()

    @Volatile
    private var on: Boolean = initiallyEnabled

    @Volatile
    private var failures: Int = 0

    override val enabled: Boolean get() = on

    init {
        scope.launch { runMixer() }
    }

    override fun setEnabled(enabled: Boolean) {
        if (on == enabled) return
        on = enabled
        if (!enabled) stopAll()
    }

    override fun play(cue: StudioCue) {
        if (!on || failures >= MAX_OPEN_FAILURES) return
        if (!limiter.allow(cue, nowMs())) return
        commands.trySend(Command.Play(cue))
    }

    override fun playOnce(key: String, cue: StudioCue) {
        if (!on) return
        if (played.add(key)) play(cue)
    }

    override fun stopAll() {
        commands.trySend(Command.Stop)
    }

    override fun release() {
        commands.close()
        scope.cancel()
    }

    private class Voice(val pcm: ShortArray) {
        var position = 0
        val done: Boolean get() = position >= pcm.size
    }

    private sealed interface Command {
        class Play(val cue: StudioCue) : Command

        data object Stop : Command
    }

    private suspend fun runMixer() {
        val synth = StudioSynth()
        val voices = ArrayList<Voice>(MAX_VOICES)
        val mixBuffer = FloatArray(CHUNK_FRAMES * StudioSynth.CHANNELS)
        val out = ShortArray(CHUNK_FRAMES * StudioSynth.CHANNELS)
        val idleChunks = StudioSynth.frames(IDLE_CLOSE_MS.toFloat()) / CHUNK_FRAMES
        val wakeSilence = ShortArray(WAKE_FRAMES * StudioSynth.CHANNELS)

        fun handle(command: Command): Boolean = when (command) {
            is Command.Play -> {
                if (on) {
                    if (voices.size >= MAX_VOICES) voices.removeAt(0)
                    voices += Voice(synth.render(command.cue))
                }
                false
            }

            Command.Stop -> {
                voices.clear()
                true
            }
        }

        try {
            for (first in commands) {
                handle(first)
                if (voices.isEmpty()) continue
                if (!sink.open(StudioSynth.SAMPLE_RATE, StudioSynth.CHANNELS)) {
                    failures++
                    voices.clear()
                    continue
                }
                failures = 0
                // A short run of silence first, so the DAC's wake-up never clips the first cue's attack.
                sink.write(wakeSilence, WAKE_FRAMES)
                var silent = 0
                while (silent < idleChunks) {
                    currentCoroutineContext().ensureActive()
                    while (true) {
                        val next = commands.tryReceive().getOrNull() ?: break
                        if (handle(next)) sink.flush()
                    }
                    if (voices.isEmpty()) silent++ else silent = 0
                    mixChunk(voices, mixBuffer, out)
                    sink.write(out, CHUNK_FRAMES)
                }
                sink.close()
            }
        } finally {
            sink.close()
        }
    }

    companion object {
        const val MAX_VOICES = 8

        /** ≈ 10.7 ms at 48 kHz. */
        const val CHUNK_FRAMES = 512

        /** The sink closes after this much silence: long enough to bridge launch beats and back-to-back tries. */
        const val IDLE_CLOSE_MS = 5_000

        /** Silence written right after the sink opens (≈ 15 ms), before the first cue. */
        const val WAKE_SILENCE_MS = 15

        private val WAKE_FRAMES = StudioSynth.frames(WAKE_SILENCE_MS.toFloat())

        /** A device that fails to open this many times in a row is not tried again this process. */
        private const val MAX_OPEN_FAILURES = 3

        /** Sums [voices] into one chunk of [out], advancing them and dropping the finished ones. */
        private fun mixChunk(voices: MutableList<Voice>, mix: FloatArray, out: ShortArray) {
            mix.fill(0f)
            for (v in voices) {
                val n = min(mix.size, v.pcm.size - v.position)
                for (i in 0 until n) mix[i] += v.pcm[v.position + i] / SHORT_SCALE
                v.position += n
            }
            voices.removeAll { it.done }
            for (i in mix.indices) out[i] = (limit(mix[i]) * SHORT_SCALE).roundToInt().toShort()
        }

        /** Transparent below -6 dBFS; above it a tanh knee keeps any pile-up of voices under -0.4 dBFS. */
        internal fun limit(x: Float): Float {
            val a = abs(x)
            if (a <= KNEE) return x
            val y = KNEE + (LIMIT_MAX - KNEE) * tanh((a - KNEE) / (LIMIT_MAX - KNEE))
            return if (x < 0) -y else y
        }

        private const val KNEE = 0.5f
        private const val LIMIT_MAX = 0.95f
        private const val SHORT_SCALE = 32767f

        private fun monotonicMillis(): () -> Long {
            val start = TimeSource.Monotonic.markNow()
            return { start.elapsedNow().inWholeMilliseconds }
        }
    }
}
