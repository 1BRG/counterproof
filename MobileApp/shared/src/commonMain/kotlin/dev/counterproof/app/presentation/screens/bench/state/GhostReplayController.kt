package dev.counterproof.app.presentation.screens.bench.state

import dev.counterproof.app.data.corpus.GhostScript
import dev.counterproof.app.data.corpus.GhostStep
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.presentation.screens.bench.GhostUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The ghost replay (feature F16, blueprint Section 5.3): plays a [GhostScript] against the live [BenchEngine] and the
 * Bench's real [ProbeEditorState], so the Gauge pipeline reads every probe the ghost puts on the builder. Commits run
 * every lane with [RunConfig.Standard] and reductions use [BenchEngine.reduce], but nothing is stored: the ghost never
 * opens a session, records an attempt, stores a witness, concludes or rates anything.
 *
 * Pacing uses `delay`, so a test's virtual time plays a whole ghost in milliseconds. Main-thread only, like the
 * editor; engine work runs on [engineDispatcher].
 */
class GhostReplayController(
    private val engine: BenchEngine,
    private val engineDispatcher: CoroutineDispatcher,
    /** How long the Reduction theatre shows each ghost frame. */
    private val reductionFrameMillis: Long = DEFAULT_REDUCTION_FRAME_MS,
) {
    enum class Phase {
        /** No ghost on the Bench. */
        Idle,

        /** A script is running. */
        Playing,

        /** The script ended; its last banner and Bench state stay until the first input. */
        Finished,
    }

    /** Where the ghost's computed results go: the Bench ViewModel turns them into UI state. */
    interface Sink {
        /** The ghost put [probe] on the builder (the Gauge pipeline reads it through the editor). */
        fun onProbe(probe: Probe)

        /** A ghost commit ran every lane on [outcome]'s probe. */
        fun onRun(outcome: RunOutcome)

        /** A frame of the ghost's reduction (the first has `frame = 0`, before any candidate). */
        fun onReduction(reduction: ReductionUi)
    }

    private val _ghost = MutableStateFlow<GhostUi?>(null)

    /** The banner while a ghost is playing or has just finished; null otherwise. */
    val ghost: StateFlow<GhostUi?> = _ghost.asStateFlow()

    private val _phase = MutableStateFlow(Phase.Idle)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /** Read from the gauge thread to silence haptics while the ghost drags. */
    val isPlaying: Boolean get() = _phase.value == Phase.Playing

    /** A ghost is playing or its final banner is still up: the next input takes over. */
    val isActive: Boolean get() = _phase.value != Phase.Idle

    private var job: Job? = null

    /**
     * Plays [script] on [case] in [scope] (cancelled with it). [onFinished] runs when the last step has played, not
     * when the ghost is skipped or cancelled. A ghost already on the Bench is skipped first.
     */
    fun start(
        scope: CoroutineScope,
        script: GhostScript,
        case: CompiledCase,
        editor: ProbeEditorState,
        sink: Sink,
        onFinished: () -> Unit = {},
    ): Job {
        skip()
        _phase.value = Phase.Playing
        _ghost.value = GhostUi(DEFAULT_TEXT)
        val started = scope.launch {
            play(script, case, editor, sink)
            _phase.value = Phase.Finished
            onFinished()
        }
        job = started
        started.invokeOnCompletion { if (job === started && _phase.value == Phase.Playing) clear() }
        return started
    }

    /** Ends the ghost (playing or finished). Returns whether one was on the Bench. */
    fun skip(): Boolean {
        val active = isActive
        job?.cancel()
        job = null
        clear()
        return active
    }

    private fun clear() {
        _phase.value = Phase.Idle
        _ghost.value = null
    }

    private suspend fun play(script: GhostScript, case: CompiledCase, editor: ProbeEditorState, sink: Sink) {
        var clock = 0L
        var lastSplit: RunOutcome? = null
        for (step in script.steps.sortedBy { it.atMs }) {
            if (step.atMs > clock) {
                delay(step.atMs - clock)
                clock = step.atMs.toLong()
            }
            when (step) {
                is GhostStep.Banner -> _ghost.value = GhostUi(step.text)

                is GhostStep.SetProbe -> show(editor, sink, step.probe)

                is GhostStep.Drag -> clock += drag(editor, sink, step)

                is GhostStep.Commit -> {
                    val probe = editor.probe.value
                    val outcome = withContext(engineDispatcher) { engine.run(case, probe, RunConfig.Standard) }
                    sink.onRun(outcome)
                    if (outcome.split != null) lastSplit = outcome
                }

                is GhostStep.Reduce -> lastSplit?.let { clock += reduce(case, editor, sink, it) }
            }
        }
    }

    private fun show(editor: ProbeEditorState, sink: Sink, probe: Probe) {
        editor.set(probe)
        sink.onProbe(probe)
    }

    /** One value per frame from `from` to `to`, evenly over the duration. Returns the time spent. */
    private suspend fun drag(editor: ProbeEditorState, sink: Sink, step: GhostStep.Drag): Long {
        val distance = abs(step.to - step.from)
        if (distance == 0) {
            withElement(editor.probe.value, step.param, step.index, step.to)?.let { show(editor, sink, it) }
            return 0
        }
        val direction = if (step.to > step.from) 1 else -1
        val perValue = step.durationMs.toLong().coerceAtLeast(0) / distance
        var spent = 0L
        for (k in 0..distance) {
            if (k > 0 && perValue > 0) {
                delay(perValue)
                spent += perValue
            }
            val next = withElement(editor.probe.value, step.param, step.index, step.from + direction * k) ?: return spent
            show(editor, sink, next)
        }
        return spent
    }

    /** Streams the reduction of [split] into the Reduction theatre, then puts the reduced probe on the builder. */
    private suspend fun reduce(case: CompiledCase, editor: ProbeEditorState, sink: Sink, split: RunOutcome): Long {
        val frames = engine.reduce(case, split)?.flowOn(engineDispatcher) ?: return 0
        val fromElements = ProbeSize.of(split.probe).elements
        var current = ReductionUi(split.probe, null, "", fromElements, fromElements, evaluations = 0, frame = 0)
        sink.onReduction(current)
        var spent = 0L
        var index = 0
        var final: Probe = split.probe
        frames.collect { f ->
            index++
            current = ReductionUi(
                probe = f.probe,
                previous = current.probe,
                pass = f.pass,
                fromElements = fromElements,
                toElements = f.sizeAfter.elements,
                evaluations = f.evaluations,
                frame = index,
                done = f.done,
                minimal = f.minimal,
            )
            sink.onReduction(current)
            if (f.pass != BenchEngine.NOT_FAILING) final = f.probe
            if (!f.done && reductionFrameMillis > 0) {
                delay(reductionFrameMillis)
                spent += reductionFrameMillis
            }
        }
        show(editor, sink, final)
        return spent
    }

    companion object {
        /** The banner until the script shows its own. */
        const val DEFAULT_TEXT = "Ghost replay · touch anywhere to take over"
        const val DEFAULT_REDUCTION_FRAME_MS = 220L

        /** [probe] with element [index] of array parameter [param] set to [value]; null when it is not an array slot. */
        fun withElement(probe: Probe, param: Int, index: Int, value: Int): Probe? {
            val values = probe.values
            val next = when (val v = values.getOrNull(param)) {
                is ProbeValue.IntArrV -> if (index in v.values.indices) ProbeValue.IntArrV(v.values.toMutableList().also { it[index] = value }) else null
                is ProbeValue.LongArrV -> if (index in v.values.indices) ProbeValue.LongArrV(v.values.toMutableList().also { it[index] = value.toLong() }) else null
                else -> null
            } ?: return null
            return Probe(values.toMutableList().also { it[param] = next })
        }
    }
}
