package dev.counterproof.app.presentation.screens.tunnel

import dev.counterproof.app.engine.bots.SaboteurPhase
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.components.tunnel.TunnelHoverUi
import dev.counterproof.app.presentation.components.tunnel.TunnelPlotPreviewData

/**
 * Tunnel fixtures for previews, the `07-tunnel` store screenshots and headless UI tests, modelled on the calibrated
 * Stress cases: S01 `quicksort-first-pivot` (`sorted-up` breaks 64·n log n at n = 64 with 35,362 fuel and fits n^2,
 * `random` stays within at n log n) and S03 `tree-height-recursive` (`bamboo` hits the stack limit at 2,048).
 */
object TunnelPreviewData {
    private val sortedUp = TunnelPlotPreviewData.quicksort[0]

    /** S01 after sweeping `sorted-up` and `random`: over budget at n = 64, the witness stored and the case closed. */
    val quicksort = TunnelUiState(
        loading = false,
        caseId = "quicksort-first-pivot",
        caseTitle = "Quicksort, first pivot",
        statement = "Return the values of the array in non-decreasing order. The code must stay within n log n steps on every input; it takes the first element as its pivot.",
        claim = ClaimKind.STRESS,
        sizeParam = "a",
        sizes = TunnelPlotPreviewData.sizes,
        families = listOf(
            TunnelFamilyUi("sorted-up", "Sorted ↑", selected = true, swept = true, overBudget = true),
            TunnelFamilyUi("sorted-down", "Sorted ↓"),
            TunnelFamilyUi("all-equal", "All equal"),
            TunnelFamilyUi("distinct", "Distinct"),
            TunnelFamilyUi("random", "Random", selected = true, swept = true),
        ),
        series = TunnelPlotPreviewData.quicksort,
        selectedSeriesKey = sortedUp.key,
        budget = TunnelPlotPreviewData.budget,
        hovered = TunnelHoverUi.of(sortedUp, sortedUp.points[2], TunnelPlotPreviewData.budget),
        verdict = TunnelVerdictUi(
            withinBudget = false,
            overBudgetAtN = 64,
            failingFamily = "Sorted ↑",
            failingLane = 0,
            classExceeded = true,
            fittedLabel = sortedUp.fit?.label,
            witnessId = "preview-witness",
            hasRecipe = true,
            fuelAtBreak = 35_362,
            budgetAtBreak = TunnelPlotPreviewData.budget.at(64),
        ),
        closed = true,
        reduceMotion = true,
    )

    /** S01 mid-sweep: `random` finished within budget, `sorted-up` streaming in. */
    val streaming = quicksort.copy(
        families = quicksort.families.map { if (it.id == "sorted-up") it.copy(swept = false, overBudget = false, running = true) else it },
        series = listOf(
            TunnelPlotPreviewData.series(0, "sorted-up", TunnelPlotPreviewData.sortedUpPoints.take(2), TunnelPlotPreviewData.budget, hue = 0, familyLabel = "Sorted ↑").copy(running = true),
            TunnelPlotPreviewData.quicksort[1],
        ),
        hovered = null,
        running = true,
        verdict = TunnelVerdictUi(withinBudget = true, fittedLabel = TunnelPlotPreviewData.quicksort[1].fit?.label),
        closed = false,
    )

    /** S03: `bamboo` traps with StackOverflow at 2,048 (a hollow marker at the top edge), `balanced` stays linear. */
    val trapped = TunnelUiState(
        loading = false,
        caseId = "tree-height-recursive",
        caseTitle = "Tree height, recursive",
        statement = "Return the height of the tree. The code must stay within a linear number of steps and must not crash on any tree.",
        claim = ClaimKind.STRESS,
        sizeParam = "parent",
        sizes = TunnelPlotPreviewData.treeSizes,
        families = listOf(
            TunnelFamilyUi("bamboo", "Bamboo", selected = true, swept = true, overBudget = true),
            TunnelFamilyUi("star", "Star"),
            TunnelFamilyUi("balanced", "Balanced", selected = true, swept = true),
        ),
        series = TunnelPlotPreviewData.trees,
        selectedSeriesKey = TunnelPlotPreviewData.trees[0].key,
        budget = TunnelPlotPreviewData.treeBudget,
        verdict = TunnelVerdictUi(
            withinBudget = false,
            overBudgetAtN = 2048,
            failingFamily = "Bamboo",
            failingLane = 0,
            fittedLabel = TunnelPlotPreviewData.trees[0].fit?.label,
            witnessId = "preview-witness",
            hasRecipe = true,
            fuelAtBreak = 52_488,
            budgetAtBreak = TunnelPlotPreviewData.treeBudget.at(2048),
            trapLabel = "stack limit",
        ),
        reduceMotion = true,
    )

    /** S01 mid-run: the Saboteur climbs from `sorted-up` after the race. */
    val saboteur = quicksort.copy(
        running = true,
        saboteur = TunnelSaboteurUi(running = true, phase = SaboteurPhase.CLIMB, probesUsed = 37, maxProbes = 400, leader = "Sorted ↑", peakFuel = 35_362),
    )

    /** Opened, nothing swept yet. */
    val empty = quicksort.copy(
        families = quicksort.families.map { it.copy(swept = false, overBudget = false) },
        series = emptyList(),
        selectedSeriesKey = null,
        hovered = null,
        verdict = null,
        closed = false,
    )

    val loading = TunnelUiState()
}
