package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.yield

/**
 * Greedy hierarchical reduction (blueprint Section 4.4). Passes run coarse to fine; within a pass, the first candidate
 * that still [holds] is accepted and the pass restarts from it. The loop repeats over all passes until none makes
 * progress or the evaluation budget runs out. Every accepted candidate is strictly smaller by `ProbeSize` (see
 * [admissible]), so the loop terminates; ending within budget means the result is 1-minimal.
 *
 * [reduce] is a cold flow that checks for cancellation between evaluations; [minimize] runs the same search to the end
 * without suspending (the clusterer reduces inside the fuzzer's atomic epoch merge) and returns the final frame.
 */
class Shrinker(private val passes: List<ShrinkPass>, private val schema: InputSchema, private val holds: (Probe) -> Boolean) {
    fun reduce(start: Probe, budget: ShrinkBudget = ShrinkBudget.Default): Flow<ShrinkFrame> = flow {
        val last = search(
            start,
            budget,
            tick = { evaluations -> if (evaluations % 16 == 0) yield() else currentCoroutineContext().ensureActive() },
            accepted = { emit(it) },
        )
        emit(last)
    }

    /** The same search as [reduce], run to the end without suspending; returns the final (done) frame. */
    fun minimize(start: Probe, budget: ShrinkBudget = ShrinkBudget.Default): ShrinkFrame = search(start, budget, tick = {}, accepted = {})

    private inline fun search(start: Probe, budget: ShrinkBudget, tick: (Int) -> Unit, accepted: (ShrinkFrame) -> Unit): ShrinkFrame {
        var current = start
        var evaluations = 0
        var exhausted = false
        var improved = true
        while (improved && !exhausted) {
            improved = false
            for (pass in passes) {
                var restart = true
                while (restart && !exhausted) {
                    restart = false
                    for (candidate in pass.candidates(current, schema)) {
                        if (evaluations >= budget.maxEvaluations) {
                            exhausted = true
                            break
                        }
                        evaluations++
                        tick(evaluations)
                        if (holds(candidate)) {
                            accepted(ShrinkFrame(candidate, pass.name, evaluations, ProbeSize.of(current), ProbeSize.of(candidate), done = false, minimal = false))
                            current = candidate
                            improved = true
                            restart = true // regenerate candidates from the smaller probe
                            break
                        }
                    }
                }
                if (exhausted) break
            }
        }
        val size = ProbeSize.of(current)
        return ShrinkFrame(current, "done", evaluations, size, size, done = true, minimal = !exhausted)
    }
}
