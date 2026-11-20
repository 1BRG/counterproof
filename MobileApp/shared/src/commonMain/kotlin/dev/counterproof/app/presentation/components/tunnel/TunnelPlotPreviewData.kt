package dev.counterproof.app.presentation.components.tunnel

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.CurveFitter
import dev.counterproof.app.engine.tunnel.SweepPoint
import dev.counterproof.app.engine.vm.TrapKind

/**
 * Plot fixtures modelled on the calibrated Stress cases (seed 42): S01 `quicksort-first-pivot` (budget 64·n log n,
 * `sorted-up` breaks it at n = 64 with 35,362 fuel and fits n^2; `random` stays within at n log n) and S03
 * `tree-height-recursive` (budget 96·n, `bamboo` traps StackOverflow at 2,048; `balanced` is linear throughout).
 */
object TunnelPlotPreviewData {
    val budget = TunnelBudgetUi(Budget(ComplexityClass.N_LOG_N, 64.0, "a"))
    val sizes: List<Int> = listOf(16, 32, 64, 128, 256, 512, 1024)

    /** S01 `sorted-up`: quadratic, over budget from n = 64; the sweep stops after the 5M-fuel point at 1,024. */
    val sortedUpPoints: List<SweepPoint> = listOf(
        SweepPoint(16, 2_925, 375),
        SweepPoint(32, 9_806, 1_257),
        SweepPoint(64, 35_362, 4_541),
        SweepPoint(128, 136_738, 17_530),
        SweepPoint(256, 541_106, 69_372),
        SweepPoint(512, 2_151_682, 275_857),
        SweepPoint(1024, 8_590_338, 1_101_325),
    )

    /** S01 `random` (median of three seeds): n log n, within budget everywhere. */
    val randomPoints: List<SweepPoint> = listOf(
        SweepPoint(16, 1_412, 181, recipeSeed = 43),
        SweepPoint(32, 3_530, 452, recipeSeed = 42),
        SweepPoint(64, 8_445, 1_083, recipeSeed = 44),
        SweepPoint(128, 19_712, 2_527, recipeSeed = 42),
        SweepPoint(256, 45_046, 5_775, recipeSeed = 43),
        SweepPoint(512, 101_340, 12_992, recipeSeed = 42),
        SweepPoint(1024, 225_290, 28_883, recipeSeed = 44),
    )

    val quicksort: List<TunnelSeriesUi> = listOf(
        series(0, "sorted-up", sortedUpPoints, budget, hue = 0, marker = TunnelMarker.Circle, familyLabel = "Sorted ↑"),
        series(0, "random", randomPoints, budget, hue = 1, marker = TunnelMarker.Square, familyLabel = "Random"),
    )

    val treeBudget = TunnelBudgetUi(Budget(ComplexityClass.N, 96.0, "parent"))
    val treeSizes: List<Int> = listOf(16, 32, 64, 128, 256, 512, 1024, 2048)

    /** S03 `bamboo`: linear through 1,024, then the recursion runs out of stack at 2,048. */
    val bambooPoints: List<SweepPoint> = listOf(
        SweepPoint(16, 668, 92),
        SweepPoint(32, 1_324, 182),
        SweepPoint(64, 2_636, 362),
        SweepPoint(128, 5_260, 722),
        SweepPoint(256, 10_508, 1_442),
        SweepPoint(512, 21_004, 2_882),
        SweepPoint(1024, 41_996, 5_762),
        SweepPoint(2048, 52_488, 7_201, trap = TrapKind.StackOverflow),
    )

    /** S03 `balanced`: linear all the way to 2,048. */
    val balancedPoints: List<SweepPoint> = listOf(
        SweepPoint(16, 652, 90),
        SweepPoint(32, 1_292, 178),
        SweepPoint(64, 2_572, 354),
        SweepPoint(128, 5_132, 706),
        SweepPoint(256, 10_252, 1_410),
        SweepPoint(512, 20_492, 2_818),
        SweepPoint(1024, 40_972, 5_634),
        SweepPoint(2048, 81_932, 11_266),
    )

    val trees: List<TunnelSeriesUi> = listOf(
        series(0, "bamboo", bambooPoints, treeBudget, hue = 0, marker = TunnelMarker.Circle, familyLabel = "Bamboo"),
        series(0, "balanced", balancedPoints, treeBudget, hue = 1, marker = TunnelMarker.Square, familyLabel = "Balanced"),
    )

    /** A series as the Tunnel shows it, fitted with the real [CurveFitter]. */
    fun series(lane: Int, family: String, points: List<SweepPoint>, budget: TunnelBudgetUi?, hue: Int = lane, marker: TunnelMarker = TunnelMarker.Circle, familyLabel: String = family, laneLabel: String = "Lane $lane"): TunnelSeriesUi = TunnelSeriesUi(
        key = TunnelSeriesUi.keyOf(lane, family),
        lane = lane,
        laneLabel = laneLabel,
        family = family,
        familyLabel = familyLabel,
        points = tunnelPoints(points, budget),
        fit = CurveFitter().fit(points),
        hue = hue,
        marker = marker,
    )
}
