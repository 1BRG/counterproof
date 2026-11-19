package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.Partition
import kotlinx.serialization.Serializable

/** A probe on which the active lanes fell into [partition]; [outputs] is the printable output of each block. */
@Serializable
data class Disagreement(val probe: Probe, val partition: Partition, val outputs: List<String>)
