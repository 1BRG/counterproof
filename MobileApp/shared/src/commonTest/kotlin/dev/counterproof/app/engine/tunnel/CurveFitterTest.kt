package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [CurveFitter] on synthetic curves of every class and on real Kite VM fuel curves (blueprint Section 4.5). */
class CurveFitterTest {
    private val fitter = CurveFitter()
    private val sizes = listOf(16, 32, 64, 128, 256, 512, 1024, 2048)

    private fun synthetic(cls: ComplexityClass, c: Double, ns: List<Int> = sizes): List<SweepPoint> = ns.map { n -> SweepPoint(n, (c * cls.g(n.toDouble())).toLong(), steps = n.toLong()) }

    private fun FitResult.assertFinite() {
        for (x in listOf(exponent, r2, constant)) assertTrue(x.isFinite(), "non-finite value in $this")
    }

    @Test
    fun syntheticCurvesOfEveryClassAreRecoveredConfidently() {
        for (cls in ComplexityClass.entries) {
            // 2^n fits in a Long only for small n: sweep it over 32..60.
            val ns = if (cls == ComplexityClass.EXPONENTIAL) listOf(32, 40, 48, 56, 60) else sizes
            val c = if (cls == ComplexityClass.EXPONENTIAL) 3.0 else 7.0
            val fit = assertNotNull(fitter.fit(synthetic(cls, c, ns)), "$cls")
            assertEquals(cls, fit.best, "$cls")
            assertTrue(fit.confident, "$cls: runner-up ${fit.runnerUp}")
            assertFalse(fit.truncated)
            assertTrue(abs(fit.constant - c) / c < 0.01, "$cls: constant ${fit.constant}")
            fit.assertFinite()
        }
        val quad = fitter.fit(synthetic(ComplexityClass.N_SQUARED, 5.0))!!
        assertTrue(abs(quad.exponent - 2.0) < 1e-6, "exponent ${quad.exponent}")
        assertTrue(quad.r2 > 0.999999)
        assertEquals("n^2 (exponent 2.00, R² 1.00)", quad.describe())
    }

    @Test
    fun logSpaceKeepsHugeSizesFinite() {
        assertEquals(2048.0 * ln(2.0), CurveFitter.lnG(ComplexityClass.EXPONENTIAL, 2048.0))
        assertTrue(ComplexityClass.EXPONENTIAL.g(2048.0).isInfinite(), "g itself overflows, which is why lnG exists")
        for (cls in ComplexityClass.entries) {
            for (n in listOf(0.0, 1.0, 2.0, 32.0, 1024.0, 2048.0, 1e6)) {
                val v = CurveFitter.lnG(cls, n)
                assertTrue(v.isFinite() && v >= 0.0, "$cls at $n: $v")
                if (cls != ComplexityClass.EXPONENTIAL || n <= 64.0) assertTrue(abs(v - ln(cls.g(n))) < 1e-9, "$cls at $n agrees with ln g")
            }
        }
        // A real-sized sweep up to 2048 with the exponential class among the candidates.
        val fit = fitter.fit(synthetic(ComplexityClass.N_LOG_N, 11.0))!!
        assertEquals(ComplexityClass.N_LOG_N, fit.best)
        fit.assertFinite()
    }

    @Test
    fun flatCurvesAndTooFewPointsAreHandled() {
        val flat = fitter.fit(sizes.map { SweepPoint(it, 19, 3) })!!
        assertEquals(ComplexityClass.CONSTANT, flat.best)
        assertEquals(0.0, flat.exponent)
        assertEquals(1.0, flat.r2)
        assertEquals(19.0, flat.constant, 1e-9)
        assertTrue(flat.confident)

        assertNull(fitter.fit(emptyList()))
        // Only n >= 32, untrapped, positive fuel count: three usable points.
        val few = listOf(SweepPoint(16, 100, 1), SweepPoint(32, 200, 1), SweepPoint(64, 400, 1), SweepPoint(128, 0, 1), SweepPoint(256, 1600, 1, TrapKind.DivideByZero), SweepPoint(512, 3200, 1))
        assertNull(fitter.fit(few))
        assertNotNull(fitter.fit(few + SweepPoint(1024, 6400, 1)))
    }

