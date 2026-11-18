package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.util.ByteSink
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.util.Varint

/** Two lanes behave alike iff both trapped with the same kind, or both returned equal bytes. */
object BehaviourSignature {
    /** A short key: `T:<TrapKind>` or `V:<fnv64 hex of the result bytes>`. Equal keys are confirmed with [same]. */
    fun keyOf(run: LaneRun): String = run.trap?.let { "T:${it.kind.name}" } ?: "V:${StableHash.hex(StableHash.fnv64(run.result!!.bytes))}"

    /** Behavioural equality; a key match is confirmed byte by byte, so a hash collision never merges two lanes. */
    fun same(a: LaneRun, b: LaneRun): Boolean {
        val ta = a.trap
        val tb = b.trap
        return when {
            ta != null || tb != null -> ta != null && tb != null && ta.kind == tb.kind
            else -> keyOf(a) == keyOf(b) && a.result == b.result
        }
    }

    /**
     * FNV-1a over each lane's sorted `(atomId, outcome)` hits, lane by lane: `2 * atomId` for an observed false and
     * `2 * atomId + 1` for an observed true. Lanes without atom snapshots contribute only their index. Atom ids are
     * scoped per lane, so the lane index is part of the signature.
     */
    fun pathSignature(runs: List<LaneRun>): Long {
        val out = ByteSink()
        for (run in runs) {
            Varint.writeInt(out, run.lane)
            val atoms = run.atoms
            if (atoms != null) {
                for (i in 0 until atoms.atomCount) {
                    if (atoms.wasFalse(i)) Varint.writeInt(out, 2 * i)
                    if (atoms.wasTrue(i)) Varint.writeInt(out, 2 * i + 1)
                }
            }
            Varint.writeInt(out, -1)
        }
        return StableHash.fnv64(out.toByteArray())
    }
}
