package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.util.Bits

/**
 * Two independent 64-bit lanes (FNV-1a and a SplitMix64 finaliser) over the run's words. Words are fed in this
 * order: `vmVersion`; the canonical probe bytes, length-prefixed; per step its site id and frame depth; per store
 * its location word and value; at the end the canonical result bytes (length-prefixed) or `-(trapOrdinal + 1)`,
 * then fuel and steps. Nothing is fed while ghost mode is on.
 */
class TraceHasher {
    private var h1 = 0xcbf29ce484222325uL.toLong()
    private var h2 = 0x9E3779B97F4A7C15uL.toLong()

    fun word(x: Long) {
        h1 = (h1 xor x) * 0x100000001b3L
        var z = h2 + x
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBuL.toLong()
        h2 = z xor (z ushr 31)
    }

    /** The length, then the bytes packed little-endian 8 per word (the last word zero-padded). */
    fun bytes(b: ByteArray) {
        word(b.size.toLong())
        var i = 0
        while (i < b.size) {
            word(Bits.readLongLe(b, i))
            i += 8
        }
    }

    fun finish(steps: Long, fuel: Long) = TraceHash(hi = h1, lo = h2, steps = steps, fuel = fuel)
}
