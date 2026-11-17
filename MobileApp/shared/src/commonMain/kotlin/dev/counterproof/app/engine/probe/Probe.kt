package dev.counterproof.app.engine.probe

import kotlinx.serialization.Serializable

/** The full argument list of one `solve(...)` / `contract(...)` invocation. */
@Serializable
data class Probe(val values: List<ProbeValue>) {
    constructor(vararg values: ProbeValue) : this(values.toList())
}
