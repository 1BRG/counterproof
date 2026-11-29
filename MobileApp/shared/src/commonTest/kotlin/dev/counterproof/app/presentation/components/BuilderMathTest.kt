package dev.counterproof.app.presentation.components

import androidx.compose.ui.input.key.Key
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.presentation.components.builder.BarScale
import dev.counterproof.app.presentation.components.builder.IntervalGrab
import dev.counterproof.app.presentation.components.builder.IntervalMath
import dev.counterproof.app.presentation.components.builder.StringCellsMath
import dev.counterproof.app.presentation.components.builder.keypadInput
import dev.counterproof.app.presentation.components.builder.keypadKeyOf
import dev.counterproof.app.presentation.components.builder.stepClamped
import dev.counterproof.app.presentation.components.common.dividerMove
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
    fun `the interval number line maps values both ways and a drag delta in value units`() {
        val left = 16f
        val right = 416f // 400 px for -100..100: 2 px per unit
        assertEquals(left, IntervalMath.xOf(-100, -100, 100, left, right))
        assertEquals(216f, IntervalMath.xOf(0, -100, 100, left, right))
        assertEquals(right, IntervalMath.xOf(100, -100, 100, left, right))
        for (v in -100..100) assertEquals(v, IntervalMath.valueAt(IntervalMath.xOf(v, -100, 100, left, right), -100, 100, left, right))
        assertEquals(-100, IntervalMath.valueAt(-50f, -100, 100, left, right), "clamped")
        assertEquals(100, IntervalMath.valueAt(9_999f, -100, 100, left, right), "clamped")
        assertEquals(Int.MAX_VALUE, IntervalMath.valueAt(right, Int.MIN_VALUE, Int.MAX_VALUE, left, right), "a full Int range does not overflow")
        assertEquals(216f, IntervalMath.xOf(7, 7, 7, left, right), "a one-value range sits in the middle")
        assertEquals(7, IntervalMath.valueAt(300f, 7, 7, left, right))
        assertEquals(5L, IntervalMath.deltaFor(10f, -100, 100, 400f))
        assertEquals(-5L, IntervalMath.deltaFor(-10f, -100, 100, 400f))
        assertEquals(1, IntervalMath.rowAt(32f + 48f + 1f, 32f, 48f))
        assertEquals(-1, IntervalMath.rowAt(10f, 32f, 48f), "the axis")
    }

    @Test
    fun `a press grabs an end, the body or a point, with ends getting the outer quarters of a narrow bar`() {
        val h = 16f
        assertEquals(IntervalGrab.Start, IntervalMath.grabAt(105f, 100f, 300f, h))
        assertEquals(IntervalGrab.End, IntervalMath.grabAt(290f, 100f, 300f, h))
        assertEquals(IntervalGrab.Body, IntervalMath.grabAt(200f, 100f, 300f, h))
        assertEquals(null, IntervalMath.grabAt(80f, 100f, 300f, h), "outside the handles")
        assertEquals(IntervalGrab.Point, IntervalMath.grabAt(102f, 100f, 100f, h))
        // A 20 px bar (narrower than three handles): 0..5 start, 5..15 body, 15..20 end.
        assertEquals(IntervalGrab.Start, IntervalMath.grabAt(95f, 100f, 120f, h))
        assertEquals(IntervalGrab.Body, IntervalMath.grabAt(110f, 100f, 120f, h))
        assertEquals(IntervalGrab.End, IntervalMath.grabAt(120f, 100f, 120f, h), "a press on the end handle holds the end")
    }

    @Test
    fun `ends snap to the other intervals, zero and the bounds, so touching intervals are easy`() {
        val items = listOf(IntervalV(0, 10), IntervalV(20, 40), IntervalV(10, 20))
        assertEquals(listOf(20, 40, 10, 0, -100, 100), IntervalMath.snapTargets(items, 0, -100, 100), "its own ends are not targets")
        val xOf = { v: Int -> 216f + 2f * v } // -100..100 over 16..416
        assertEquals(20, IntervalMath.snap(xOf(20) + 5f, listOf(20, 40), 6f, xOf))
        assertNull(IntervalMath.snap(xOf(20) + 7f, listOf(20, 40), 6f, xOf), "beyond 6 px")
        assertEquals(10, IntervalMath.snap(xOf(10) + 0.5f, listOf(11, 10), 6f, xOf), "the closest target wins")

        val (moved, target) = IntervalMath.snapBody(IntervalV(22, 32), listOf(20, 40), 6f, -100, 100, xOf)
        assertEquals(IntervalV(20, 30), moved, "the body moves so its start lands on the neighbour's end")
        assertEquals(20, target)
        assertEquals(IntervalV(22, 32) to null, IntervalMath.snapBody(IntervalV(22, 32), listOf(60), 6f, -100, 100, xOf))
    }

    @Test
    fun `drags keep start at most end inside the bounds and the keypad pushes the other end`() {
        val iv = IntervalV(0, 10)
        assertEquals(IntervalV(10, 10), IntervalMath.dragStart(iv, 25, -100), "a start never passes its end")
        assertEquals(IntervalV(-100, 10), IntervalMath.dragStart(iv, -500, -100))
        assertEquals(IntervalV(0, 0), IntervalMath.dragEnd(iv, -5, 100), "an end never passes its start")
        assertEquals(IntervalV(0, 100), IntervalMath.dragEnd(iv, 500, 100))
        assertEquals(IntervalV(90, 100), IntervalMath.translate(iv, 1_000, -100, 100), "a move keeps the width at the bound")
        assertEquals(IntervalV(-100, -90), IntervalMath.translate(iv, Long.MIN_VALUE, -100, 100))
        assertEquals(IntervalV(30, 30), IntervalMath.withStart(iv, 30, -100, 100))
        assertEquals(IntervalV(-5, -5), IntervalMath.withEnd(iv, -5, -100, 100))
        assertEquals(IntervalV(100, 100), IntervalMath.withStart(iv, 9_999, -100, 100))
        assertEquals(IntervalV(10, 30), IntervalMath.next(listOf(iv), -100, 100), "an added interval touches the last one")
        assertEquals(IntervalV(0, 20), IntervalMath.next(emptyList(), -100, 100))
        assertEquals(IntervalV(100, 100), IntervalMath.next(listOf(IntervalV(90, 100)), -100, 100), "stays within the bound")
        assertEquals("[0, 1], [1, 2]", IntervalMath.text(listOf(IntervalV(0, 1), IntervalV(1, 2))))
    }

    @Test
    fun `string cells cycle the alphabet both ways and edit at the tail within the lengths`() {
        val abc = "abcdefgh"
        assertEquals('c', StringCellsMath.cycle(abc, 'a', 2))
        assertEquals('h', StringCellsMath.cycle(abc, 'a', -1), "wraps backwards")
        assertEquals('a', StringCellsMath.cycle(abc, 'h', 1), "wraps forwards")
        assertEquals('b', StringCellsMath.cycle(abc, 'z', 1), "a letter outside the alphabet starts from its first letter")
        assertEquals('a', StringCellsMath.cycle("", 'q', 5), "an empty alphabet falls back to a")
        assertEquals(2, StringCellsMath.stepsFor(-50f, 24f), "dragging up moves forward")
        assertEquals(-1, StringCellsMath.stepsFor(30f, 24f))
        assertEquals(0, StringCellsMath.stepsFor(-10f, 24f))
        assertEquals(0.5f, StringCellsMath.reelFor(-36f, 24f), 1e-6f)
        assertEquals("axc", StringCellsMath.setChar("abc", 1, 'x'))
        assertEquals("abc", StringCellsMath.setChar("abc", 7, 'x'))
        assertEquals("abcc", StringCellsMath.append("abc", abc, 10), "appends a copy of the last letter")
        assertEquals("a", StringCellsMath.append("", abc, 10))
        assertEquals("abc", StringCellsMath.append("abc", abc, 3), "at the maximum")
        assertEquals("ab", StringCellsMath.removeLast("abc", 0))
        assertEquals("ab", StringCellsMath.removeLast("ab", 2), "at the minimum")
        assertEquals("", StringCellsMath.removeLast("", 0))
    }

    @Test
    fun `hardware keys type into the keypad`() {
        var text = "9"
        for (key in listOf(Key.Backspace, Key.Four, Key.NumPad2, Key.Minus)) text = keypadInput(text, keypadKeyOf(key)!!)

        assertEquals("-42", text)
        assertEquals(null, keypadKeyOf(Key.Spacebar))
    }

    @Test
    fun `a selected keypad value is replaced by the first digit`() {
        assertEquals("5", keypadInput("25", '5', selected = true))
        assertEquals("255", keypadInput("25", '5', selected = false))
        assertEquals("", keypadInput("25", '<', selected = true), "Backspace clears a selected value")
        assertEquals("-25", keypadInput("25", '-', selected = true), "the sign key still toggles the value shown")
    }

    @Test
    fun `an interval label edits the start left of its prefix and the end right of it`() {
        // `[0, 10]` 70 px wide from x = 100, `[0, ` 40 px of it.
        assertEquals(true, IntervalMath.labelEndAt(110f, 100f, 70f, 40f, 4f))
        assertEquals(false, IntervalMath.labelEndAt(150f, 100f, 70f, 40f, 4f))
        assertEquals(null, IntervalMath.labelEndAt(90f, 100f, 70f, 40f, 4f))
        assertEquals(null, IntervalMath.labelEndAt(180f, 100f, 70f, 40f, 4f))
        // After the end handle when it fits before the limit, else before the start handle.
        assertEquals(60f, IntervalMath.labelLeft(10f, 50f, 70f, 10f, 200f))
        assertEquals(20f, IntervalMath.labelLeft(100f, 150f, 70f, 10f, 200f))
        // Room on neither side (a full-width bar): centred inside it, never over the start handle at x = 10.
        assertEquals(45f, IntervalMath.labelLeft(10f, 150f, 70f, 10f, 200f))
        assertEquals(45f, IntervalMath.labelLeft(10f, 150f, 70f, 10f, 200f, inner = 20f))
    }

    @Test
    fun `a centred interval label clears both handles and its tap target follows it`() {
        // `[0, 100]` on a full-width bar from 16 to 300 (limit 304): 80 px wide, `[0, ` 40 px of it.
        val left = IntervalMath.labelLeft(16f, 300f, 80f, 10f, 304f, inner = 20f)
        assertEquals(118f, left)
        assertTrue(left >= 16f + 20f && left + 80f <= 300f - 20f)
        // Taps on the label's left half edit the start, its right half the end; the old corner spot misses it.
        assertEquals(true, IntervalMath.labelEndAt(left + 10f, left, 80f, 40f, 4f))
        assertEquals(false, IntervalMath.labelEndAt(left + 70f, left, 80f, 40f, 4f))
        assertEquals(null, IntervalMath.labelEndAt(5f, left, 80f, 40f, 4f))
        // A bar too short for the label and its clearance centres it on the bar, inside the line.
        assertEquals(0f, IntervalMath.labelLeft(10f, 40f, 70f, 10f, 60f, inner = 20f))
    }
}
