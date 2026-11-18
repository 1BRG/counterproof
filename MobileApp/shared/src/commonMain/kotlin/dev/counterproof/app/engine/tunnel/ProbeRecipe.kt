package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.probe.Probe
import kotlinx.serialization.Serializable

/**
 * A reproducible Stress witness (blueprint Section 4.5): brush [family] at [size] with an `Rng` seeded from
 * `(seed, size)`, the other parameters taken from [defaults]. It expands to the same probe on every device, so Stress
 * capsules and complexity-guard violations store the recipe, not the data. Expansion lives in the Wind Tunnel (Epic 9).
 */
@Serializable
data class ProbeRecipe(val family: String, val size: Int, val seed: Long, val defaults: Probe)
