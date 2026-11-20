package dev.counterproof.app.data.corpus

import kotlinx.serialization.Serializable

/** `files/corpus/index.json`: the bundled corpus version and its case ids in display order. */
@Serializable
data class CorpusIndex(val corpusVersion: Int, val cases: List<String>)

/** `files/capsules/index.json`: the bundled `.cproof` files (names relative to `files/capsules/`), installed in order. */
@Serializable
data class CapsuleIndex(val capsules: List<String>)

/**
 * `files/agent_runs/index.json`: the bundled agent recordings (names relative to `files/agent_runs/`), installed in
 * order. Each file is an `AgentRecording` (blueprint Section 6.2).
 */
@Serializable
data class AgentRunIndex(val runs: List<String> = emptyList())
