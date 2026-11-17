package dev.counterproof.app.engine.probe.mutate

import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Rng

/**
 * Operators over arrays, strings and interval lists. Outputs may break length bounds; [Mutator] repairs them.
 */
object SequenceMutators {
    const val ARRAY_OPERATORS = 10
    const val STRING_OPERATORS = 5
    const val INTERVAL_OPERATORS = 7

    /**
     * Arrays: change one element, insert, delete, duplicate a run, swap two, reverse a subrange, sort a subrange,
     * copy a neighbour, set an element to a boundary, splice from a [donors] array.
     */
    fun mutateArray(values: List<Long>, lo: Long, hi: Long, bits: Int, rng: Rng, donors: List<List<Long>> = emptyList()): List<Long> {
        val a = values.toMutableList()
        fun fresh(): Long = if (rng.nextBoolean()) rng.nextLong(lo, hi) else rng.nextLong(-16L, 16L).coerceIn(lo, hi)
        val op = rng.nextInt(ARRAY_OPERATORS)
        if (a.isEmpty() && op != 9) {
            a += fresh()
            return a
        }
        when (op) {
            0 -> {
                val i = rng.nextInt(a.size)
                a[i] = ScalarMutators.mutate(a[i], lo, hi, bits, rng)
            }

            1 -> a.add(rng.nextInt(a.size + 1), fresh())

            2 -> a.removeAt(rng.nextInt(a.size))

            3 -> duplicateRun(a, rng)

            4 -> swapTwo(a, rng)

            5 -> {
                val (i, j) = subrange(a.size, rng)
                a.subList(i, j).reverse()
            }

            6 -> {
                val (i, j) = subrange(a.size, rng)
                a.subList(i, j).sort()
            }

            7 -> if (a.size >= 2) {
                val i = rng.nextInt(1, a.size - 1)
                if (rng.nextBoolean()) a[i] = a[i - 1] else a[i - 1] = a[i]
            } else {
                a += a[0]
            }

            8 -> a[rng.nextInt(a.size)] = when (rng.nextInt(3)) {
                0 -> lo
                1 -> hi
                else -> 0L.coerceIn(lo, hi)
            }

            else -> {
                val donor = donors.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { rng.pick(it) }
                if (donor == null) {
                    a.add(rng.nextInt(a.size + 1), fresh())
                } else {
                    val cut = rng.nextInt(a.size + 1)
                    val from = rng.nextInt(donor.size)
                    return a.subList(0, cut) + donor.subList(from, donor.size)
                }
            }
        }
        return a
    }

    /** Strings: change one character, insert, delete, repeat a block, swap two characters. */
    fun mutateString(s: String, type: ParamType.StrP, rng: Rng): String {
        val alphabet = type.alphabet.ifEmpty { "a" }
        fun fresh(): Char = alphabet[rng.nextInt(alphabet.length)]
        val a = s.toMutableList()
        if (a.isEmpty()) return fresh().toString()
        when (rng.nextInt(STRING_OPERATORS)) {
            0 -> a[rng.nextInt(a.size)] = fresh()
            1 -> a.add(rng.nextInt(a.size + 1), fresh())
            2 -> a.removeAt(rng.nextInt(a.size))
            3 -> duplicateRun(a, rng)
            else -> swapTwo(a, rng)
        }
        return a.toCharArray().concatToString()
    }

    /** Intervals: shift, stretch, make touching with a neighbour, nest inside a neighbour, insert, delete, swap two. */
    fun mutateIntervals(items: List<IntervalV>, type: ParamType.IntervalsP, rng: Rng): List<IntervalV> {
        val lo = type.min.toLong()
        val hi = type.max.toLong()
        fun make(a: Long, b: Long): IntervalV {
            val x = a.coerceIn(lo, hi).toInt()
            val y = b.coerceIn(lo, hi).toInt()
            return IntervalV(minOf(x, y), maxOf(x, y))
        }
        fun fresh(): IntervalV {
            val anchor = if (items.isEmpty()) 0L.coerceIn(lo, hi) else items[rng.nextInt(items.size)].start.toLong()
            val a = anchor + rng.nextLong(-8L, 8L)
            return make(a, a + rng.nextLong(0L, 8L))
        }
        val a = items.toMutableList()
        val op = rng.nextInt(INTERVAL_OPERATORS)
        if (a.isEmpty() || (a.size < 2 && (op == 2 || op == 3 || op == 6))) {
            a.add(rng.nextInt(a.size + 1), fresh())
            return a
        }
        val i = rng.nextInt(a.size)
        val cur = a[i]
        when (op) {
            0 -> {
                val d = rng.nextLong(1L, 8L) * if (rng.nextBoolean()) 1 else -1
                a[i] = make(cur.start + d, cur.end + d)
            }

            1 -> {
                val d = rng.nextLong(1L, 8L)
                a[i] = if (rng.nextBoolean()) make(cur.start - d, cur.end.toLong()) else make(cur.start.toLong(), cur.end + d)
            }

            2 -> {
                val k = rng.nextInt(a.size - 1)
                val next = a[k + 1]
                a[k + 1] = IntervalV(a[k].end, maxOf(a[k].end, next.end))
            }

            3 -> {
                val j = if (i == 0) {
                    1
                } else if (i == a.size - 1 || rng.nextBoolean()) {
                    i - 1
                } else {
                    i + 1
                }
                val nb = a[j]
                val x = rng.nextLong(nb.start.toLong(), nb.end.toLong())
                val y = rng.nextLong(x, nb.end.toLong())
                a[i] = IntervalV(x.toInt(), y.toInt())
            }

            4 -> a.add(rng.nextInt(a.size + 1), fresh())

            5 -> a.removeAt(i)

            else -> swapTwo(a, rng)
        }
        return a
    }

    /** A random non-empty `[from, to)` subrange of `0 until size` (size >= 1). */
    private fun subrange(size: Int, rng: Rng): Pair<Int, Int> {
        val i = rng.nextInt(size)
        val j = rng.nextInt(i + 1, size)
        return Pair(i, j)
    }

    private fun <T> duplicateRun(a: MutableList<T>, rng: Rng) {
        val i = rng.nextInt(a.size)
        val len = rng.nextInt(1, minOf(4, a.size - i))
        val run = a.subList(i, i + len).toList()
        a.addAll(i + len, run)
    }

    private fun <T> swapTwo(a: MutableList<T>, rng: Rng) {
        val i = rng.nextInt(a.size)
        val j = rng.nextInt(a.size)
        val t = a[i]
        a[i] = a[j]
        a[j] = t
    }
}
