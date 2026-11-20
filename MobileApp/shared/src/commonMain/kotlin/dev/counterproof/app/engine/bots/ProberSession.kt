package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.proximity.GaugeSession
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.engine.vm.RecordLevel
import dev.counterproof.app.engine.vm.RunConfig

/**
 * One prober's run on one case. [next] is an ordinary function (coroutine callers yield between steps); it returns
 * null once the session stopped: after the first step that splits, once [probesUsed] reaches the prober's
 * `maxProbes`, or when the strategy has nothing left to try.
 */
interface ProberSession {
    /** The next probe and its outcome, or null when the session is over. Same seed, same sequence. */
    fun next(): ProberStep?

    /** Probes evaluated so far; every one of them was returned as a [ProberStep]. */
    val probesUsed: Int
}

/**
 * One evaluated probe: its [outcome] (with `RunConfig.Sweep` fuel on Stress cases, Standard fuel otherwise), a short
 * [note] on why it was tried, and the [recipe] that reproduces it when it came from a brush family at a size (the
 * Saboteur's race and report).
 */
data class ProberStep(val probe: Probe, val outcome: RunOutcome, val note: String, val recipe: ProbeRecipe? = null)

/** The session of a case a prober does not play (Arbitrate): finished from the start. */
internal object FinishedSession : ProberSession {
    override fun next(): ProberStep? = null

    override val probesUsed: Int get() = 0
}

/**
 * The shared machinery of every prober session. A strategy is written as straight-line code in [search] that calls
 * [evaluate] for each probe it wants run; [evaluate] runs the probe through [BenchEngine.run] (with this session's
 * [gauge], so a Lineage pair applies and coverage accumulates), counts it and suspends after handing the step to
 * [next]. The session stops on the first split, at [maxProbes], or when [search] returns, so a strategy never checks
 * its budget to stay honest: the generator is simply never resumed.
 */
internal abstract class SearchSession(
    protected val case: CompiledCase,
    protected val engine: BenchEngine,
    protected val maxProbes: Int,
    lineagePair: Int?,
) : ProberSession {
    protected val gauge: GaugeSession = engine.session(case).also { it.lineagePair = lineagePair }
    private val config: RunConfig = runConfigFor(case)

    final override var probesUsed: Int = 0
        private set

    private var finished = false
    private val steps: Iterator<ProberStep> by lazy { sequence { search() }.iterator() }

    /** Probes left in the budget. */
    protected val remaining: Int get() = maxProbes - probesUsed

    protected abstract suspend fun SequenceScope<ProberStep>.search()

    final override fun next(): ProberStep? {
        if (finished) return null
        if (probesUsed >= maxProbes || !steps.hasNext()) {
            finished = true
            return null
        }
        val step = steps.next()
        if (step.outcome.split != null) finished = true
        return step
    }

    /** Runs [probe], counts it and hands it to the caller as a step; resumes with its outcome on the next [next]. */
    protected suspend fun SequenceScope<ProberStep>.evaluate(probe: Probe, note: String, recipe: ProbeRecipe? = null): RunOutcome {
        val outcome = engine.run(case, probe, config, gauge)
        probesUsed += 1
        yield(ProberStep(probe, outcome, note, recipe))
        return outcome
    }

    companion object {
        /** Standard fuel with atoms tracked but nothing recorded or hashed: the same results as a committed probe. */
        val PROBE_RUN = RunConfig(RunConfig.Standard.fuelLimit, trackAtoms = true, record = RecordLevel.None, hash = false)

        /** Stress cases run with the Wind Tunnel's fuel, so a large input is measured rather than cut off. */
        fun runConfigFor(case: CompiledCase): RunConfig = if (case.claim is Claim.Stress) RunConfig.Sweep else PROBE_RUN

        fun plays(case: CompiledCase): Boolean = case.claim !is Claim.Arbitrate
    }
}
