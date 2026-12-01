package dev.counterproof.app.presentation.screens.docket

import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.presentation.screens.bench.offersBotMatch

/** The claim-kind filter: every case, or one [ClaimKind]. */
enum class ClaimFilter(val claim: ClaimKind?) {
    All(null),
    Refute(ClaimKind.REFUTE),
    Arbitrate(ClaimKind.ARBITRATE),
    Stress(ClaimKind.STRESS),
    Lineage(ClaimKind.LINEAGE),
}

/** The solved-state filter: [Open] cases have no witness of yours yet, [Solved] ones do. */
enum class StatusFilter { All, Open, Solved }

/** Corpus order (`sortOrder`, then id), or by case Resilience (ties in corpus order). */
enum class DocketSort {
    Corpus,
    ResilienceAsc,
    ResilienceDesc,
    ;

    /** The sort a single sort chip moves to when tapped. */
    val next: DocketSort get() = entries[(ordinal + 1) % entries.size]
}

/** The Docket's filters; [family] null means every family. */
data class DocketFilter(
    val claim: ClaimFilter = ClaimFilter.All,
    val family: String? = null,
    val status: StatusFilter = StatusFilter.All,
    val sort: DocketSort = DocketSort.Corpus,
) {
    /** True when any filter narrows the list (the sort alone does not count). */
    val isFiltering: Boolean get() = claim != ClaimFilter.All || family != null || status != StatusFilter.All

    val isDefault: Boolean get() = this == DocketFilter()
}

/** A fault family the family filter offers: [id] and its display [label]. */
data class FamilyOptionUi(val id: String, val label: String)

/** One case in the Docket list or grid. */
data class DocketCaseUi(
    val id: String,
    val title: String,
    val claim: ClaimKind,
    val family: String,
    val familyLabel: String,
    val resilience: Int,
    val resilienceBand: String,
    val closed: Boolean,
    val bestEfficiency: Int? = null,
    val isDaily: Boolean = false,
) {
    val claimLabel: String get() = claimLabel(claim)

    /** Whether a Match vs Bot is offered on it: Find the Bug and Version History only ([offersBotMatch]). */
    val supportsBotMatch: Boolean get() = offersBotMatch(claim)
}

/** A lane of the previewed case; a [sealed] lane hides its source on the Bench. */
data class DocketLaneUi(val label: String, val role: LaneRole, val sealed: Boolean, val struck: Boolean = false)

/** The Expanded layout's preview pane for the selected case. [loading] while its statement and lanes are read. */
data class DocketPreviewUi(
    val case: DocketCaseUi,
    val statement: String = "",
    val lanes: List<DocketLaneUi> = emptyList(),
    val parProbes: Int? = null,
    val loading: Boolean = false,
)

/**
 * The Docket (blueprint Sections 1.3, 5.2 and 7.1, F12): the Daily Case, the filtered and sorted [cases], the family
 * options present in the corpus and, for the Expanded layout, the preview of [selectedCaseId].
 */
data class DocketUiState(
    val loading: Boolean = true,
    val daily: DocketCaseUi? = null,
    /** The epoch day the Daily Case was chosen for. */
    val dailyDay: Long = 0,
    val cases: List<DocketCaseUi> = emptyList(),
    val totalCount: Int = 0,
    val solvedCount: Int = 0,
    val filter: DocketFilter = DocketFilter(),
    val families: List<FamilyOptionUi> = emptyList(),
    /** The previewed case: the one picked, else the Daily Case if it is listed, else the first listed one. */
    val selectedCaseId: String? = null,
    val preview: DocketPreviewUi? = null,
) {
    val isEmpty: Boolean get() = !loading && cases.isEmpty()
}

sealed interface DocketUiEvent {
    data class ClaimFilterChanged(val claim: ClaimFilter) : DocketUiEvent

    /** null shows every family. */
    data class FamilyFilterChanged(val family: String?) : DocketUiEvent

    data class StatusFilterChanged(val status: StatusFilter) : DocketUiEvent

    data class SortChanged(val sort: DocketSort) : DocketUiEvent

    data object ClearFilters : DocketUiEvent

    /** Shows [caseId] in the preview pane (Expanded). */
    data class CaseSelected(val caseId: String) : DocketUiEvent

    /** Opens [caseId] on the Bench. */
    data class CaseOpened(val caseId: String) : DocketUiEvent
}

sealed interface DocketEffect {
    /** A case was opened in the Bench session; the host shows the Bench. */
    data object ShowBench : DocketEffect
}

/** "Refute", "Arbitrate", "Stress", "Lineage". */
fun claimLabel(claim: ClaimKind): String = claim.name.lowercase().replaceFirstChar { it.uppercase() }
