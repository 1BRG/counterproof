package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.Rng

/**
 * Birthday search for two distinct strings with equal polynomial hash `h = h * base + ch.code` (mod [modulus], or
 * wrapping 64-bit when `modulus <= 0`). Draw `i` is regenerated from `(seed, i)`, so the 2^18-slot open-addressing
 * table stores only `hash -> draw index`. For a modulus near 10^9 a pair turns up after about 40,000 draws.
 */
object CollisionSearch {
    const val TABLE_BITS = 18
    const val TABLE_SIZE = 1 shl TABLE_BITS
    private const val MASK = TABLE_SIZE - 1
    private const val MAX_STORED = TABLE_SIZE / 4 * 3

    /** Returns a colliding pair, or `(s, s')` of two plain draws when [maxDraws] is exhausted (no collision found). */
    fun findPair(
        alphabet: String,
        length: Int = 8,
        base: Long = 131L,
        modulus: Long = 1_000_000_007L,
        rng: Rng,
        maxDraws: Int = 400_000,
    ): Pair<String, String> {
        val seed = rng.nextLong()
        return search(alphabet, length, base, modulus, seed, maxDraws)
            ?: Pair(draw(seed, 0, alphabet, length), draw(seed, 1, alphabet, length))
    }

    /** Like [findPair], but `null` when no collision exists within [maxDraws] (or the alphabet has one character). */
    fun findPairOrNull(
        alphabet: String,
        length: Int = 8,
        base: Long = 131L,
        modulus: Long = 1_000_000_007L,
        rng: Rng,
        maxDraws: Int = 400_000,
    ): Pair<String, String>? = search(alphabet, length, base, modulus, rng.nextLong(), maxDraws)

    /** The polynomial hash the search targets. */
    fun hash(s: String, base: Long, modulus: Long): Long {
        if (modulus <= 0L) {
            var h = 0L
            for (c in s) h = h * base + c.code
            return h
        }
        val b = floorMod(base, modulus)
        var h = 0L
        for (c in s) h = addMod(mulMod(h, b, modulus), c.code.toLong() % modulus, modulus)
        return h
    }

    private fun search(alphabet: String, length: Int, base: Long, modulus: Long, seed: Long, maxDraws: Int): Pair<String, String>? {
        if (length <= 0 || alphabet.toSet().size < 2) return null
        val keys = LongArray(TABLE_SIZE)
        val ids = IntArray(TABLE_SIZE) { -1 }
        var stored = 0
        for (i in 0 until maxDraws) {
            val h = hash(draw(seed, i, alphabet, length), base, modulus)
            var slot = (mix(h) and MASK.toLong()).toInt()
            var duplicate = false
            while (ids[slot] != -1) {
                if (keys[slot] == h) {
                    val first = draw(seed, ids[slot], alphabet, length)
                    val second = draw(seed, i, alphabet, length)
                    if (first != second) return Pair(first, second)
                    duplicate = true
                    break
                }
                slot = (slot + 1) and MASK
            }
            if (!duplicate && stored < MAX_STORED) {
                keys[slot] = h
                ids[slot] = i
                stored++
            }
        }
        return null
    }

    private fun draw(seed: Long, index: Int, alphabet: String, length: Int): String {
        val r = Rng(mix(seed xor (index.toLong() * -0x61c8864680b583ebL)))
        val chars = CharArray(length) { alphabet[r.nextInt(alphabet.length)] }
        return chars.concatToString()
    }

    /** The SplitMix64 finaliser. */
    private fun mix(x: Long): Long {
        var z = x
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    private fun floorMod(a: Long, m: Long): Long {
        val r = a % m
        return if (r < 0) r + m else r
    }

    /** `(a + b) mod m` for `a, b in 0 until m`, without overflow. */
    private fun addMod(a: Long, b: Long, m: Long): Long = if (a >= m - b) a - (m - b) else a + b

    /** `(a * b) mod m` for `a, b in 0 until m`, without overflow (shift-and-add when the product may not fit). */
    private fun mulMod(a: Long, b: Long, m: Long): Long {
        if (m <= 1L shl 31) return a * b % m
        var result = 0L
        var x = a
        var y = b
        while (y > 0) {
            if (y and 1L == 1L) result = addMod(result, x, m)
            x = addMod(x, x, m)
            y = y ushr 1
        }
        return result
    }
}
