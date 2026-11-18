package dev.counterproof.app.engine.proximity

/** One lane's output chip under the Gauge: the printable result or trap, and its behaviour block (-1 = not compared). */
data class OutputPreview(val lane: Int, val text: String, val trapped: Boolean, val block: Int)

/**
 * What the Proximity Gauge shows for one probe (blueprint Section 4.1).
 *
 * - [proximity]: 0..1; exactly 1.0 when the probe splits, at most 0.99 otherwise (even when the target is reached).
 * - [gateIndex] / [gateCount]: the ladder; `gateIndex == gateCount` when every gate of the best chain passed.
 * - [gateText]: the current gate in Kite source (`a[i] == a[i - 1]`, `!(x > 3)`), the failed rule's message for an
 *   invalid probe, or null for a sealed lane until it is revealed.
 */
data class GaugeReading(
    val valid: Boolean,
    val proximity: Float,
    val gateIndex: Int,
    val gateCount: Int,
    val gateText: String?,
    val gateLane: Int?,
    val gateLine: Int?,
    val targetKind: TargetKind,
    val split: Boolean,
    val outputs: List<OutputPreview>,
) {
    companion object {
        /** The cap for a probe that does not split. */
        const val NO_SPLIT_CAP = 0.99f
    }
}
