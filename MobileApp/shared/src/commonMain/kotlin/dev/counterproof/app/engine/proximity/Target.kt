package dev.counterproof.app.engine.proximity

/** The four kinds of target the Gauge can aim at (blueprint Section 4.1). */
enum class TargetKind { Authored, Frontier, Contract, Budget }

/** Where the Proximity Gauge is pointing. */
sealed interface Target {
    val kind: TargetKind

    /**
     * The `//@target` lines of one lane: [chains] are the alternatives that reach any ghost line and make its condition
     * true (union over the lane's ghost lines, shortest first, at most eight). [sites] are the ghost lines' compiled sites.
     */
    data class Authored(val lane: Int, val chains: List<GateChain>, val sites: List<Int>) : Target {
        override val kind get() = TargetKind.Authored
    }

    /** The nearest atom outcome no probe of the session has produced yet. */
    data class Frontier(val lane: Int, val atomId: Int, val outcome: Boolean, val chains: List<GateChain>) : Target {
        override val kind get() = TargetKind.Frontier
    }

    /** The contract rule an invalid probe failed (compiled contract site); its chains are read with [DistanceMode.Last]. */
    data class Contract(val siteId: Int, val chains: List<GateChain>) : Target {
        override val kind get() = TargetKind.Contract
    }

    /** A Stress lane's fuel budget at the probe's size. */
    data class Budget(val lane: Int, val budget: Long) : Target {
        override val kind get() = TargetKind.Budget
    }
}
