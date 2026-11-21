package dev.counterproof.app.engine.slice

import dev.counterproof.app.engine.kite.compile.SiteInfo
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.vm.trace.ChunkFlow
import dev.counterproof.app.engine.vm.trace.StepSnapshot

/**
 * The first step at which two aligned lanes part ways (blueprint Section 4.4).
 *
 * Each step's event hash mixes its statement fingerprint with every value it wrote (locals by name, heap cells,
 * returns). The search starts at the longest common prefix `p` of the two `eventHashAt` arrays and compares the
 * lanes step by step from there (both lanes at step `k`):
 *
 * - **Same statement** (equal fingerprints): it wrote different values. Both lanes are sought to that step and the
 *   first location whose value differs is reported: `mid = -1073741824 vs 1073741824`, `return = 2 vs 1`.
 * - **Counterpart statements** (same kind, different text, as in `var sum = 0` against `var sum = 0L`): if they wrote
 *   different values, as above. If they are decisions whose next steps differ, the lanes "took different branches at
 *   line L" of this decision. Otherwise the difference is only textual and the comparison moves on.
 * - **Different statements**: control flow already diverged. The report names the governing decision, the most
 *   recent control parent of either lane's step within the common part (else the latest decision before it).
 *
 * Unaligned or unscrubbable lanes, and lanes whose recordings never differ beyond text, give null.
 */
object FirstDivergence {
    fun find(laneA: RecordedLane, laneB: RecordedLane): Split.State? {
        if (!TraceAlignment.areAligned(laneA, laneB)) return null
        val ta = laneA.trace.forensic ?: return null
        val tb = laneB.trace.forensic ?: return null
        val sitesA = laneA.chunk.sites
        val sitesB = laneB.chunk.sites
        val ea = ta.eventHashAt
        val eb = tb.eventHashAt
        val na = ea.size
        val nb = eb.size
        var k = 0
        while (k < na && k < nb && ea[k] == eb[k]) k++
        while (k < na && k < nb) {
            if (ea[k] == eb[k]) {
                k++
                continue
            }
            val sa = sitesA[ta.siteAt[k]]
            val sb = sitesB[tb.siteAt[k]]
            if (sa.fingerprint == sb.fingerprint) return valueDivergence(laneA, laneB, k, sa)
            if (sa.kind == sb.kind) {
                if (ta.writeHashAt[k] != tb.writeHashAt[k]) return valueDivergence(laneA, laneB, k, sa)
                if (sa.kind in ChunkFlow.DECISION_KINDS) {
                    val nextA = if (k + 1 < na) sitesA[ta.siteAt[k + 1]].fingerprint else null
                    val nextB = if (k + 1 < nb) sitesB[tb.siteAt[k + 1]].fingerprint else null
                    if (nextA == null || nextB == null || nextA != nextB) return branches(laneA, laneB, k, sa.line)
                }
                k++
                continue
            }
            return controlDivergence(laneA, laneB, k)
        }
        if (na == nb) return null
        return ended(laneA, laneB, k)
    }

    /** Step `k + 1` wrote different values in the two lanes. */
    private fun valueDivergence(a: RecordedLane, b: RecordedLane, k: Int, site: SiteInfo): Split.State {
        val step = k + 1L
        val sa = a.seek(step)
        val sb = b.seek(step)
        val what = if (sa != null && sb != null) describeWrites(sa, sb) else null
        return Split.State(a.lane, b.lane, step, step, site.line, what ?: "line ${site.line} wrote different values")
    }

    private fun describeWrites(a: StepSnapshot, b: StepSnapshot): String? {
        val missingA = a.trap?.let { "trap ${it.kind}" } ?: "—"
        val missingB = b.trap?.let { "trap ${it.kind}" } ?: "—"
        for (w in a.writes) {
            val other = b.writes.firstOrNull { it.label == w.label }
            if (other == null || other.formatted != w.formatted) return "${w.label} = ${w.formatted} vs ${other?.formatted ?: missingB}"
        }
        for (w in b.writes) {
            if (a.writes.none { it.label == w.label }) return "${w.label} = $missingA vs ${w.formatted}"
        }
        if (a.trap != null || b.trap != null) return "$missingA vs $missingB"
        return null
    }

