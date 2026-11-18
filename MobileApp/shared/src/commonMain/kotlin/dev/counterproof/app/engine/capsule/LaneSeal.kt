package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.vm.TrapKind
import kotlinx.serialization.Serializable

/**
 * What one lane must reproduce for a sealed probe (blueprint Section 4.5): its canonical result bytes as hex, or the
 * trap kind, plus the step and fuel counts and both trace-hash words. Stored in capsules and in each bundled case's
 * `referenceSeals`, keyed by platform.
 */
@Serializable
data class LaneSeal(
    val lane: Int,
    val resultHex: String? = null,
    val trapKind: TrapKind? = null,
    val steps: Long,
    val fuel: Long,
    val hashHi: Long,
    val hashLo: Long,
)
