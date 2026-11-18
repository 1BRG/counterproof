package dev.counterproof.app.engine.vm

/**
 * The VM heap: a list of [HeapObject]s where a handle is the index. [cells] counts every cell allocated during the
 * run (objects are never freed); exceeding [cellLimit] traps with [TrapKind.HeapLimit].
 */
class Heap(val cellLimit: Long = CELL_LIMIT) {
    private val objects = ArrayList<HeapObject>()

    var cells: Long = 0
        private set

    val size: Int get() = objects.size

    operator fun get(handle: Int): HeapObject = objects[handle]

    /** Charges [cells] (at least 1) and stores [obj]; returns its handle. */
    fun alloc(obj: HeapObject, cells: Int): Int {
        charge(maxOf(1, cells).toLong())
        objects.add(obj)
        return objects.size - 1
    }

    /** Charges extra cells to the run's budget (list growth, IntMap entries). */
    fun charge(extra: Long) {
        cells += extra
        if (cells > cellLimit) throw VmTrap(TrapKind.HeapLimit, "Heap limit of $cellLimit cells exceeded")
    }

    /**
     * Traps with [TrapKind.HeapLimit] when allocating [cells] more would exceed the limit, without charging anything.
     * Built-ins call it before materialising a large object, so an oversized request traps instead of allocating
     * host memory first (a 40-million-element `LongArray` fits the Sweep fuel budget but not a phone's heap).
     */
    fun ensureRoom(cells: Long) {
        if (cells > cellLimit - this.cells) throw VmTrap(TrapKind.HeapLimit, "Heap limit of $cellLimit cells exceeded")
    }

    /** Drops objects allocated after a ghost (`//@target`) evaluation began. */
    internal fun truncate(size: Int, cells: Long) {
        while (objects.size > size) objects.removeAt(objects.size - 1)
        this.cells = cells
    }

    fun reset() {
        objects.clear()
        cells = 0
    }

    /** Replaces the whole heap with [objects] (owned by the heap from now on) and its cell count (keyframe restore). */
    internal fun restore(objects: List<HeapObject>, cells: Long) {
        this.objects.clear()
        this.objects.addAll(objects)
        this.cells = cells
    }

    companion object {
        const val CELL_LIMIT = 4_000_000L
    }
}
