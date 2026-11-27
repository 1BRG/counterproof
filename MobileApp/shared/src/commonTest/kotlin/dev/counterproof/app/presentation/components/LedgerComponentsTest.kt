package dev.counterproof.app.presentation.components

import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.presentation.components.ledger.DefaultBandThresholds
import dev.counterproof.app.presentation.components.ledger.RatingChartMath
import dev.counterproof.app.presentation.components.ledger.RatingPointUi
import dev.counterproof.app.presentation.components.ledger.RigorUi
import dev.counterproof.app.presentation.components.ledger.ratingChartStateDescription
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The fault-family labels shared by the Docket and the Ledger, and the [RatingChart][dev.counterproof.app.presentation.components.ledger.RatingChart]'s arithmetic. */
class LedgerComponentsTest {
    @Test
    fun `fourteen canonical families with fixed labels, and a fallback for any other id`() {
        assertEquals(14, FaultFamilies.canonical.size)
        assertEquals("identity-seed", FaultFamilies.canonical.first())
        assertEquals("partial-fix", FaultFamilies.canonical.last())
        assertEquals("Off-by-one", FaultFamilies.label("off-by-one"))
        assertEquals("Quadratic blow-up", FaultFamilies.label("quadratic-blowup"))
        assertEquals("My custom family", FaultFamilies.label("my_custom-family"))
        assertEquals("Hash collision", FaultFamilies.label("hash-collision"))
        assertEquals(FaultFamilies.UNCLASSIFIED, FaultFamilies.label(" -- "))
        assertEquals(
            listOf("identity-seed", "greedy", "a-thing", "zeta"),
            FaultFamilies.ordered(listOf("zeta", "greedy", "a-thing", "identity-seed", "greedy")),
        )
    }

    @Test
    fun `y range covers every band with headroom, at least 400 wide, rounded to hundreds`() {
        val empty = RatingChartMath.yRange(listOf(RatingPointUi(1500f, 350f)))
        assertEquals(1100f, empty[0])
        assertEquals(1900f, empty[1])

        val tight = RatingChartMath.yRange(listOf(RatingPointUi(1850f, 40f), RatingPointUi(1860f, 35f)))
        assertTrue(tight[1] - tight[0] >= RatingChartMath.MIN_SPAN)
        assertTrue(tight[0] <= 1810f - 40f && tight[1] >= 1895f + 40f)
        assertEquals(0f, tight[0] % 100f)

        val wide = RatingChartMath.yRange(listOf(RatingPointUi(900f, 300f), RatingPointUi(2200f, 60f)))
        assertEquals(500f, wide[0])
        assertEquals(2300f, wide[1])
    }

    @Test
    fun `band thresholds and the chart state description`() {
        assertEquals(listOf(900, 1200, 1500, 1800, 2100), DefaultBandThresholds.map { it.rating })
        assertEquals(listOf("Tester", "Prober", "Auditor", "Red-Teamer", "Falsifier"), DefaultBandThresholds.map { it.label })
        assertEquals("Rating 1500, provisional, ±350, 0 points", ratingChartStateDescription(RigorUi.Default, 0))
        assertEquals("Rating 1850, ±95, 1 point", ratingChartStateDescription(RigorUi(1850, 95, provisional = false, band = "Red-Teamer"), 1))
        // Never a bare `?` after a rating.
        assertEquals("1500", RigorUi.Default.text)
    }
}
