package dev.counterproof.app.presentation.audio

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.presentation.screens.bench.AttemptChipUi
import dev.counterproof.app.presentation.screens.bench.BenchSoundTracker
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.CaseHeaderUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import dev.counterproof.app.presentation.screens.bench.SplitUi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StudioSynthTest {
    private val synth = StudioSynth()

    /** Every recipe and its variants: the nine cues. */
    private val allCues: List<StudioCue> = buildList {
        LaunchBeat.entries.forEach { add(StudioCue.Launch(it)) }
        for (v in -12L..12L) add(StudioCue.faderDetent(v))
        PresetShape.entries.forEach { add(StudioCue.FaderPreset(it)) }
        listOf(0f, 0.2f, 0.39f, 0.4f, 0.6f, 0.84f, 0.85f, 0.99f, 1.5f, Float.NaN).forEach { add(StudioCue.testCloseness(it)) }
        add(StudioCue.CounterexampleLock(underPar = false))
        add(StudioCue.CounterexampleLock(underPar = true))
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { add(StudioCue.shrinkStep(it)) }
        add(StudioCue.ShrinkOptimalLock)
        add(StudioCue.TraceDivergence)
        add(StudioCue.RulingCommit(isSweepComplete = false))
        add(StudioCue.RulingCommit(isSweepComplete = true))
        listOf(-400, -12, 0, 3, 25, 400).forEach { add(StudioCue.proofSeal(it)) }
        AiStage.entries.forEach { add(StudioCue.AiTelemetry(it)) }
    }

    private fun peak(pcm: ShortArray): Int = pcm.fold(0) { m, s -> max(m, abs(s.toInt())) }

    @Test
    fun `every cue renders non-empty stereo-interleaved PCM`() {
        for (cue in allCues) {
            val pcm = synth.synthesize(cue)
            assertTrue(pcm.isNotEmpty(), "$cue is empty")
            assertEquals(0, pcm.size % StudioSynth.CHANNELS, "$cue is not whole stereo frames")
            assertTrue(peak(pcm) > 0, "$cue is silent")
        }
    }

    @Test
    fun `no cue peaks above -5 dBFS`() {
        val ceiling = (StudioSynth.dbToGain(-5f) * Short.MAX_VALUE).toInt()
        for (cue in allCues) {
            val p = peak(synth.synthesize(cue))
            assertTrue(p < ceiling, "$cue peaks at $p (ceiling $ceiling)")
            assertTrue(p <= (StudioSynth.PEAK_CEILING * Short.MAX_VALUE).toInt() + 1, "$cue is above -6 dBFS")
        }
    }

    @Test
    fun `cues start and end silent, so they never click`() {
        for (cue in allCues) {
            val pcm = synth.synthesize(cue)
            assertTrue(abs(pcm[0].toInt()) < 200 && abs(pcm[1].toInt()) < 200, "$cue starts with a click")
            assertTrue(abs(pcm[pcm.size - 1].toInt()) < 200 && abs(pcm[pcm.size - 2].toInt()) < 200, "$cue ends with a click")
        }
    }

    @Test
    fun `the divergence ping is split across the stereo field`() {
        val pcm = synth.synthesize(StudioCue.TraceDivergence)
        var differs = 0
        for (i in pcm.indices step 2) if (pcm[i] != pcm[i + 1]) differs++
        assertTrue(differs > pcm.size / 4)
    }

    @Test
    fun `AI telemetry sits 14 dB under the user cues`() {
        val ai = peak(synth.synthesize(StudioCue.AiTelemetry(AiStage.Plan)))
        val user = peak(synth.synthesize(StudioCue.CounterexampleLock(false)))
        val db = 20 * log10(ai.toDouble() / user)
        assertTrue(db in -14.5..-13.5, "telemetry is $db dB")
    }

    @Test
    fun `render memoizes equal cues`() {
        assertSame(synth.render(StudioCue.faderDetent(3)), synth.render(StudioCue.faderDetent(3)))
    }

    @Test
    fun `factories clamp and quantize`() {
        assertEquals(StudioCue.FaderDetent(10, isZero = false), StudioCue.faderDetent(500))
        assertEquals(StudioCue.FaderDetent(0, isZero = true), StudioCue.faderDetent(0))
        assertEquals(StudioCue.TestCloseness(99), StudioCue.testCloseness(1f))
        assertEquals(StudioCue.TestCloseness(0), StudioCue.testCloseness(Float.NaN))
        assertEquals(StudioCue.ProofSeal(StudioCue.MAX_SEAL_TICKS, rising = true), StudioCue.proofSeal(900))
        assertEquals(StudioCue.ProofSeal(StudioCue.MIN_SEAL_TICKS, rising = false), StudioCue.proofSeal(-2))
    }

    @Test
    fun `preset silhouettes read ids and labels by whole words`() {
        assertEquals(PresetShape.Flat, PresetShape.of("all-equal All equal"))
        assertEquals(PresetShape.Rising, PresetShape.of("sorted-up Sorted ↑"))
        assertEquals(PresetShape.Falling, PresetShape.of("sorted-down Sorted ↓"))
        assertEquals(PresetShape.Peak, PresetShape.of("organ-pipe Organ pipe"))
        assertEquals(PresetShape.Scatter, PresetShape.of("duplicates Duplicates"))
    }

    @Test
    fun `the rate limiter debounces fader detents and shrink steps`() {
        val limiter = CueRateLimiter()
        val detent = StudioCue.faderDetent(1)
        assertTrue(limiter.allow(detent, 0))
        assertFalse(limiter.allow(StudioCue.faderDetent(2), 10))
        assertFalse(limiter.allow(detent, 34))
        assertTrue(limiter.allow(detent, 35))

        val shrink = StudioCue.shrinkStep(0.2f)
        assertTrue(limiter.allow(shrink, 0))
        assertFalse(limiter.allow(StudioCue.shrinkStep(0.4f), 54))
        assertTrue(limiter.allow(StudioCue.shrinkStep(0.4f), 55))
        // Each cue kind keeps its own clock.
        assertTrue(limiter.allow(StudioCue.TraceDivergence, 55))
    }

    @Test
    fun `NoOpStudioSound is silent and safe`() {
        val s: StudioSoundEngine = NoOpStudioSound
        s.setEnabled(true)
        assertFalse(s.enabled)
        LaunchBeat.entries.forEach { s.launchBeat(it) }
        s.faderDetent(3)
        s.faderPreset(PresetShape.Rising)
        s.testCloseness(0.5f)
        s.counterexampleLock(true)
        s.shrinkStep(0.5f)
        s.shrinkOptimalLock()
        s.traceDivergence()
        s.rulingCommit(true)
        s.proofSeal(12)
        s.aiTelemetry(AiStage.Run)
        s.playOnce("k", StudioCue.TraceDivergence)
        s.stopAll()
        s.release()
    }

    @Test
    fun `the engine opens the sink on demand, mixes, and closes it after idle`() = runTest {
        val sink = FakeSink()
        var now = 0L
        val engine = DefaultStudioSound(sink, StandardTestDispatcher(testScheduler), nowMs = { now })
        engine.faderDetent(1)
        engine.faderDetent(2) // same instant: debounced
        now = 100
        engine.counterexampleLock(false)
        advanceUntilIdle()
        assertEquals(1, sink.opens)
        assertTrue(sink.closes >= 1, "the sink stays open after idle")
        assertTrue(sink.peak > 0)
        assertTrue(sink.peak < (0.95f * Short.MAX_VALUE).toInt())
        // ≥ 5 s of written frames: the wake-up silence, the cues, then the idle tail before closing.
        assertTrue(sink.frames >= StudioSynth.frames((DefaultStudioSound.WAKE_SILENCE_MS + DefaultStudioSound.IDLE_CLOSE_MS).toFloat()))
        val wake = StudioSynth.frames(DefaultStudioSound.WAKE_SILENCE_MS.toFloat())
        assertTrue((sink.firstSoundFrame ?: -1) >= wake, "the stream does not open with wake-up silence")
        engine.release()
    }

    @Test
    fun `every voice has a soft onset and a full tail`() {
        // The first millisecond of a cue stays quiet: the softest attack is 4 ms, so no cue starts with a digital click.
        val early = StudioSynth.frames(1f)
        for (cue in allCues) {
            val pcm = synth.synthesize(cue)
            var m = 0
            for (i in 0 until early * 2) m = max(m, abs(pcm[i].toInt()))
            assertTrue(m < peak(pcm) * 0.6f, "$cue has a hard attack ($m of ${peak(pcm)})")
        }
        // Melodic cues ring out instead of stopping dead.
        assertTrue(synth.synthesize(StudioCue.CounterexampleLock(false)).size / 2 >= StudioSynth.frames(650f))
        assertTrue(synth.synthesize(StudioCue.Launch(LaunchBeat.Settled)).size / 2 >= StudioSynth.frames(100f))
    }

    @Test
    fun `shrink pips tighten as the reduction progresses`() {
        val start = synth.synthesize(StudioCue.shrinkStep(0f)).size
        val end = synth.synthesize(StudioCue.shrinkStep(1f)).size
        assertTrue(end < start, "pips do not tighten ($start → $end)")
    }

    @Test
    fun `a disabled engine never opens the device, and a missing device fails silently`() = runTest {
        val sink = FakeSink()
        val muted = DefaultStudioSound(sink, StandardTestDispatcher(testScheduler), nowMs = { 0 }, initiallyEnabled = false)
        muted.traceDivergence()
        advanceUntilIdle()
        assertEquals(0, sink.opens)
        muted.release()

        val broken = FakeSink(available = false)
        var now = 0L
        val engine = DefaultStudioSound(broken, StandardTestDispatcher(testScheduler), nowMs = { now })
        repeat(5) {
            now += 1_000
            engine.traceDivergence()
            advanceUntilIdle()
        }
        assertEquals(3, broken.opens, "gives up after three failed opens")
        assertEquals(0, broken.frames)
        engine.release()
    }

    @Test
    fun `playOnce plays a key only once`() = runTest {
        val sink = FakeSink()
        var now = 0L
        val engine = DefaultStudioSound(sink, StandardTestDispatcher(testScheduler), nowMs = { now })
        engine.playOnce("seal:1", StudioCue.proofSeal(10))
        advanceUntilIdle()
        now = 10_000
        engine.playOnce("seal:1", StudioCue.proofSeal(10))
        advanceUntilIdle()
        assertEquals(1, sink.opens)
        engine.release()
    }

    @Test
    fun `the mixer limiter is transparent below -6 dBFS and bounded above`() {
        assertEquals(0.3f, DefaultStudioSound.limit(0.3f))
        assertEquals(-0.5f, DefaultStudioSound.limit(-0.5f))
        assertTrue(DefaultStudioSound.limit(4f) < 0.95f)
        assertTrue(DefaultStudioSound.limit(-4f) > -0.95f)
    }

    @Test
    fun `the Bench tracker sounds commits and reduction frames, never what was already on screen`() {
        val tracker = BenchSoundTracker()
        val case = CaseHeaderUi("c1", "t", "s", ClaimKind.REFUTE, "f", 1000, closed = false)
        fun chip(ordinal: Int, grade: AttemptGrade?, p: Float) = AttemptChipUi(ordinal, grade, p, isCurrent = true)
        val opened = BenchUiState(loading = false, case = case, history = listOf(chip(1, AttemptGrade.Advance, 0.3f)))
        assertTrue(tracker.next(opened).isEmpty())

        val warm = opened.copy(history = opened.history + chip(2, AttemptGrade.Advance, 0.6f))
        assertEquals(listOf(StudioCue.testCloseness(0.6f)), tracker.next(warm))
        assertTrue(tracker.next(warm).isEmpty())

        val found = warm.copy(history = warm.history + chip(3, AttemptGrade.Witness, 1f), split = SplitUi(SplitKind.OUTPUT, "x"))
        assertEquals(listOf<StudioCue>(StudioCue.CounterexampleLock(underPar = false)), tracker.next(found))

        val probe = Probe(emptyList())
        val reducing = found.copy(reduction = ReductionUi(probe, null, "", 10, 10, 0, frame = 0))
        assertTrue(tracker.next(reducing).isEmpty())
        val step = reducing.copy(reduction = ReductionUi(probe, null, "p", 10, 5, 3, frame = 1))
        assertEquals(listOf(StudioCue.shrinkStep(5f / 9f)), tracker.next(step))
        val done = step.copy(reduction = ReductionUi(probe, null, "p", 10, 2, 9, frame = 2, done = true, minimal = true))
        assertEquals(listOf<StudioCue>(StudioCue.ShrinkOptimalLock), tracker.next(done))
    }

    private class FakeSink(private val available: Boolean = true) : AudioSink {
        var opens = 0
        var closes = 0
        var frames = 0
        var peak = 0

        /** The first frame (counted across opens) with a non-zero sample, or null while all is silence. */
        var firstSoundFrame: Int? = null
        private var open = false

        override fun open(sampleRate: Int, channels: Int): Boolean {
            opens++
            open = available
            return available
        }

        override fun write(pcm: ShortArray, frames: Int) {
            check(open) { "write on a closed sink" }
            for (i in 0 until frames * 2) {
                peak = max(peak, abs(pcm[i].toInt()))
                if (firstSoundFrame == null && pcm[i].toInt() != 0) firstSoundFrame = this.frames + i / 2
            }
            this.frames += frames
        }

        override fun flush() = Unit

        override fun close() {
            if (open) closes++
            open = false
        }
    }
}
