package dev.counterproof.app.engine.rating

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Glicko-2 against Glickman's worked example, plus inactivity, deviation floors and the Rigor bands. */
class Glicko2ReferenceTest {
    private val glicko = Glicko2()

    @Test
    fun `reproduces Glickman's worked example`() {
        val player = RatingState(1500.0, 200.0, 0.06, lastPlayedDay = 10)
        val results = listOf(
            RatingState(1400.0, 30.0) to 1.0,
            RatingState(1550.0, 100.0) to 0.0,
            RatingState(1700.0, 300.0) to 0.0,
        )

        val after = glicko.update(player, results, today = 10)

        assertEquals(1464.06, after.rating, 0.01)
        assertEquals(151.52, after.deviation, 0.01)
        assertEquals(0.05999, after.volatility, 0.0001)
        assertEquals(10, after.lastPlayedDay)
    }

    @Test
    fun `a win raises the rating, a loss lowers it, and the opponent moves the other way`() {
        val me = RatingState(1500.0, 120.0, 0.06, lastPlayedDay = 5)
        val case = RatingState(1500.0, 120.0, 0.06, lastPlayedDay = 5)

        val won = glicko.update(me, case, 1.0, today = 5)
        val caseLost = glicko.update(case, me, 0.0, today = 5)
        val lost = glicko.update(me, case, 0.0, today = 5)

        assertTrue(won.rating > 1500.0)
        assertTrue(lost.rating < 1500.0)
        assertEquals(won.rating - 1500.0, 1500.0 - caseLost.rating, 1e-9) // symmetric pair
        assertTrue(won.deviation < 120.0, "a game adds information")
        assertEquals(1500.0, glicko.update(me, case, 0.5, today = 5).rating, 1e-9) // a draw between equals
    }

    @Test
    fun `no results only grows the deviation for the days of inactivity`() {
        val player = RatingState(1620.0, 50.0, 0.06, lastPlayedDay = 100)

        val after = glicko.update(player, emptyList(), today = 200)

        val phi = 50.0 / Glicko2.SCALE
        val expected = Glicko2.SCALE * sqrt(phi * phi + 100 * 0.06 * 0.06)
        assertEquals(expected, after.deviation, 1e-9)
        assertEquals(1620.0, after.rating)
        assertEquals(0.06, after.volatility)
        assertEquals(100, after.lastPlayedDay, "no game was played")
        assertEquals(50.0, glicko.update(player, emptyList(), today = 100).deviation, 1e-9, "same day: nothing changes")
    }

    @Test
    fun `inactivity is capped at 365 days and the deviation at 350`() {
        val player = RatingState(1500.0, 40.0, 0.03, lastPlayedDay = 0)

        val year = glicko.update(player, emptyList(), today = 365)
        val decade = glicko.update(player, emptyList(), today = 3650)
        assertEquals(year, decade.copy(lastPlayedDay = year.lastPlayedDay))
        assertTrue(year.deviation > 40.0)

        val wild = RatingState(1500.0, 300.0, 0.06, lastPlayedDay = 0)
        assertEquals(350.0, glicko.update(wild, emptyList(), today = 365).deviation)
        // A day before the last game (a clock moved back) never shrinks or grows anything.
        assertEquals(40.0, glicko.update(player.copy(lastPlayedDay = 50), emptyList(), today = 10).deviation, 1e-9)
    }

    @Test
    fun `bundled cases never drop below a deviation of 60`() {
        val falsifier = RatingState(1500.0, 40.0, 0.06)
        var free = RatingState(1500.0, 80.0, 0.02)
        var bundled = free
        repeat(40) { day ->
            free = glicko.update(free, falsifier, 0.5, today = day.toLong())
            bundled = glicko.update(bundled, falsifier, 0.5, today = day.toLong(), minDeviation = Glicko2.BUNDLED_CASE_MIN_DEVIATION)
        }

        assertTrue(free.deviation < 60.0, "without the floor the deviation settles near 35, was ${free.deviation}")
        assertTrue(free.deviation >= Glicko2.MIN_DEVIATION)
        assertEquals(60.0, bundled.deviation)
    }

    @Test
    fun `scores outside 0 to 1 are clamped`() {
        val me = RatingState(1500.0, 100.0, 0.06)
        val them = RatingState(1500.0, 100.0, 0.06)
        assertEquals(glicko.update(me, them, 1.0, 0), glicko.update(me, them, 7.0, 0))
        assertEquals(glicko.update(me, them, 0.0, 0), glicko.update(me, them, -1.0, 0))
    }

    @Test
    fun `display rounds and marks provisional ratings`() {
        val provisional = RatingState(1464.06, 151.52)
        assertEquals(1464, provisional.displayRating)
        assertEquals(152, provisional.displayDeviation)
        assertTrue(provisional.isProvisional)
        assertEquals("1464?", provisional.displayText)

        val settled = RatingState(1799.5, 110.0)
        assertFalse(settled.isProvisional, "RD 110 is no longer provisional")
        assertEquals("1800", settled.displayText)
        assertEquals(RatingBand.RedTeamer, settled.band)
    }

