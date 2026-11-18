package dev.counterproof.app.engine.slice

import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.run.RecordedLane

/**
 * Whether two lanes can be compared step by step (blueprint Section 4.4). A statement's fingerprint is the hash of
 * its kind and canonical text (`SiteInfo.fingerprint`); two lanes are **aligned** when the Jaccard similarity of their
 * fingerprint sets is at least [ALIGNMENT_THRESHOLD]. Ghost `//@target` statements are left out. Refute pairs, Lineage
 * neighbours and forged mutants usually qualify; independent variants usually do not.
 */
object TraceAlignment {
    const val ALIGNMENT_THRESHOLD = 0.6

    /** [ALIGNMENT_THRESHOLD] as the exact fraction 3/5, so the decision needs no floating point. */
    private const val THRESHOLD_NUM = 3
    private const val THRESHOLD_DEN = 5

    /** The shared and total distinct fingerprints of two lanes (similarity = [shared] / [union]). */
    data class Overlap(val shared: Int, val union: Int)

    /** A lane's statement fingerprints, in site order, without ghost statements. */
    fun fingerprints(chunk: Chunk): Set<Long> = chunk.sites.filter { it.kind != GHOST_KIND }.mapTo(LinkedHashSet()) { it.fingerprint }

    fun overlap(a: Chunk, b: Chunk): Overlap {
        val fa = fingerprints(a)
        val fb = fingerprints(b)
        val shared = fa.count { it in fb }
        return Overlap(shared, fa.size + fb.size - shared)
    }

    fun areAligned(a: Chunk, b: Chunk): Boolean {
        val o = overlap(a, b)
        return o.union > 0 && o.shared.toLong() * THRESHOLD_DEN >= o.union.toLong() * THRESHOLD_NUM
    }

    fun areAligned(a: RecordedLane, b: RecordedLane): Boolean = areAligned(a.chunk, b.chunk)

    private const val GHOST_KIND = "target"
}
