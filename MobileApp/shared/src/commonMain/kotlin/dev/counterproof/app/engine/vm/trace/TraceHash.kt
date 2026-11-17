package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.util.StableHash
import kotlinx.serialization.Serializable

/** The 128-bit fingerprint of a run plus its step and fuel totals. */
@Serializable
data class TraceHash(val hi: Long, val lo: Long, val steps: Long, val fuel: Long) {
    /** 32 lowercase hex characters (`hi` then `lo`). */
    val hex: String get() = StableHash.hex(hi) + StableHash.hex(lo)
}
