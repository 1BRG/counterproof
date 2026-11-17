package dev.counterproof.app.engine.vm

/**
 * Kite's `IntMap`: an `Int -> Int` open-addressing table with linear probing, power-of-two capacity and a load
 * factor of at most 0.5. Lookups never depend on insertion order, and every ordered view ([sortedKeys]) is sorted
 * by key, so serialised and hashed forms are insertion-order independent.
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

    private fun indexOf(key: Int): Int {
        val mask = keys.size - 1
        var i = mix(key) and mask
        while (used[i] && keys[i] != key) i = (i + 1) and mask
        return i
    }

    fun get(key: Int, default: Int): Int {
        val i = indexOf(key)
        return if (used[i]) values[i] else default
    }

    fun containsKey(key: Int): Boolean = used[indexOf(key)]

    /** Inserts or replaces; returns true when [key] was new. */
    fun put(key: Int, value: Int): Boolean {
        var i = indexOf(key)
        if (used[i]) {
            values[i] = value
            return false
        }
        if ((size + 1) * 2 > keys.size) {
            grow()
            i = indexOf(key)
        }
        used[i] = true
        keys[i] = key
        values[i] = value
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

    private fun grow() {
        val oldKeys = keys
        val oldValues = values
        val oldUsed = used
        keys = IntArray(oldKeys.size * 2)
        values = IntArray(oldKeys.size * 2)
        used = BooleanArray(oldKeys.size * 2)
        for (i in oldKeys.indices) {
            if (!oldUsed[i]) continue
            val j = indexOf(oldKeys[i])
            used[j] = true
            keys[j] = oldKeys[i]
            values[j] = oldValues[i]
        }
    }

    private companion object {
        fun mix(key: Int): Int {
            val h = key * -0x61c88647 // 0x9E3779B9, Fibonacci hashing
            return h xor (h ushr 16)
        }
    }
}
