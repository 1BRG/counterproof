package dev.counterproof.app.engine.slice

import dev.counterproof.app.engine.kite.compile.SiteInfo
import dev.counterproof.app.engine.vm.trace.StepLog

/**
 * A backward slice: the steps (bit `s` of [stepMask] for step `s`, 1-based), how many there are, their source lines,
 * and the probe elements they read, starting from step [criterion]. [lines] and [inputs] iterate in ascending order.
 */
class Slice(val stepMask: LongArray, val stepCount: Int, val lines: Set<Int>, val inputs: Set<InputRef>, val criterion: Int) {
    fun containsStep(step: Int): Boolean {
        if (step < 0) return false
        val word = step ushr 6
        return word < stepMask.size && (stepMask[word] ushr (step and 63)) and 1L != 0L
    }

    override fun toString(): String = "Slice(criterion=$criterion, steps=$stepCount, lines=$lines, inputs=$inputs)"

    companion object {
        val Empty = Slice(LongArray(0), 0, emptySet(), emptySet(), 0)
    }
}

/** Dynamic backward slicing over a [DependenceGraph] (blueprint Section 4.4). */
object BackwardSlicer {
    /**
     * The steps [criterion] transitively depends on through data edges and control parents, itself included: a
     * worklist traversal, `O(steps + edges)`. A criterion outside `1..graph.steps` gives [Slice.Empty].
     */
    fun slice(graph: DependenceGraph, log: StepLog, sites: List<SiteInfo>, criterion: Int = graph.defaultCriterion): Slice {
        val n = graph.steps
        if (criterion < 1 || criterion > n) return Slice.Empty
        require(log.size >= n) { "The log has ${log.size} steps; the graph has $n" }
        val mask = LongArray((n ushr 6) + 1)
        val inputs = BooleanArray(graph.inputRefs.size)
        val work = IntArray(n)
        var top = 0
        var count = 0
        fun visit(s: Int) {
            val w = s ushr 6
            val bit = 1L shl (s and 63)
            if (mask[w] and bit != 0L) return
            mask[w] = mask[w] or bit
            count++
            work[top++] = s
        }
        visit(criterion)
        while (top > 0) {
            val s = work[--top]
            for (k in graph.dataStart[s] until graph.dataStart[s + 1]) {
                val d = graph.dataDeps[k]
                if (d > 0) visit(d) else inputs[-d - 1] = true
            }
            val c = graph.ctrlParent[s]
            if (c > 0) visit(c)
        }
        var maxLine = 0
        for (site in sites) if (site.line > maxLine) maxLine = site.line
        val lineHit = BooleanArray(maxLine + 1)
        for (s in 1..n) if (mask[s ushr 6] and (1L shl (s and 63)) != 0L) lineHit[sites[log.siteAt[s - 1]].line] = true
        val lines = LinkedHashSet<Int>()
        for (line in lineHit.indices) if (lineHit[line]) lines += line
        val refs = LinkedHashSet<InputRef>()
        for (id in inputs.indices) if (inputs[id]) refs += graph.inputRefs[id]
        return Slice(mask, count, lines, refs, criterion)
    }
}
