package dev.counterproof.app.engine.probe

/**
 * The engine's only source of randomness: xoshiro256** seeded by SplitMix64. Its sequence is part of the app's
 * contract (fuzzer epochs, bots and capsules replay from a seed), so never substitute `kotlin.random.Random`.
 */
class Rng(seed: Long) {
    private var s0: Long
    private var s1: Long
    private var s2: Long
    private var s3: Long

    init {
        var x = seed
        fun splitMix(): Long {
            x += GOLDEN
            var z = x
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xBF58476D1CE4E5B9
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94D049BB133111EB
            return z xor (z ushr 31)
        }
        s0 = splitMix()
        s1 = splitMix()
        s2 = splitMix()
        s3 = splitMix()
        if ((s0 or s1 or s2 or s3) == 0L) s0 = GOLDEN
    }

    fun nextLong(): Long {
        val result = (s1 * 5).rotateLeft(7) * 9
        val t = s1 shl 17
        s2 = s2 xor s0
        s3 = s3 xor s1
        s1 = s1 xor s2
        s0 = s0 xor s3
        s2 = s2 xor t
        s3 = s3.rotateLeft(45)
        return result
    }

    fun nextULong(): ULong = nextLong().toULong()

    fun nextInt(): Int = (nextLong() ushr 32).toInt()

    /** Uniform in `0 until bound`; [bound] must be positive. */
    fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound must be positive: $bound" }
        return nextLong(0L, bound - 1L).toInt()
    }

    fun nextInt(minInclusive: Int, maxInclusive: Int): Int = nextLong(minInclusive.toLong(), maxInclusive.toLong()).toInt()

    /** Uniform in `minInclusive..maxInclusive` without modulo bias. */
    fun nextLong(minInclusive: Long, maxInclusive: Long): Long {
        require(minInclusive <= maxInclusive) { "empty range $minInclusive..$maxInclusive" }
        val range = (maxInclusive - minInclusive).toULong() + 1uL
        if (range == 0uL) return nextLong() // the full 64-bit range
        val threshold = (0uL - range) % range
        while (true) {
            val r = nextULong()
            if (r >= threshold) return minInclusive + (r % range).toLong()
        }
    }

    fun nextBoolean(): Boolean = nextLong() < 0L

    fun <T> pick(items: List<T>): T {
        require(items.isNotEmpty()) { "cannot pick from an empty list" }
        return items[nextInt(items.size)]
    }

    /** Fisher–Yates, in place. */
    fun <T> shuffle(list: MutableList<T>) {
        for (i in list.size - 1 downTo 1) {
            val j = nextInt(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
    }

    /** An independent stream derived from the current state and [salt]. Does not advance this generator. */
    fun fork(salt: Long): Rng = Rng(s0 xor s1.rotateLeft(13) xor s2.rotateLeft(29) xor s3.rotateLeft(43) xor (salt * GOLDEN))

    private companion object {
        const val GOLDEN = -0x61c8864680b583ebL // 0x9E3779B97F4A7C15
    }
}
