package dev.counterproof.app.engine.fuzz.guards

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import kotlinx.serialization.Serializable

/** Lane [lane] broke [guard] on [probe] (or, for a complexity guard, on the probe [recipe] expands to). */
@Serializable
data class GuardViolation(val guard: Guard, val lane: Int, val probe: Probe, val detail: String, val recipe: ProbeRecipe? = null)

/**
 * The per-probe guard oracle the run facade consults for `FailureSignature.GuardStill` and for guard splits.
 * [GuardChecker] is the engine's default; [None] reports no violation, so guard signatures never hold and no guard split
 * is ever claimed — the engine stays sound, it only finds fewer splits.
 */
fun interface GuardCheck {
    /** The violation of [guard] by lane [lane] on the (valid) [probe], or null when the guard holds. */
    fun check(case: CompiledCase, guard: Guard, lane: Int, probe: Probe): GuardViolation?

    /**
     * A checker bound to [case] that may keep reusable VM state between calls (a reduction or a fuzz worker checks
     * thousands of probes). The result is confined: use it from one coroutine at a time. The default delegates to [check].
     */
    fun bind(case: CompiledCase): BoundGuardCheck = BoundGuardCheck { guard, lane, probe -> check(case, guard, lane, probe) }

    companion object {
        val None = GuardCheck { _, _, _, _ -> null }
    }
}

/** A [GuardCheck] bound to one case (see [GuardCheck.bind]); not safe for concurrent use. */
fun interface BoundGuardCheck {
    fun check(guard: Guard, lane: Int, probe: Probe): GuardViolation?
}