    private fun branches(a: RecordedLane, b: RecordedLane, k: Int, line: Int): Split.State = Split.State(a.lane, b.lane, k + 1L, k + 1L, line, "took different branches at line $line")

    /** At step `k + 1` the lanes run different kinds of statement: name the decision that sent them apart. */
    private fun controlDivergence(a: RecordedLane, b: RecordedLane, k: Int): Split.State {
        val ta = a.trace.forensic!!
        val tb = b.trace.forensic!!
        val step = k + 1
        val ga = ta.graph.ctrlParent.getOrElse(step) { 0 }.takeIf { it in 1..k } ?: 0
        val gb = tb.graph.ctrlParent.getOrElse(step) { 0 }.takeIf { it in 1..k } ?: 0
        var governing = maxOf(ga, gb)
        if (governing == 0) {
            val flow = a.trace.flow
            for (j in k downTo 1) {
                if (flow.isDecisionSite[ta.siteAt[j - 1]]) {
                    governing = j
                    break
                }
            }
        }
        if (governing > 0) {
            val line = a.chunk.sites[ta.siteAt[governing - 1]].line
            return Split.State(a.lane, b.lane, step.toLong(), step.toLong(), line, "took different branches at line $line")
        }
        val sa = a.chunk.sites[ta.siteAt[k]]
        val sb = b.chunk.sites[tb.siteAt[k]]
        return Split.State(a.lane, b.lane, step.toLong(), step.toLong(), sa.line, "ran different statements: `${sa.text}` (line ${sa.line}) vs `${sb.text}` (line ${sb.line})")
    }

    /** What a hidden statement is shown as by [hideStatements]. */
    const val HIDDEN_STATEMENT = "sealed"

    private val DIFFERENT_STATEMENTS = Regex("""^ran different statements: `([\s\S]*)` \(line (\d+)\) vs `([\s\S]*)` \(line (\d+)\)$""")

    /**
     * [what] (a [Split.State.what] of this object) with the quoted statement of lane A replaced by [HIDDEN_STATEMENT]
     * when [hideA], and lane B's when [hideB]. Only `ran different statements` quotes source; any other text is returned
     * unchanged. The match is anchored on the whole sentence, so a statement holding a backtick (a `'`'` literal) never
     * shifts which quote belongs to which lane.
     */
    fun hideStatements(what: String, hideA: Boolean, hideB: Boolean): String {
        if (!hideA && !hideB) return what
        val m = DIFFERENT_STATEMENTS.matchEntire(what) ?: return what
        val (textA, lineA, textB, lineB) = m.destructured
        val a = if (hideA) HIDDEN_STATEMENT else textA
        val b = if (hideB) HIDDEN_STATEMENT else textB
        return "ran different statements: `$a` (line $lineA) vs `$b` (line $lineB)"
    }

    /** One lane's recording ended after `k` common steps while the other continued. */
    private fun ended(a: RecordedLane, b: RecordedLane, k: Int): Split.State {
        val ta = a.trace.forensic!!
        val tb = b.trace.forensic!!
        val (done, going, t) = if (ta.steps == k) Triple(a, b, tb) else Triple(b, a, ta)
        val end = done.run.trap?.let { "trapped (${it.kind})" } ?: "returned ${done.run.valueText}"
        val line = going.chunk.sites[t.siteAt[k]].line
        val lastLine = if (k >= 1) a.chunk.sites[ta.siteAt[k - 1]].line else line
        return Split.State(a.lane, b.lane, k + 1L, k + 1L, lastLine, "lane ${done.lane} $end after step $k; lane ${going.lane} continued at line $line")
    }
}