    @Test
    fun costTrapsMarkTheFitTruncated() {
        val points = synthetic(ComplexityClass.N_SQUARED, 3.0, listOf(16, 32, 64, 128, 256)) + SweepPoint(512, 50_000_000, 1, TrapKind.OutOfFuel)
        val fit = fitter.fit(points)!!
        assertTrue(fit.truncated)
        assertEquals(ComplexityClass.N_SQUARED, fit.best, "the trapped point is not fitted")
        assertEquals("at least n^2", fit.label)
        for (kind in listOf(TrapKind.StackOverflow, TrapKind.HeapLimit)) {
            assertTrue(fitter.fit(synthetic(ComplexityClass.N, 3.0) + SweepPoint(4096, 10, 1, kind))!!.truncated, "$kind")
        }
        assertFalse(fitter.fit(synthetic(ComplexityClass.N, 3.0) + SweepPoint(4096, 10, 1, TrapKind.IndexOutOfBounds))!!.truncated, "a behaviour trap is not a cost")
    }

    @Test
    fun confidenceNeedsAMarginOfFiveHundredths() {
        // The geometric mean of n log n and n^2 is equally far from both in log space: no margin at all.
        fun between(n: Int) = 1000.0 * kotlin.math.exp((CurveFitter.lnG(ComplexityClass.N_LOG_N, n.toDouble()) + CurveFitter.lnG(ComplexityClass.N_SQUARED, n.toDouble())) / 2)
        val fit = fitter.fit(listOf(32, 64, 128, 256).map { SweepPoint(it, between(it).toLong(), 1) })!!
        assertEquals(setOf(ComplexityClass.N_LOG_N, ComplexityClass.N_SQUARED), setOf(fit.best, fit.runnerUp))
        assertFalse(fit.confident, "${fit.best} vs ${fit.runnerUp}")
        assertTrue(fit.describe().startsWith("likely "), fit.describe())
        assertEquals(0.05, CurveFitter.CONFIDENCE_MARGIN)

        // A pure n^2 curve beats its nearest neighbour (n^2 log n) by far more than the margin.
        assertTrue(fitter.fit(synthetic(ComplexityClass.N_SQUARED, 2.0, listOf(32, 64, 128, 256)))!!.confident)
    }

    @Test
    fun realVmCurvesAreClassified() {
        val programs = mapOf(
            ComplexityClass.CONSTANT to """
                fun solve(a: IntArray): Int {
                    return 7
                }
            """,
            ComplexityClass.LOG_N to """
                fun solve(a: IntArray): Int {
                    var lo = 0
                    var hi = a.size
                    while (lo < hi) {
                        val mid = lo + (hi - lo) / 2
                        if (mid < 3) {
                            hi = mid
                        } else {
                            lo = mid + 1
                        }
                    }
                    return lo
                }
            """,
            ComplexityClass.N to """
                fun solve(a: IntArray): Long {
                    var s = 0L
                    for (x in a) {
                        s += x.toLong()
                    }
                    return s
                }
            """,
            ComplexityClass.N_LOG_N to """
                fun solve(a: IntArray): Int {
                    var count = 0
                    for (i in 0 until a.size) {
                        var k = a.size
                        while (k > 1) {
                            k = k / 2
                            count++
                        }
                    }
                    return count
                }
            """,
            ComplexityClass.N_SQUARED to """
                fun solve(a: IntArray): Int {
                    var count = 0
                    for (i in 0 until a.size) {
                        for (j in 0 until a.size) {
                            if (a[i] < a[j]) {
                                count++
                            }
                        }
                    }
                    return count
                }
            """,
            ComplexityClass.N_CUBED to """
                fun solve(a: IntArray): Int {
                    val m = a.size / 4
                    var count = 0
                    for (i in 0 until m) {
                        for (j in 0 until m) {
                            for (k in 0 until m) {
                                count++
                            }
                        }
                    }
                    return count
                }
            """,
        )
        for ((cls, source) in programs) {
            val case = CaseFixtures.compile(CaseFixtures.stress("curve-${cls.name.lowercase()}", source))
            val points = SizeSweep.points(case, 0, "all-equal", SizeSweep.defaultSizes(case), seed = 1L)
            assertTrue(points.isNotEmpty() && points.all { it.trap == null }, "$cls: $points")
            val fit = assertNotNull(fitter.fit(points), "$cls: $points")
            assertEquals(cls, fit.best, "$cls: ${points.map { it.n to it.fuel }}")
            assertTrue(fit.confident, "$cls: runner-up ${fit.runnerUp} on ${points.map { it.n to it.fuel }}")
            fit.assertFinite()
        }
    }
}