    @Test
    fun `rating bands at their boundaries`() {
        val cases = listOf(
            -400.0 to RatingBand.Observer,
            899.0 to RatingBand.Observer,
            899.49 to RatingBand.Observer,
            899.5 to RatingBand.Tester,
            900.0 to RatingBand.Tester,
            1199.0 to RatingBand.Tester,
            1200.0 to RatingBand.Prober,
            1499.0 to RatingBand.Prober,
            1500.0 to RatingBand.Auditor,
            1799.0 to RatingBand.Auditor,
            1800.0 to RatingBand.RedTeamer,
            2099.0 to RatingBand.RedTeamer,
            2100.0 to RatingBand.Falsifier,
            3200.0 to RatingBand.Falsifier,
        )
        for ((rating, band) in cases) assertEquals(band, RatingBands.of(rating), "rating $rating")
        assertEquals("Red-Teamer", RatingBand.RedTeamer.label)
        assertEquals(RatingBand.Observer, RatingBands.of(Double.NaN))
    }

    // ── Audit of Epic 7 ─────────────────────────────────────────────────────────

    private fun assertSane(state: RatingState, what: String) {
        assertTrue(state.rating.isFinite(), "$what: rating ${state.rating}")
        assertTrue(state.deviation.isFinite() && state.deviation in Glicko2.MIN_DEVIATION..Glicko2.MAX_DEVIATION, "$what: RD ${state.deviation}")
        assertTrue(state.volatility.isFinite() && state.volatility > 0.0, "$what: volatility ${state.volatility}")
    }

    @Test
    fun `extreme but valid inputs stay finite and inside the deviation clamp`() {
        val extremes = listOf(0.0, 3500.0, -5000.0, 1e6)
        val deviations = listOf(30.0, 350.0)
        for (r in extremes) {
            for (rd in deviations) {
                for (or in extremes) {
                    for (ord in deviations) {
                        for (s in listOf(0.0, 0.5, 1.0)) {
                            val player = RatingState(r, rd, 0.06, lastPlayedDay = 20_000)
                            for (today in listOf(19_000L, 20_000L, 20_400L)) {
                                val after = glicko.update(player, RatingState(or, ord), s, today)
                                assertSane(after, "r=$r rd=$rd vs $or/$ord s=$s day=$today")
                                assertTrue(after.lastPlayedDay >= player.lastPlayedDay, "a clock going back never rewinds lastPlayedDay")
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `a damaged triple or result never turns a rating into NaN`() {
        val opponent = RatingState(1500.0, 80.0)
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertSane(glicko.update(RatingState(bad, 200.0), opponent, 1.0, today = 10), "rating $bad")
            assertSane(glicko.update(RatingState(1500.0, bad), opponent, 1.0, today = 10), "deviation $bad")
            assertSane(glicko.update(RatingState(1500.0, 200.0, bad), opponent, 1.0, today = 10), "volatility $bad")
            val ignored = glicko.update(RatingState(1500.0, 200.0, lastPlayedDay = 10), RatingState(bad, 80.0), 1.0, today = 10)
            assertEquals(1500.0, ignored.rating, "an opponent that cannot be scored is not a game")
            assertSane(ignored, "opponent $bad")
        }
        assertSane(glicko.update(RatingState(1500.0, 200.0, 0.0), opponent, 1.0, today = 10), "volatility 0")
        val nanScore = glicko.update(RatingState(1500.0, 200.0, lastPlayedDay = 10), opponent, Double.NaN, today = 10)
        assertEquals(1500.0, nanScore.rating, "a NaN score is not a game")
        assertSane(nanScore, "NaN score")
    }

    @Test
    fun `display values of a damaged state never throw`() {
        val nan = RatingState(Double.NaN, Double.NaN)
        assertEquals(0, nan.displayRating)
        assertEquals(350, nan.displayDeviation)
        assertTrue(nan.isProvisional)
        assertEquals("0?", nan.displayText)
        assertEquals(RatingBand.Observer, nan.band)
    }

    @Test
    fun `a bundled case floor of 60 holds through hundreds of games`() {
        var case = RatingState(1500.0, 80.0, lastPlayedDay = 1)
        var lowest = Double.MAX_VALUE
        repeat(300) { k ->
            // Evenly matched draws (no surprise, so volatility stays low and RD keeps shrinking) and runs of losses.
            val score = if (k < 200) 0.5 else 0.0
            case = glicko.update(case, RatingState(case.rating, 30.0, lastPlayedDay = 1), score, today = 1, minDeviation = Glicko2.BUNDLED_CASE_MIN_DEVIATION)
            lowest = minOf(lowest, case.deviation)
            assertSane(case, "game $k")
        }
        assertTrue(lowest >= Glicko2.BUNDLED_CASE_MIN_DEVIATION, "the floor is never crossed: $lowest")
        // At the floor, a game that would shrink RD further leaves it exactly at 60 (unclamped it would be ~59.9).
        val atFloor = glicko.update(RatingState(1500.0, 60.0, lastPlayedDay = 1), RatingState(1500.0, 30.0), 0.5, today = 1, minDeviation = Glicko2.BUNDLED_CASE_MIN_DEVIATION)
        assertEquals(Glicko2.BUNDLED_CASE_MIN_DEVIATION, atFloor.deviation, 1e-9)
        assertTrue(glicko.update(RatingState(1500.0, 60.0, lastPlayedDay = 1), RatingState(1500.0, 30.0), 0.5, today = 1).deviation < 60.0)
    }
}
