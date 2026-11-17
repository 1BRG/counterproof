package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.kite.compile.BuiltinId
import dev.counterproof.app.engine.kite.compile.Compiler
import dev.counterproof.app.engine.kite.compile.HeapOpKind
import dev.counterproof.app.engine.util.Bits
import dev.counterproof.app.engine.util.LongMath
import kotlin.math.abs

/**
 * Executes built-ins with the fuel of blueprint Section 3.1, charged on top of the instruction's own 1 fuel and
 * before any allocation (so an oversized request runs out of fuel instead of allocating).
 */
internal object BuiltinDispatch {
    private val IDS = BuiltinId.entries
    private val HEAP_OPS = HeapOpKind.entries

    fun invoke(m: Machine, id: Int, argc: Int) {
        when (IDS[id]) {
            BuiltinId.MAX_INT, BuiltinId.MAX_LONG -> binary(m) { x, y -> maxOf(x, y) }

            BuiltinId.MIN_INT, BuiltinId.MIN_LONG -> binary(m) { x, y -> minOf(x, y) }

            BuiltinId.ABS_INT -> {
                m.charge(1)
                m.push(abs(m.popInt()).toLong())
            }

            BuiltinId.ABS_LONG -> {
                m.charge(1)
                m.push(abs(m.pop()))
            }

            BuiltinId.CODE -> m.charge(1)

            BuiltinId.NEW_INT_ARRAY -> newArray(m) { HeapObject.Ints(IntArray(it)) }

            BuiltinId.NEW_LONG_ARRAY -> newArray(m) { HeapObject.Longs(LongArray(it)) }

            BuiltinId.NEW_BOOL_ARRAY -> newArray(m) { HeapObject.Bools(BooleanArray(it)) }

            BuiltinId.INT_ARRAY_OF -> {
                m.charge(maxOf(1, argc))
                val a = IntArray(argc)
                for (i in argc - 1 downTo 0) a[i] = m.popInt()
                m.push(m.alloc(HeapObject.Ints(a), argc))
            }

            BuiltinId.LONG_ARRAY_OF -> {
                m.charge(maxOf(1, argc))
                val a = LongArray(argc)
                for (i in argc - 1 downTo 0) a[i] = m.pop()
                m.push(m.alloc(HeapObject.Longs(a), argc))
            }

            BuiltinId.BOOL_ARRAY_OF -> {
                m.charge(maxOf(1, argc))
                val a = BooleanArray(argc)
                for (i in argc - 1 downTo 0) a[i] = m.pop() != 0L
                m.push(m.alloc(HeapObject.Bools(a), argc))
            }

            BuiltinId.SIZE -> {
                m.charge(1)
                m.push(sizeOf(m.heap[m.popHandle()]).toLong())
            }

            BuiltinId.LAST_INDEX -> {
                m.charge(1)
                m.push(sizeOf(m.heap[m.popHandle()]) - 1L)
            }

            BuiltinId.COPY_OF -> {
                val obj = m.heap[m.popHandle()]
                val n = sizeOf(obj)
                m.charge(maxOf(1, n))
                m.heap.ensureRoom(maxOf(1, n).toLong())
                val copy = when (obj) {
                    is HeapObject.Ints -> HeapObject.Ints(obj.a.copyOf())
                    is HeapObject.Longs -> HeapObject.Longs(obj.a.copyOf())
                    is HeapObject.Bools -> HeapObject.Bools(obj.a.copyOf())
                    else -> error("copyOf on ${obj::class.simpleName}")
                }
                m.push(m.alloc(copy, n))
            }

            BuiltinId.FILL -> {
                val v = m.pop()
                val h = m.popHandle()
                val obj = m.heap[h]
                m.charge(maxOf(1, sizeOf(obj)))
                when (obj) {
                    is HeapObject.Ints -> obj.a.fill(v.toInt())
                    is HeapObject.Longs -> obj.a.fill(v)
                    is HeapObject.Bools -> obj.a.fill(v != 0L)
                    else -> error("fill on ${obj::class.simpleName}")
                }
                m.heapWrite(Machine.LOC_BULK, h, BULK_FILL, v)
            }

            BuiltinId.REVERSE -> {
                val h = m.popHandle()
                val obj = m.heap[h]
                m.charge(maxOf(1, sizeOf(obj)))
                when (obj) {
                    is HeapObject.Ints -> obj.a.reverse()
                    is HeapObject.Longs -> obj.a.reverse()
                    is HeapObject.Bools -> obj.a.reverse()
                    else -> error("reverse on ${obj::class.simpleName}")
                }
                m.heapWrite(Machine.LOC_BULK, h, BULK_REVERSE, 0)
            }

            BuiltinId.SUM_INT -> {
                val a = (m.heap[m.popHandle()] as HeapObject.Ints).a
                m.charge(maxOf(1, a.size))
                var s = 0
                for (x in a) s += x
                m.push(s.toLong())
            }

            BuiltinId.SUM_LONG -> {
                val a = (m.heap[m.popHandle()] as HeapObject.Longs).a
                m.charge(maxOf(1, a.size))
                var s = 0L
                for (x in a) s += x
                m.push(s)
            }

            BuiltinId.SORT -> {
                val h = m.popHandle()
                when (val obj = m.heap[h]) {
                    is HeapObject.Ints -> {
                        m.charge(LongMath.sortCost(obj.a.size))
                        obj.a.sort()
                    }

                    is HeapObject.Longs -> {
                        m.charge(LongMath.sortCost(obj.a.size))
                        obj.a.sort()
                    }

                    else -> error("sort on ${obj::class.simpleName}")
                }
                m.heapWrite(Machine.LOC_BULK, h, BULK_SORT, 0)
            }

            BuiltinId.SORTED_BY_START, BuiltinId.SORTED_BY_END -> {
                val byStart = IDS[id] == BuiltinId.SORTED_BY_START
                val list = m.heap[m.popHandle()] as HeapObject.ListObj
                m.charge(LongMath.sortCost(list.size))
                m.heap.ensureRoom(maxOf(1, list.size).toLong())
                val heap = m.heap
                // Kotlin's sortedBy is stable on every platform.
                val sorted = List(list.size) { list.data[it] }.sortedBy { handle ->
                    val iv = heap[handle.toInt()] as HeapObject.IntervalObj
                    if (byStart) iv.start else iv.end
                }
                m.push(m.alloc(HeapObject.ListObj(sorted.toLongArray(), sorted.size), sorted.size))
            }

            BuiltinId.STR_LENGTH -> {
                m.charge(1)
                m.push(m.str(m.pop()).length.toLong())
            }

            BuiltinId.STR_SUBSTRING -> {
                val end = m.popInt()
                val start = m.popInt()
                val s = m.str(m.pop())
                if (start < 0 || end > s.length || start > end) {
                    throw VmTrap(TrapKind.IndexOutOfBounds, "begin $start, end $end, length ${s.length}")
                }
                m.charge(maxOf(1, end - start))
                val r = s.substring(start, end)
                m.push(m.alloc(HeapObject.Str(r), r.length))
            }

            BuiltinId.STR_REVERSED -> {
                val s = m.str(m.pop())
                m.charge(maxOf(1, s.length))
                m.heap.ensureRoom(maxOf(1, s.length).toLong())
                m.push(m.alloc(HeapObject.Str(s.reversed()), s.length))
            }

            BuiltinId.STR_CONCAT -> {
                val t = m.str(m.pop())
                val s = m.str(m.pop())
                m.charge(maxOf(1, s.length + t.length))
                m.heap.ensureRoom(maxOf(1, s.length + t.length).toLong())
                m.push(m.alloc(HeapObject.Str(s + t), s.length + t.length))
            }

            BuiltinId.NEW_LIST -> {
                m.charge(1)
                m.push(m.alloc(HeapObject.ListObj(LongArray(4), 0), 1))
            }

            BuiltinId.LIST_OF -> {
                m.charge(maxOf(1, argc))
                val data = LongArray(argc)
                for (i in argc - 1 downTo 0) data[i] = m.pop()
                m.push(m.alloc(HeapObject.ListObj(data, argc), argc))
            }

            BuiltinId.LIST_ADD -> {
                val v = m.pop()
                val h = m.popHandle()
                val list = m.heap[h] as HeapObject.ListObj
                m.charge(1)
                m.heap.charge(1)
                list.add(v)
                m.heapWrite(Machine.LOC_LIST, h, list.size - 1, v)
                m.push(1)
            }

            BuiltinId.LIST_REMOVE_LAST -> {
                val h = m.popHandle()
                val list = m.heap[h] as HeapObject.ListObj
                m.charge(1)
                if (list.size == 0) throw VmTrap(TrapKind.IndexOutOfBounds, "List is empty.")
                val v = list.data[--list.size]
                m.heapWrite(Machine.LOC_BULK, h, BULK_REMOVE_LAST, list.size.toLong())
                m.push(v)
            }

            BuiltinId.LIST_LAST -> {
                val list = m.heap[m.popHandle()] as HeapObject.ListObj
                m.charge(1)
                if (list.size == 0) throw VmTrap(TrapKind.IndexOutOfBounds, "List is empty.")
                m.push(list.data[list.size - 1])
            }

            BuiltinId.LIST_IS_EMPTY -> {
                m.charge(1)
                m.push(if ((m.heap[m.popHandle()] as HeapObject.ListObj).size == 0) 1L else 0L)
            }

            BuiltinId.LIST_IS_NOT_EMPTY -> {
                m.charge(1)
                m.push(if ((m.heap[m.popHandle()] as HeapObject.ListObj).size != 0) 1L else 0L)
            }

            BuiltinId.LIST_CLEAR -> {
                val h = m.popHandle()
                m.charge(1)
                (m.heap[h] as HeapObject.ListObj).size = 0
                m.heapWrite(Machine.LOC_BULK, h, BULK_CLEAR, 0)
            }

            BuiltinId.NEW_INTERVAL -> {
                val end = m.popInt()
                val start = m.popInt()
                m.charge(1)
                m.push(m.alloc(HeapObject.IntervalObj(start, end), 2))
            }

            BuiltinId.INTERVAL_START -> field(m) { (it as HeapObject.IntervalObj).start }

            BuiltinId.INTERVAL_END -> field(m) { (it as HeapObject.IntervalObj).end }

            BuiltinId.NEW_EDGE -> {
                val w = m.popInt()
                val v = m.popInt()
                val u = m.popInt()
                m.charge(1)
                m.push(m.alloc(HeapObject.EdgeObj(u, v, w), 3))
            }

            BuiltinId.EDGE_U -> field(m) { (it as HeapObject.EdgeObj).u }

            BuiltinId.EDGE_V -> field(m) { (it as HeapObject.EdgeObj).v }

            BuiltinId.EDGE_W -> field(m) { (it as HeapObject.EdgeObj).w }

            BuiltinId.GRAPH_N -> field(m) { (it as HeapObject.GraphObj).n }

            BuiltinId.GRAPH_M -> field(m) { (it as HeapObject.GraphObj).m }

            BuiltinId.GRAPH_DEGREE -> {
                val u = m.popInt()
                val g = m.heap[m.popHandle()] as HeapObject.GraphObj
                m.charge(1)
                checkIndex(u, g.n, "node")
                m.push(g.degree(u).toLong())
            }

            BuiltinId.GRAPH_NEIGHBOR, BuiltinId.GRAPH_WEIGHT -> {
                val k = m.popInt()
                val u = m.popInt()
                val g = m.heap[m.popHandle()] as HeapObject.GraphObj
                m.charge(1)
                checkIndex(u, g.n, "node")
                checkIndex(k, g.degree(u), "neighbor")
                val at = g.adjStart[u] + k
                m.push((if (IDS[id] == BuiltinId.GRAPH_NEIGHBOR) g.adjTo[at] else g.adjW[at]).toLong())
            }

            BuiltinId.GRAPH_EDGE -> {
                val i = m.popInt()
                val g = m.heap[m.popHandle()] as HeapObject.GraphObj
                m.charge(1)
                checkIndex(i, g.m, "edge")
                m.push(m.alloc(HeapObject.EdgeObj(g.eu[i], g.ev[i], g.ew[i]), 3))
            }

            BuiltinId.NEW_INT_MAP -> {
                m.charge(2)
                m.push(m.alloc(HeapObject.IntMapObj(IntMapImpl()), 1))
            }

            BuiltinId.MAP_GET -> {
                val default = m.popInt()
                val key = m.popInt()
                val map = (m.heap[m.popHandle()] as HeapObject.IntMapObj).map
                m.charge(2)
                m.push(map.get(key, default).toLong())
            }

            BuiltinId.MAP_PUT -> {
                val value = m.popInt()
                val key = m.popInt()
                val h = m.popHandle()
                val map = (m.heap[h] as HeapObject.IntMapObj).map
                m.charge(2)
                if (!map.containsKey(key)) m.heap.charge(2)
                map.put(key, value)
                m.heapWrite(Machine.LOC_MAP, h, key, Bits.pack(key, value))
            }

            BuiltinId.MAP_CONTAINS -> {
                val key = m.popInt()
                val map = (m.heap[m.popHandle()] as HeapObject.IntMapObj).map
                m.charge(2)
                m.push(if (map.containsKey(key)) 1L else 0L)
            }

            BuiltinId.MAP_SIZE -> {
                m.charge(2)
                m.push((m.heap[m.popHandle()] as HeapObject.IntMapObj).map.size.toLong())
            }

            BuiltinId.SWAP -> {
                val j = m.popInt()
                val i = m.popInt()
                val h = m.popHandle()
                val obj = m.heap[h]
                m.charge(3)
                val n = sizeOf(obj)
                checkIndex(i, n, "index")
                checkIndex(j, n, "index")
                when (obj) {
                    is HeapObject.Ints -> obj.a[i] = obj.a[j].also { obj.a[j] = obj.a[i] }
                    is HeapObject.Longs -> obj.a[i] = obj.a[j].also { obj.a[j] = obj.a[i] }
                    is HeapObject.Bools -> obj.a[i] = obj.a[j].also { obj.a[j] = obj.a[i] }
                    else -> error("swap on ${obj::class.simpleName}")
                }
                m.heapWrite(Machine.LOC_ARRAY, h, i, elementAt(obj, i))
                m.heapWrite(Machine.LOC_ARRAY, h, j, elementAt(obj, j))
            }

            BuiltinId.REQUIRE -> guard(m, TrapKind.ContractViolation, Compiler.DEFAULT_REQUIRE_MESSAGE)

            BuiltinId.CHECK -> guard(m, TrapKind.CheckFailed, Compiler.DEFAULT_CHECK_MESSAGE)

            BuiltinId.ERROR -> {
                val message = m.str(m.pop())
                m.charge(1)
                throw VmTrap(TrapKind.ExplicitError, message)
            }

            BuiltinId.RANGE_LAST_UP, BuiltinId.RANGE_LAST_UNTIL, BuiltinId.RANGE_LAST_DOWN -> {
                val step = m.pop()
                val end = m.pop()
                val start = m.pop()
                if (step <= 0L) throw VmTrap(TrapKind.ContractViolation, "Step must be positive, was: $step.")
                val last = when (IDS[id]) {
                    BuiltinId.RANGE_LAST_UP -> lastUp(start, end, step)
                    BuiltinId.RANGE_LAST_UNTIL -> lastUp(start, end - 1, step)
                    else -> if (start <= end) end else end + differenceModulo(start, end, step)
                }
                m.push(last)
            }
        }
    }

