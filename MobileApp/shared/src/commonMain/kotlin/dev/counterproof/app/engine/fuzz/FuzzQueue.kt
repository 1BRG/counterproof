package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.util.StableHash

/**
 * One kept probe: its [size], [coverageKey] (a hash of the coverage triples it produced), how often it has been picked
 * for mutation ([picks]) and the [epoch] that added it. [triples] are its sorted coverage triple ids (see [CoverageSpace]).
 */
class QueueEntry internal constructor(
    val probe: Probe,
    val size: ProbeSize,
    val coverageKey: Long,
    val picks: Int,
    val epoch: Int,
    internal val triples: IntArray,
    internal val serial: Long,
) {
    /** Number of `(lane, atomId, outcome)` triples this probe produced. */
    val coverage: Int get() = triples.size

    internal fun withPicks(extra: Int): QueueEntry = QueueEntry(probe, size, coverageKey, picks + extra, epoch, triples, serial)

    override fun toString(): String = "QueueEntry(coverage=$coverage, picks=$picks, epoch=$epoch, size=$size)"
}

/**
 * The `(lane, atomId, outcome)` triple space of a case: triple id `offset[lane] + 2 * atomId + (outcome ? 1 : 0)`.
 */
class CoverageSpace(atomCounts: List<Int>) {
    private val offsets = IntArray(atomCounts.size + 1).also { o -> for (i in atomCounts.indices) o[i + 1] = o[i] + 2 * atomCounts[i] }

    /** Number of triples that exist. */
    val total: Int get() = offsets.last()

    fun offset(lane: Int): Int = offsets[lane]

    fun id(lane: Int, atomId: Int, outcome: Boolean): Int = offsets[lane] + 2 * atomId + if (outcome) 1 else 0
}

/**
 * The fuzzer's corpus (blueprint Section 4.3): at most [capacity] entries, in insertion order. The epoch merge adds an
 * entry only when its coverage gain is positive. On overflow the largest entry by `ProbeSize` that contributes no unique
 * triple is evicted (ties: the newest); when every entry holds a unique triple, the largest entry other than the one just
 * added goes. Not thread-safe: workers read an immutable [snapshot], only the merge mutates.
 */
class FuzzQueue(tripleCount: Int, val capacity: Int = CAPACITY) {
    init {
        require(capacity >= 1) { "capacity must be at least 1" }
    }

    private val entries = ArrayList<QueueEntry>()
    private val owners = IntArray(tripleCount)
    private var nextSerial = 0L

    val size: Int get() = entries.size

    /** An immutable copy of the entries, in insertion order. */
    fun snapshot(): List<QueueEntry> = entries.toList()

    /** Adds [counts]`[i]` picks to entry `i` (indices of the current entries, i.e. of the epoch-start snapshot). */
    fun addPicks(counts: IntArray) {
        for (i in counts.indices) {
            if (counts[i] != 0 && i < entries.size) entries[i] = entries[i].withPicks(counts[i])
        }
    }

    /** Appends [probe] with its sorted coverage [triples]; returns the evicted entry, if the queue overflowed. */
    fun insert(probe: Probe, triples: IntArray, epoch: Int, size: ProbeSize = ProbeSize.of(probe)): QueueEntry? {
        val entry = QueueEntry(probe, size, coverageKey(triples), 0, epoch, triples, nextSerial++)
        entries += entry
        for (t in triples) owners[t]++
        if (entries.size <= capacity) return null
        val gone = entries.removeAt(victim(entry))
        for (t in gone.triples) owners[t]--
        return gone
    }

    /** The index to evict: the largest entry with no unique triple, else the largest other than [added]. */
    private fun victim(added: QueueEntry): Int {
        var best = -1
        var fallback = -1
        for (i in entries.indices) {
            val e = entries[i]
            if (e === added) continue
            if (fallback < 0 || larger(e, entries[fallback])) fallback = i
            if (e.triples.all { owners[it] >= 2 } && (best < 0 || larger(e, entries[best]))) best = i
        }
        return if (best >= 0) best else fallback
    }

    /** Larger by `ProbeSize`; on a tie the newer entry counts as larger (it is the one evicted). */
    private fun larger(a: QueueEntry, b: QueueEntry): Boolean {
        val c = a.size.compareTo(b.size)
        return c > 0 || (c == 0 && a.serial > b.serial)
    }

    companion object {
        const val CAPACITY = 512

        /** The weight unit of [select]: an entry with `p` picks weighs `WEIGHT_UNIT / (1 + p)` (at least 1). */
        const val WEIGHT_UNIT = 1L shl 20

        /**
         * Picks an index of [entries] with weight `1 / (1 + picks)`, where picks include [extraPicks] (the picks this batch
         * has already made). Integer weights keep the draw identical on every platform. Requires a non-empty list.
         */
        fun select(entries: List<QueueEntry>, rng: Rng, extraPicks: IntArray? = null): Int {
            require(entries.isNotEmpty()) { "cannot select from an empty queue" }
            var total = 0L
            for (i in entries.indices) total += weight(entries[i].picks + (extraPicks?.get(i) ?: 0))
            var r = rng.nextLong(0L, total - 1)
            for (i in entries.indices) {
                val w = weight(entries[i].picks + (extraPicks?.get(i) ?: 0))
                if (r < w) return i
                r -= w
            }
            return entries.lastIndex
        }

        fun weight(picks: Int): Long = maxOf(1L, WEIGHT_UNIT / (1L + picks.coerceAtLeast(0)))

        /** FNV-1a over the triple ids. */
        fun coverageKey(triples: IntArray): Long {
            var h = StableHash.OFFSET_BASIS
            for (t in triples) h = (h xor t.toLong()) * StableHash.PRIME
            return h
        }
    }
}
