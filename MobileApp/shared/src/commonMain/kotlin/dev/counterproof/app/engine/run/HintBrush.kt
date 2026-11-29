package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.brush.Brush
import dev.counterproof.app.engine.proximity.GaugeReading

/**
 * The brush the Hint popover offers as its one-tap Apply (see [BenchEngine.selectHintBrush]): a valid probe that does
 * not split (so the hint never solves the puzzle for the player) with the highest closeness among the candidates, the
 * [probe] it produces and its Gauge [reading].
 */
data class HintBrush(val brush: Brush, val probe: Probe, val reading: GaugeReading)
