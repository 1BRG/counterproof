package dev.counterproof.app.engine.vm

/**
 * The mutable state of one run, reusable across runs via [reset] (no reallocation). Operands and locals share
 * [stack]; frame `d` (1-based, `1..maxDepth`) lives in `frameReturnPc[d]`, `frameBase[d]`, `frameFunction[d]`.
 */
class VmState(stackSize: Int = STACK_SIZE, val maxDepth: Int = MAX_DEPTH) {
    val stack = LongArray(stackSize)
    var sp: Int = 0
    val frameReturnPc = IntArray(maxDepth + 1)
    val frameBase = IntArray(maxDepth + 1)
    val frameFunction = IntArray(maxDepth + 1)
    var depth: Int = 0
    val heap = Heap()
    var pc: Int = 0
    var fuel: Long = 0
    var steps: Long = 0

    /** > 0 while a `//@target` condition is evaluated (0 fuel, no trace, no step log). */
    var ghostDepth: Int = 0

    /** Index into `Chunk.sites` of the statement being executed; `-1` before the first step. */
    var currentSite: Int = -1

    internal var ghostSp = 0
    internal var ghostFrameDepth = 0
    internal var ghostExitPc = 0
    internal var ghostHeapSize = 0
    internal var ghostCells = 0L
    internal var ghostSite = -1
    internal var ghostFuel = 0L

    fun reset() {
        sp = 0
        depth = 0
        pc = 0
        fuel = 0
        steps = 0
        ghostDepth = 0
        currentSite = -1
        ghostFuel = 0
        heap.reset()
    }

    companion object {
        const val STACK_SIZE = 16_384
        const val MAX_DEPTH = 2_000
    }
}
