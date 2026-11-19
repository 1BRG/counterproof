package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.casefile.Guard

/**
 * One fuzzing session's parameters (blueprint Section 4.3). [activeLanes] are the lanes not yet struck; [guards] the
 * enabled guards (complexity guards are ignored per probe). Epoch `e`, batch `b` draws from `Rng(seed xor (e shl 20) xor b)`.
 *
 * The session stops when one active lane is left, after [stableEpochsToStop] epochs with no new class and no new
 * coverage, or after [maxEpochs] epochs. Brushes and uniform draws build sequences of at most [maxProbeElements].
 */
data class FuzzConfig(
    val seed: Long,
    val activeLanes: Set<Int>,
    val guards: List<Guard>,
    val batchSize: Int = 256,
    val batchesPerEpoch: Int = 8,
    val maxEpochs: Int = 2_000,
    val stableEpochsToStop: Int = 40,
    val maxProbeElements: Int = 64,
) {
    init {
        require(batchSize >= 1) { "batchSize must be at least 1" }
        require(batchesPerEpoch >= 1) { "batchesPerEpoch must be at least 1" }
        require(maxEpochs >= 0) { "maxEpochs must not be negative" }
        require(stableEpochsToStop >= 1) { "stableEpochsToStop must be at least 1" }
        require(maxProbeElements >= 0) { "maxProbeElements must not be negative" }
    }

    /** The guards checked on single probes (all but complexity, which the Wind Tunnel sweeps). */
    val probeGuards: List<Guard> get() = guards.filter { it !is Guard.ComplexityBounded }

    /** The seed of batch [batch] of epoch [epoch]; fed to `Rng`, which expands it with SplitMix64. */
    fun batchSeed(epoch: Int, batch: Int): Long = seed xor (epoch.toLong() shl 20) xor batch.toLong()
}
