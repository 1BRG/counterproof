package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize

/**
 * One accepted reduction step, or the final frame ([done]). [minimal] is true only on the last frame, and only if the
 * evaluation budget was not hit: the result is then 1-minimal (no candidate of any pass still fails).
 */
data class ShrinkFrame(
    val probe: Probe,
    val pass: String,
    val evaluations: Int,
    val sizeBefore: ProbeSize,
    val sizeAfter: ProbeSize,
    val done: Boolean,
    val minimal: Boolean,
)
