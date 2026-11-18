package dev.counterproof.app.data.corpus

import kotlinx.serialization.Serializable

/** `files/corpus/index.json`: the bundled corpus version and its case ids in display order. */
@Serializable
data class CorpusIndex(val corpusVersion: Int, val cases: List<String>)
