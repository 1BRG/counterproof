package dev.counterproof.app.presentation.screens.lineage

/** One revision `S_i` of the ladder: its lane index and label ("S1 zero seed"). */
data class LineageRevisionUi(val index: Int, val label: String)

/**
 * The adjacent pair `(S_i, S_i+1)` number [index]: whether one of your stored witnesses separates it, and that
 * witness's probe as literals.
 */
data class LineagePairUi(
    val index: Int,
    val fromLabel: String,
    val toLabel: String,
    val witnessFound: Boolean = false,
    val probeText: String? = null,
)

/** The Lineage screen (blueprint Section 7.1): the revision ladder `S1..Sk` and each pair's witness status. */
data class LineageUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val caseId: String = "",
    val caseTitle: String = "",
    val statement: String = "",
    val revisions: List<LineageRevisionUi> = emptyList(),
    val pairs: List<LineagePairUi> = emptyList(),
    /** The pair the Bench is focused on, when it holds this case. */
    val activePair: Int? = null,
    /** Stored witnesses are being checked against the pairs. */
    val checking: Boolean = false,
) {
    val separatedCount: Int get() = pairs.count { it.witnessFound }
}

sealed interface LineageUiEvent {
    /** Open the Bench focused on pair [index] `(S_i, S_i+1)`. */
    data class PairSelected(val index: Int) : LineageUiEvent
    data object Back : LineageUiEvent
}

sealed interface LineageEffect {
    /** The pair is on the Bench: show it. */
    data object ShowBench : LineageEffect
}
