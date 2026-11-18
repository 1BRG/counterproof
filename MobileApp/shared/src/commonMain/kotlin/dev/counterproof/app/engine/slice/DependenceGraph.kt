package dev.counterproof.app.engine.slice

/**
 * One piece of the probe: parameter [param] (schema order) and, inside it, [index].
 *
 * [index] is the 0-based element of an array or list, character of a string, interval of an interval list, node of a
 * tree (its parent entry), or edge of a graph. [WHOLE] (`-1`) stands for the parameter as a whole: the value of a
 * scalar (`Int`, `Long`, `Boolean`), or the length / shape of a structured value (`a.size`, `s.length`, a list's size,
 * a graph's node count, a missed `IntMap` key).
 */
data class InputRef(val param: Int, val index: Int) {
    val isWhole: Boolean get() = index == WHOLE

    override fun toString(): String = if (isWhole) "p$param" else "p$param[$index]"

    companion object {
        const val WHOLE = -1
    }
}

/**
 * The dynamic dependence graph of one recorded run (blueprint Section 4.4), over statement steps `1..steps`.
 *
 * - Data edges in CSR form: the dependencies of step `s` are `dataDeps[dataStart[s] until dataStart[s + 1]]`
 *   (`dataStart` has `steps + 2` entries; slot 0 is empty). A positive dependency is the step that last wrote a
 *   location step `s` read; a negative one, `-(id + 1)`, is the probe element `inputRefs[id]`. Each step's
 *   dependencies are sorted ascending and distinct.
 * - [ctrlParent]`[s]` is the decision step that governs `s` (the innermost open decision of its frame, else the step
 *   that called its function); 0 for none. `ctrlParent.size == steps + 1`.
 * - [defaultCriterion] is the step a slice starts from by default: the step that produced `solve`'s return value, or
 *   the trapping step of a trapped run (0 when the run has no step).
 */
class DependenceGraph(
    val steps: Int,
    val dataStart: IntArray,
    val dataDeps: IntArray,
    val ctrlParent: IntArray,
    val inputRefs: List<InputRef>,
    val defaultCriterion: Int = steps,
) {
    init {
        require(dataStart.size == steps + 2) { "dataStart must have steps + 2 entries" }
        require(ctrlParent.size == steps + 1) { "ctrlParent must have steps + 1 entries" }
    }

    /** Number of data edges. */
    val edgeCount: Int get() = dataDeps.size

    /** The data dependencies of [step] (writer steps, or negative input tags). */
    fun dataOf(step: Int): IntArray = dataDeps.copyOfRange(dataStart[step], dataStart[step + 1])

    /** The probe element a negative dependency stands for. */
    fun inputOf(dep: Int): InputRef = inputRefs[-dep - 1]

    companion object {
        /** The tag of input id [id] (an index into [inputRefs]). */
        fun inputTag(id: Int): Int = -(id + 1)

        val Empty = DependenceGraph(0, IntArray(2), IntArray(0), IntArray(1), emptyList(), 0)
    }
}
