package dev.counterproof.app.presentation.components

import androidx.compose.ui.input.key.Key
import dev.counterproof.app.presentation.components.builder.BarScale
import dev.counterproof.app.presentation.components.builder.keypadInput
import dev.counterproof.app.presentation.components.builder.keypadKeyOf
import dev.counterproof.app.presentation.components.builder.stepClamped
import dev.counterproof.app.presentation.components.common.dividerMove
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The arithmetic behind the builder and the split pane: bounds, extremes and empty ranges. */
class BuilderMathTest {
    private fun BarScale.assertWellFormed(values: List<Long>) {
        for (v in values) {
            val f = fraction(v)
            assertFalse(f.isNaN() || f.isInfinite(), "fraction($v) = $f")
            assertTrue(f in 0f..1f, "fraction($v) = $f")
        }
        for (f in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) assertTrue(valueAt(f) in lo..hi, "valueAt($f) = ${valueAt(f)}")
        assertEquals(lo, valueAt(0f))
        assertEquals(hi, valueAt(1f))
    }

    @Test
    fun `a linear scale is exact, even beside Long MIN_VALUE`() {
        val lo = Long.MIN_VALUE
        val scale = BarScale(lo, lo + 100)

        assertTrue(scale.linear)
        assertEquals(0.5f, scale.fraction(lo + 50))
        assertEquals(lo + 50, scale.valueAt(0.5f), "a Double conversion of the values collapses this range to one point")
        for (k in 0L..100L) assertEquals(lo + k, scale.valueAt(scale.fraction(lo + k)))
        scale.assertWellFormed(listOf(lo, lo + 1, lo + 100))
    }

    @Test
    fun `full 32 and 64 bit ranges, negative ranges and a single value are well formed`() {
        BarScale(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).assertWellFormed(listOf(Int.MIN_VALUE.toLong(), -1, 0, 1, 3, Int.MAX_VALUE.toLong()))
        BarScale(Long.MIN_VALUE, Long.MAX_VALUE).assertWellFormed(listOf(Long.MIN_VALUE, -1, 0, 1, Long.MAX_VALUE))
        BarScale(-500, -100).assertWellFormed(listOf(-500, -300, -100))
        assertEquals(-100L, BarScale(-500, -100).zero)

        val single = BarScale(7, 7)
        assertEquals(0f, single.fraction(7))
        assertEquals(7L, single.valueAt(0.5f))
    }

    @Test
    fun `the log scale reaches both 3 and two billion`() {
        val scale = BarScale(0, 2_000_000_000)

        assertFalse(scale.linear)
        assertEquals(3L, scale.valueAt(scale.fraction(3)))
        assertEquals(2_000_000_000L, scale.valueAt(1f))
    }

    @Test
    fun `stepping saturates at the bounds without overflow`() {
        assertEquals(Long.MAX_VALUE, stepClamped(Long.MAX_VALUE - 1, 5, Long.MIN_VALUE, Long.MAX_VALUE))
        assertEquals(Long.MIN_VALUE, stepClamped(Long.MIN_VALUE + 1, -5, Long.MIN_VALUE, Long.MAX_VALUE))
        assertEquals(64L, stepClamped(60, 10, 1, 64))
    }

    @Test
    fun `a divider never gets an empty range when a pane is already below its minimum`() {
        // A wide window let the last pane grow to 70%; the window then shrank so the minimum is now 0.3.
        val a = 0.12f
        val b = 0.18f

        assertEquals(0f, dividerMove(a, b, -0.05f, minShare = 0.3f), "neither pane may shrink further")
        assertEquals(0f, dividerMove(a, b, 0.05f, minShare = 0.3f))
        assertEquals(0.1f, dividerMove(0.5f, 0.5f, 0.1f, minShare = 0.3f), 1e-6f)
        assertEquals(0.2f, dividerMove(0.5f, 0.5f, 0.4f, minShare = 0.3f), 1e-6f, "stops at the neighbour's minimum")
        assertEquals(0.05f, dividerMove(0.1f, 0.6f, 0.05f, minShare = 0.3f), 1e-6f, "an undersized pane may still grow")
    }

    @Test
    fun `hardware keys type into the keypad`() {
        var text = "9"
        for (key in listOf(Key.Backspace, Key.Four, Key.NumPad2, Key.Minus)) text = keypadInput(text, keypadKeyOf(key)!!)

        assertEquals("-42", text)
        assertEquals(null, keypadKeyOf(Key.Spacebar))
    }
}
