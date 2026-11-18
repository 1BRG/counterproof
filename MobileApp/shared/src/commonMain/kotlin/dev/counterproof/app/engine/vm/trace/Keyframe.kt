package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.kite.compile.BuiltinId
import dev.counterproof.app.engine.kite.compile.HeapOpKind
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.vm.Heap
import dev.counterproof.app.engine.vm.HeapObject
import dev.counterproof.app.engine.vm.VmState

/**
 * An immutable copy of a live [VmState] at a step boundary (blueprint Section 3.2): the program counter, the used part
 * of the stack (`0 until sp`), the frame arrays (`0..depth`), and every heap object. Mutable objects (`IntArray`,
 * `LongArray`, `BooleanArray`, lists, `IntMap`) are copied; immutable ones (strings, intervals, edges, graphs) are
 * shared. [restoreInto] copies the mutable objects again, so running forward from a keyframe never changes it.
 *
 * [step] is the number of statements completed: keyframe `k` is taken at the first boundary after statement `k`, the
 * point where `seek(k)` stops.
 */
class Keyframe internal constructor(
    val step: Long,
    val pc: Int,
    val sp: Int,
    val depth: Int,
    val fuel: Long,
    val currentSite: Int,
    private val stack: LongArray,
    private val frameReturnPc: IntArray,
    private val frameBase: IntArray,
    private val frameFunction: IntArray,
    private val frameSites: IntArray,
    private val heap: Array<HeapObject>,
    private val heapCells: Long,
) {
    /** Number of heap objects captured. */
    val heapSize: Int get() = heap.size

    /** Restores this keyframe into [state] (which must have the default stack size and depth limit or larger). */
    fun restoreInto(state: VmState) {
        state.reset()
        stack.copyInto(state.stack)
        state.sp = sp
        frameReturnPc.copyInto(state.frameReturnPc)
        frameBase.copyInto(state.frameBase)
        frameFunction.copyInto(state.frameFunction)
        state.depth = depth
        state.pc = pc
        state.fuel = fuel
        state.steps = step
        state.currentSite = currentSite
        state.heap.restore(heap.map { it.mutableCopy() }, heapCells)
    }

    internal fun frameSitesInto(target: FrameSites) = target.copyFrom(frameSites)

    internal companion object {
        fun capture(st: VmState, frames: FrameSites, heap: Array<HeapObject>): Keyframe = Keyframe(
            step = st.steps,
            pc = st.pc,
            sp = st.sp,
            depth = st.depth,
            fuel = st.fuel,
            currentSite = st.currentSite,
            stack = st.stack.copyOf(st.sp),
            frameReturnPc = st.frameReturnPc.copyOf(st.depth + 1),
            frameBase = st.frameBase.copyOf(st.depth + 1),
            frameFunction = st.frameFunction.copyOf(st.depth + 1),
            frameSites = frames.site.copyOf(st.depth + 1),
            heap = heap,
            heapCells = st.heap.cells,
        )
    }
}

/**
 * Copies the heap for successive keyframes, sharing an object's previous copy when no instruction has written to it
 * since (the recorder reports every mutating instruction through [observe]). Ghost code (`//@target`) cannot write to
 * objects that exist outside it, and the objects it allocates are dropped at its exit, so it needs no reporting.
 */
internal class HeapCopyCache {
    private val source = ArrayList<HeapObject?>()
    private val copy = ArrayList<HeapObject?>()
    private var dirty = BooleanArray(64)

    /** Marks the object the instruction about to run (`op`, `a`, state before it) will write to. */
    fun observe(st: VmState, op: Int, a: Int) {
        val sp = st.sp
        val s = st.stack
        val target: Long = when (op) {
            Op.HEAP -> if (a == ARRAY_SET || a == LIST_SET) s[sp - 3] else return

            Op.BUILTIN -> when (a) {
                FILL, LIST_ADD -> s[sp - 2]
                REVERSE, SORT, LIST_REMOVE_LAST, LIST_CLEAR -> s[sp - 1]
                MAP_PUT, SWAP -> s[sp - 3]
                else -> return
            }

            else -> return
        }
        val h = target.toInt()
        if (h < 0) return
        if (h >= dirty.size) dirty = dirty.copyOf(maxOf(h + 1, dirty.size * 2))
        dirty[h] = true
    }

    /** The heap's objects with mutable ones copied (or shared from the previous capture when untouched). */
    fun frozen(heap: Heap): Array<HeapObject> {
        val n = heap.size
        if (dirty.size < n) dirty = dirty.copyOf(maxOf(n, dirty.size * 2))
        return Array(n) { h ->
            val obj = heap[h]
            if (!obj.isMutable) return@Array obj
            if (h < source.size && source[h] === obj && !dirty[h]) return@Array copy[h]!!
            val c = obj.mutableCopy()
            while (source.size <= h) {
                source.add(null)
                copy.add(null)
            }
            source[h] = obj
            copy[h] = c
            dirty[h] = false
            c
        }
    }

    private companion object {
        val ARRAY_SET = HeapOpKind.ARRAY_SET.ordinal
        val LIST_SET = HeapOpKind.LIST_SET.ordinal
        val FILL = BuiltinId.FILL.ordinal
        val LIST_ADD = BuiltinId.LIST_ADD.ordinal
        val REVERSE = BuiltinId.REVERSE.ordinal
        val SORT = BuiltinId.SORT.ordinal
        val LIST_REMOVE_LAST = BuiltinId.LIST_REMOVE_LAST.ordinal
        val LIST_CLEAR = BuiltinId.LIST_CLEAR.ordinal
        val MAP_PUT = BuiltinId.MAP_PUT.ordinal
        val SWAP = BuiltinId.SWAP.ordinal
    }
}
