package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.LocalInfo
import dev.counterproof.app.engine.kite.compile.Op

/**
 * Static facts about a [Chunk] that forensic recording, seeking and slicing need, computed once per chunk:
 *
 * - **Owner site** of each instruction ([Chunk.instructionSites]).
 * - **Join** of each conditional jump: its immediate post-dominator in the function's control-flow graph. For Kite's
 *   structured control flow this is exactly where the branches meet again: the end of an `if` / `when` / `if`
 *   expression, the skip label of `&&` / `||` / `in`, the exit of a `while` / `for`, the label after a `require`.
 *   A decision whose every path leaves the function (or that is inside an endless loop) has join `-1`: it stays open
 *   until its frame returns.
 * - **Local names** for stores and the locals live at a code offset.
 */
internal class ChunkFlow(val chunk: Chunk) {
    private val count = chunk.code.size / Op.WIDTH

    /** Instruction index -> function index. */
    private val functionAt = IntArray(count)

    /** Instruction index of a conditional jump -> join instruction index, or -1 (function exit). */
    private val joinAt = IntArray(count) { -1 }

    /** Site id -> true for statements that decide which statement runs next. */
    val isDecisionSite = BooleanArray(chunk.sites.size) { chunk.sites[it].kind in DECISION_KINDS }

    init {
        val entries = chunk.functions.map { it.entryPc / Op.WIDTH }
        for (f in entries.indices) {
            val lo = entries[f]
            val hi = entries.getOrElse(f + 1) { count }
            for (i in lo until hi) functionAt[i] = f
            postDominators(lo, hi)
        }
    }

    /** The site owning the instruction at [pc], or -1. */
    fun ownerOf(pc: Int): Int = chunk.siteOfPc(pc)

    /** The join code offset of the conditional jump at [pc], or -1 when the decision only closes at return. */
    fun joinOf(pc: Int): Int {
        val j = joinAt[pc / Op.WIDTH]
        return if (j < 0) -1 else j * Op.WIDTH
    }

    fun functionOf(pc: Int): Int = functionAt[pc / Op.WIDTH]

    /** The named local that a `Store` of [slot] at [pc] in function [fn] writes; null for a compiler temporary. */
    fun localStoredAt(fn: Int, slot: Int, pc: Int): LocalInfo? = chunk.functions[fn].locals.firstOrNull {
        it.slot == slot && ((it.startPc <= pc && pc < it.endPc) || it.startPc == pc + Op.WIDTH)
    }

    /** The named locals (parameters first, then in declaration order) live at code offset [pc] of function [fn]. */
    fun localsAt(fn: Int, pc: Int): List<LocalInfo> = chunk.functions[fn].locals.filter { pc >= it.startPc && pc < it.endPc }

    /**
     * Immediate post-dominators of the conditional jumps in `[lo, hi)` (Cooper, Harvey and Kennedy's iterative
     * dominator algorithm on the reversed graph, rooted at a virtual exit node).
     */
    private fun postDominators(lo: Int, hi: Int) {
        val n = hi - lo
        val exit = n
        val succA = IntArray(n) { -1 }
        val succB = IntArray(n) { -1 }
        for (k in 0 until n) {
            val i = lo + k
            val op = chunk.code[i * Op.WIDTH]
            val target = chunk.code[i * Op.WIDTH + 1] / Op.WIDTH - lo
            when (op) {
                Op.JUMP -> succA[k] = target

                Op.JUMP_TRUE, Op.JUMP_FALSE -> {
                    succA[k] = target
                    succB[k] = if (k + 1 < n) k + 1 else exit
                }

                Op.RETURN, Op.TRAP -> succA[k] = exit

                else -> succA[k] = if (k + 1 < n) k + 1 else exit
            }
        }
        // Predecessors in the original graph = successors in the reversed one.
        val predCount = IntArray(n + 1)
        for (k in 0 until n) {
            predCount[succA[k]]++
            if (succB[k] >= 0) predCount[succB[k]]++
        }
        val predStart = IntArray(n + 2)
        for (v in 0..n) predStart[v + 1] = predStart[v] + predCount[v]
        val preds = IntArray(predStart[n + 1])
        val fill = predStart.copyOf()
        for (k in 0 until n) {
            preds[fill[succA[k]]++] = k
            if (succB[k] >= 0) preds[fill[succB[k]]++] = k
        }
        // Postorder of the reversed graph from the exit (iterative DFS).
        val order = IntArray(n + 1)
        val po = IntArray(n + 1) { -1 }
        val visited = BooleanArray(n + 1)
        val stack = IntArray(n + 1)
        val next = IntArray(n + 1)
        var top = 0
        var counter = 0
        stack[0] = exit
        visited[exit] = true
        next[exit] = predStart[exit]
        while (top >= 0) {
            val v = stack[top]
            if (next[v] < predStart[v + 1]) {
                val w = preds[next[v]++]
                if (!visited[w]) {
                    visited[w] = true
                    next[w] = predStart[w]
                    stack[++top] = w
                }
            } else {
                po[v] = counter
                order[counter++] = v
                top--
            }
        }
        val ipdom = IntArray(n + 1) { -1 }
        ipdom[exit] = exit
        var changed = true
        while (changed) {
            changed = false
            for (idx in counter - 2 downTo 0) { // reverse postorder, skipping the root
                val v = order[idx]
                var newIdom = -1
                for (s in intArrayOf(succA[v], succB[v])) {
                    if (s < 0 || ipdom[s] < 0) continue
                    newIdom = if (newIdom < 0) s else intersect(s, newIdom, ipdom, po)
                }
                if (newIdom >= 0 && ipdom[v] != newIdom) {
                    ipdom[v] = newIdom
                    changed = true
                }
            }
        }
        for (k in 0 until n) {
            val op = chunk.code[(lo + k) * Op.WIDTH]
            if (op != Op.JUMP_TRUE && op != Op.JUMP_FALSE) continue
            val d = ipdom[k]
            joinAt[lo + k] = if (d < 0 || d == exit) -1 else lo + d
        }
    }

    private fun intersect(a0: Int, b0: Int, ipdom: IntArray, po: IntArray): Int {
        var a = a0
        var b = b0
        while (a != b) {
            while (po[a] < po[b]) a = ipdom[a]
            while (po[b] < po[a]) b = ipdom[b]
        }
        return a
    }

    companion object {
        val DECISION_KINDS = setOf("if", "while", "for", "when", "guard")
    }
}

/**
 * The site of the latest statement step in each live frame (`-1` for a frame that has not started a statement yet).
 * An instruction owned by a different site than its frame's current statement is "between statements" (a `for`
 * loop's increment and exit test after its body, the jump out of an `if` branch): together with `Step` and `Return`
 * these are the **step boundaries** at which keyframes are taken and seeks stop.
 */
internal class FrameSites(maxDepth: Int) {
    val site = IntArray(maxDepth + 2) { -1 }

    fun isBoundary(flow: ChunkFlow, pc: Int, op: Int, depth: Int): Boolean {
        if (op == Op.STEP || op == Op.RETURN) return true
        val owner = flow.ownerOf(pc)
        return owner >= 0 && owner != site[depth]
    }

    /** Applies the frame bookkeeping of the instruction about to run (`Step` and `Call`). */
    fun after(op: Int, a: Int, depth: Int) {
        when (op) {
            Op.STEP -> site[depth] = a
            Op.CALL -> if (depth + 1 < site.size) site[depth + 1] = -1
        }
    }

    fun copyFrom(sites: IntArray) {
        sites.copyInto(site, 0, 0, minOf(sites.size, site.size))
    }
}