    fun heapOp(m: Machine, op: Int) {
        when (HEAP_OPS[op]) {
            HeapOpKind.ARRAY_GET -> {
                val i = m.popInt()
                val obj = m.heap[m.popHandle()]
                m.charge(1)
                checkIndex(i, sizeOf(obj), "index")
                m.push(elementAt(obj, i))
            }

            HeapOpKind.ARRAY_SET -> {
                val v = m.pop()
                val i = m.popInt()
                val h = m.popHandle()
                val obj = m.heap[h]
                m.charge(1)
                checkIndex(i, sizeOf(obj), "index")
                when (obj) {
                    is HeapObject.Ints -> obj.a[i] = v.toInt()
                    is HeapObject.Longs -> obj.a[i] = v
                    is HeapObject.Bools -> obj.a[i] = v != 0L
                    else -> error("Array set on ${obj::class.simpleName}")
                }
                m.heapWrite(Machine.LOC_ARRAY, h, i, v)
            }

            HeapOpKind.STR_GET -> {
                val i = m.popInt()
                val s = m.str(m.pop())
                m.charge(1)
                checkIndex(i, s.length, "index")
                m.push(s[i].code.toLong())
            }

            HeapOpKind.LIST_GET -> {
                val i = m.popInt()
                val list = m.heap[m.popHandle()] as HeapObject.ListObj
                m.charge(1)
                checkIndex(i, list.size, "index")
                m.push(list.data[i])
            }

            HeapOpKind.LIST_SET -> {
                val v = m.pop()
                val i = m.popInt()
                val h = m.popHandle()
                val list = m.heap[h] as HeapObject.ListObj
                m.charge(1)
                checkIndex(i, list.size, "index")
                list.data[i] = v
                m.heapWrite(Machine.LOC_LIST, h, i, v)
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private const val BULK_FILL = 1
    private const val BULK_REVERSE = 2
    private const val BULK_SORT = 3
    private const val BULK_REMOVE_LAST = 4
    private const val BULK_CLEAR = 5

    private inline fun binary(m: Machine, f: (Long, Long) -> Long) {
        m.charge(1)
        val y = m.pop()
        val x = m.pop()
        m.push(f(x, y))
    }

    private inline fun field(m: Machine, f: (HeapObject) -> Int) {
        m.charge(1)
        m.push(f(m.heap[m.popHandle()]).toLong())
    }

    private inline fun newArray(m: Machine, make: (Int) -> HeapObject) {
        val n = m.popInt()
        if (n < 0) throw VmTrap(TrapKind.IndexOutOfBounds, "Negative array size: $n")
        m.charge(maxOf(1, n))
        m.heap.ensureRoom(maxOf(1, n).toLong())
        m.push(m.alloc(make(n), n))
    }

    private fun guard(m: Machine, kind: TrapKind, message: String) {
        val ok = m.pop() != 0L
        m.charge(1)
        if (!ok) throw VmTrap(kind, message)
    }

    private fun sizeOf(obj: HeapObject): Int = when (obj) {
        is HeapObject.Ints -> obj.a.size
        is HeapObject.Longs -> obj.a.size
        is HeapObject.Bools -> obj.a.size
        is HeapObject.ListObj -> obj.size
        is HeapObject.Str -> obj.value.length
        is HeapObject.IntMapObj -> obj.map.size
        else -> error("No size for ${obj::class.simpleName}")
    }

    private fun elementAt(obj: HeapObject, i: Int): Long = when (obj) {
        is HeapObject.Ints -> obj.a[i].toLong()
        is HeapObject.Longs -> obj.a[i]
        is HeapObject.Bools -> if (obj.a[i]) 1L else 0L
        else -> error("Not an array: ${obj::class.simpleName}")
    }

    private fun checkIndex(i: Int, size: Int, what: String) {
        if (i < 0 || i >= size) throw VmTrap(TrapKind.IndexOutOfBounds, "${what.replaceFirstChar { it.uppercase() }} $i out of bounds for length $size")
    }

    /** Kotlin's progression last element for a positive [step]. */
    private fun lastUp(start: Long, end: Long, step: Long): Long = if (start >= end) end else end - differenceModulo(end, start, step)

    private fun differenceModulo(a: Long, b: Long, c: Long): Long = LongMath.floorMod(LongMath.floorMod(a, c) - LongMath.floorMod(b, c), c)
}
