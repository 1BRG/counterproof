package dev.counterproof.app.engine.vm

/** A VM heap cell group; slots refer to objects by their index in [Heap]. */
sealed class HeapObject {
    class Str(val value: String) : HeapObject()

    class Ints(val a: IntArray) : HeapObject()

    class Longs(val a: LongArray) : HeapObject()

    class Bools(val a: BooleanArray) : HeapObject()

    class IntervalObj(val start: Int, val end: Int) : HeapObject()

    class EdgeObj(val u: Int, val v: Int, val w: Int) : HeapObject()

    /** `List<T>` / `MutableList<T>`; elements are slot values (primitives, or handles for String/Interval/Edge). */
    class ListObj(var data: LongArray, var size: Int) : HeapObject() {
        fun add(v: Long) {
            if (size == data.size) data = data.copyOf(maxOf(4, size * 2))
            data[size++] = v
        }
    }

    class IntMapObj(val map: IntMapImpl) : HeapObject()

    /**
     * A graph with edges [eu]/[ev]/[ew] in input order. The adjacency of node `x` is `adjTo/adjW[adjStart[x] until
     * adjStart[x + 1]]`, in input edge order; an undirected edge `(u, v, w)` appears under both `u` and `v`.
     */
    class GraphObj(val n: Int, val directed: Boolean, val eu: IntArray, val ev: IntArray, val ew: IntArray) : HeapObject() {
        val m: Int get() = eu.size
        val adjStart = IntArray(n + 1)
        val adjTo: IntArray
        val adjW: IntArray

        init {
            for (i in eu.indices) {
                adjStart[eu[i] + 1]++
                if (!directed) adjStart[ev[i] + 1]++
            }
            for (x in 0 until n) adjStart[x + 1] += adjStart[x]
            adjTo = IntArray(adjStart[n])
            adjW = IntArray(adjStart[n])
            val fill = adjStart.copyOf(n)
            for (i in eu.indices) {
                var k = fill[eu[i]]++
                adjTo[k] = ev[i]
                adjW[k] = ew[i]
                if (!directed) {
                    k = fill[ev[i]]++
                    adjTo[k] = eu[i]
                    adjW[k] = ew[i]
                }
            }
        }

        fun degree(x: Int): Int = adjStart[x + 1] - adjStart[x]
    }

    /** False for the objects no instruction can change after allocation (shared between keyframes as is). */
    val isMutable: Boolean get() = this is Ints || this is Longs || this is Bools || this is ListObj || this is IntMapObj

    /** An independent copy of a mutable object; immutable objects are returned as they are. */
    fun mutableCopy(): HeapObject = when (this) {
        is Ints -> Ints(a.copyOf())
        is Longs -> Longs(a.copyOf())
        is Bools -> Bools(a.copyOf())
        is ListObj -> ListObj(data.copyOf(), size)
        is IntMapObj -> IntMapObj(map.copy())
        else -> this
    }
}
