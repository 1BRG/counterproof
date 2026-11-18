package dev.counterproof.app.presentation.screens.docket

import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.presentation.components.common.FaultFamilies

/** Docket fixtures for previews, the `11-docket` store screenshot and headless UI tests: the eight bundled Refute cases. */
object DocketPreviewData {
    private fun case(id: String, title: String, family: String, resilience: Int, band: String, closed: Boolean = false, best: Int? = null, daily: Boolean = false) = DocketCaseUi(
        id = id,
        title = title,
        claim = ClaimKind.REFUTE,
        family = family,
        familyLabel = FaultFamilies.label(family),
        resilience = resilience,
        resilienceBand = band,
        closed = closed,
        bestEfficiency = best,
        isDaily = daily,
    )

    val cases: List<DocketCaseUi> = listOf(
        case("max-zero-seed", "Maximum of an array", "identity-seed", 893, "Observer", closed = true, best = 91),
        case("mean-empty", "Integer mean", "empty-input", 940, "Tester", closed = true, best = 74),
        case("second-largest-equal", "Second-largest distinct value", "duplicates", 1150, "Tester"),
        case("window-last", "Largest window sum", "off-by-one", 1100, "Tester"),
        case("midpoint-overflow", "Midpoint of a range", "overflow", 1300, "Prober"),
        case("sum-int", "Sum as Long", "overflow", 1250, "Prober"),
        case("longest-run", "Longest increasing run", "duplicates", 938, "Tester", closed = true, best = 83, daily = true),
        case("coins-greedy", "Fewest coins", "greedy", 1400, "Prober"),
    )

    private val daily = cases.first { it.isDaily }

    val preview = DocketPreviewUi(
        case = daily,
        statement = "Return the length of the longest strictly increasing run.",
        lanes = listOf(
            DocketLaneUi("Suspect", LaneRole.SUSPECT, sealed = false),
            DocketLaneUi("Reference", LaneRole.REFERENCE, sealed = true),
        ),
        parProbes = 5,
    )

    val docket = DocketUiState(
        loading = false,
        daily = daily,
        dailyDay = 20_411,
        cases = cases,
        totalCount = cases.size,
        solvedCount = cases.count { it.closed },
        families = FaultFamilies.ordered(cases.map { it.family }).map { FamilyOptionUi(it, FaultFamilies.label(it)) },
        selectedCaseId = daily.id,
        preview = preview,
    )

    /** Filtered to Solved with nothing left: the empty note and Clear filters. */
    val filteredEmpty = docket.copy(cases = emptyList(), filter = DocketFilter(status = StatusFilter.Solved, family = "greedy"), selectedCaseId = null, preview = null)

    val loading = DocketUiState()
}
