package dev.counterproof.app.data.corpus

import kotlinx.serialization.Serializable

/** `files/corpus/index.json`: the bundled corpus version and its case ids in display order. */
@Serializable
data class CorpusIndex(val corpusVersion: Int, val cases: List<String>)

/** `files/capsules/index.json`: the bundled `.cproof` files (names relative to `files/capsules/`), installed in order. */
@Serializable
data class CapsuleIndex(val capsules: List<String>)
