package dev.counterproof.app.engine.vm

/**
 * Kite's `IntMap`: an `Int -> Int` open-addressing table with linear probing, power-of-two capacity and a load
 * factor of at most 0.5.
 *
 * The layout is insertion-order independent (blueprint Section 3.1): this is an ordered hash table (Amble & Knuth,
 * 1974). Along every probe path the keys met before a key `k` are all greater than `k`; an insertion that meets a
 * smaller key takes its slot and carries the displaced key further along. The table contents therefore depend only on
 * the set of keys and the capacity (itself a function of the size), never on the order of `put`s, and a lookup stops
 * at the first empty slot or the first smaller key. Every ordered view ([sortedKeys]) is sorted by key.
 */
class IntMapImpl(initialCapacity: Int = 8) {
    private var keys = IntArray(initialCapacity)
    private var values = IntArray(initialCapacity)
    private var used = BooleanArray(initialCapacity)

    var size: Int = 0
        private set

    val capacity: Int get() = keys.size

    init {
        require(initialCapacity >= 2 && initialCapacity and (initialCapacity - 1) == 0) { "Capacity must be a power of two" }
    }

    /** The slot holding [key], or -1. */
    private fun find(key: Int): Int {
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (used[i]) {
            val k = keys[i]
            if (k == key) return i
            if (k < key) return -1
            i = (i + 1) and mask
        }
        return -1
    }

    fun get(key: Int, default: Int): Int {
        val i = find(key)
        return if (i >= 0) values[i] else default
    }

    fun containsKey(key: Int): Boolean = find(key) >= 0

    /** Inserts or replaces; returns true when [key] was new. */
    fun put(key: Int, value: Int): Boolean {
        val existing = find(key)
        if (existing >= 0) {
            values[existing] = value
            return false
        }
        if ((size + 1) * 2 > keys.size) grow()
        insertNew(key, value)
        size++
        return true
    }

    /** All keys in ascending order. */
    fun sortedKeys(): IntArray {
        val out = IntArray(size)
        var o = 0
        for (i in keys.indices) if (used[i]) out[o++] = keys[i]
        out.sort()
        return out
    }

    /** An independent copy with the same slot layout (keyframes). */
    fun copy(): IntMapImpl {
        val c = IntMapImpl(keys.size)
        keys.copyInto(c.keys)
        values.copyInto(c.values)
        used.copyInto(c.used)
        c.size = size
        return c
    }

    /** The key in each slot, or null for an empty slot (for layout tests and keyframe inspection). */
    internal fun slotKeys(): List<Int?> = List(keys.size) { if (used[it]) keys[it] else null }

    /** Places a key known to be absent, displacing smaller keys along its probe path. */
    private fun insertNew(key: Int, value: Int) {
        val mask = keys.size - 1
        var k = key
        var v = value
        var i = mix(k) and mask
        while (used[i]) {
            if (keys[i] < k) {
                val dk = keys[i]
                val dv = values[i]
                keys[i] = k
                values[i] = v
                k = dk
                v = dv
            }
            i = (i + 1) and mask
        }
        used[i] = true
        keys[i] = k
        values[i] = v
    }

    private fun grow() {
        val oldKeys = keys
        val oldValues = values
        val oldUsed = used
        keys = IntArray(oldKeys.size * 2)
        values = IntArray(oldKeys.size * 2)
        used = BooleanArray(oldKeys.size * 2)
        for (i in oldKeys.indices) if (oldUsed[i]) insertNew(oldKeys[i], oldValues[i])
    }

    private companion object {
        fun mix(key: Int): Int {
            val h = key * -0x61c88647 // 0x9E3779B9, Fibonacci hashing
            return h xor (h ushr 16)
        }
    }
}
