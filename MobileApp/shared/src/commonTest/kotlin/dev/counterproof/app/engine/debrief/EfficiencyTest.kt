package dev.counterproof.app.engine.debrief

import kotlin.test.Test
import kotlin.test.assertEquals

/** Blueprint Section 4.5's Efficiency formula and session rating score. */
class EfficiencyTest {
    @Test
    fun `no witness means zero efficiency whatever the counts`() {
        assertEquals(0, Efficiency.of(null, referenceElements = 2, validProbes = 3, totalProbes = 3, parProbes = 5))
        assertEquals(Efficiency.Breakdown(0.0, 0.0, 0.0, 0), Efficiency.breakdown(null, 2, 3, 3, 5))
    }

    @Test
    fun `the weighted formula, exactly`() {
        // longest-run: first witness 9 elements, reference [0, 0]: S_size = 3/10; 5 of 7 valid within par 5.
        // 100 * (0.5 * 0.3 + 0.3 * 1 + 0.2 * 5/7) = 59.29
        assertEquals(59, Efficiency.of(9, 2, validProbes = 5, totalProbes = 7, parProbes = 5))
        // Ten valid probes against par 5: S_probes = 1 / (1 + 5/5) = 0.5; half valid: 100 * (0.5 + 0.15 + 0.1) = 75.
        assertEquals(75, Efficiency.of(2, 2, validProbes = 10, totalProbes = 20, parProbes = 5))
        val b = Efficiency.breakdown(9, 2, 5, 7, 5)
        assertEquals(0.3, b.sSize, 1e-12)
        assertEquals(1.0, b.sProbes, 1e-12)
        assertEquals(5.0 / 7.0, b.sValid, 1e-12)
        assertEquals(59, b.efficiency)
    }

    @Test
    fun `a perfect session scores 100 and the par boundary is inclusive`() {
        assertEquals(100, Efficiency.of(2, 2, validProbes = 5, totalProbes = 5, parProbes = 5))
        // One over par: S_probes = 5/6, so 50 + 25 + 20.
        assertEquals(95, Efficiency.of(2, 2, validProbes = 6, totalProbes = 6, parProbes = 5))
    }

    @Test
    fun `half points round up exactly`() {
        // 50 + 30 + 20 * 1/40 = 80.5
        assertEquals(81, Efficiency.of(2, 2, validProbes = 1, totalProbes = 40, parProbes = 5))
    }

    @Test
    fun `a witness smaller than the reference caps S_size at one`() {
        assertEquals(100, Efficiency.of(1, 5, validProbes = 4, totalProbes = 4, parProbes = 6))
    }

    @Test
    fun `degenerate inputs are guarded`() {
        // par 0 counts as 1: three valid probes give S_probes = 1/3.
        assertEquals(80, Efficiency.of(2, 2, validProbes = 3, totalProbes = 3, parProbes = 0))
        // No probes counted at all: S_valid = 0.
        assertEquals(80, Efficiency.of(2, 2, validProbes = 0, totalProbes = 0, parProbes = 6))
        // Negative or absurd counts are clamped rather than overflowing.
        assertEquals(80, Efficiency.of(-3, -1, validProbes = 0, totalProbes = 0, parProbes = -4))
        val huge = Efficiency.of(Int.MAX_VALUE, 0, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        assertEquals(50, huge)
    }

    @Test
    fun `rating score rewards a clean witness within three times par`() {
        assertEquals(1.0, Efficiency.ratingScore(true, validProbes = 1, parProbes = 5, revealsUsed = 0))
        assertEquals(1.0, Efficiency.ratingScore(true, validProbes = 15, parProbes = 5, revealsUsed = 0))
        assertEquals(0.75, Efficiency.ratingScore(true, validProbes = 16, parProbes = 5, revealsUsed = 0))
    }

    @Test
    fun `a reveal costs a quarter and abandoning scores zero`() {
        assertEquals(0.75, Efficiency.ratingScore(true, validProbes = 2, parProbes = 5, revealsUsed = 1))
        assertEquals(0.0, Efficiency.ratingScore(false, validProbes = 2, parProbes = 5, revealsUsed = 0))
        assertEquals(0.0, Efficiency.ratingScore(false, validProbes = 0, parProbes = 5, revealsUsed = 1))
        // par 0 counts as 1, so three valid probes are still within 3 * par.
        assertEquals(1.0, Efficiency.ratingScore(true, validProbes = 3, parProbes = 0, revealsUsed = 0))
    }
}
