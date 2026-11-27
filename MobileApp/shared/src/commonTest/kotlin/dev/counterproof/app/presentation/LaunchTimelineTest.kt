package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.components.brand.LaunchFormat
import dev.counterproof.app.presentation.components.brand.LaunchGeometry
import dev.counterproof.app.presentation.components.brand.LaunchTimeline
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LaunchTimelineTest {
    private val formats = LaunchFormat.entries

    /** The channels that only ever move forward (the hairline flashes and the overlay fades, so they are checked apart). */
    private fun forwardChannels(timeline: LaunchTimeline): List<Pair<String, (Long) -> Float>> = listOf(
        "dots" to timeline::dots,
        "lockstep" to timeline::lockstep,
        "arms" to timeline::arms,
        "tailRetract" to timeline::tailRetract,
        "slot" to timeline::slot,
        "heroFade" to timeline::heroFade,
        "blueWipe" to timeline::blueWipe,
        "amberWipe" to timeline::amberWipe,
        "settle" to timeline::settle,
        "resolve" to timeline::resolve,
        "tagline" to timeline::tagline,
    )

    @Test
    fun `every channel stays within 0 to 1 and forward channels never step back`() {
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            for ((name, channel) in forwardChannels(timeline)) {
                var previous = channel(-50)
                assertEquals(0f, previous, "$format $name starts at 0")
                var t = -50L
                while (t <= timeline.totalMs + 200) {
                    val value = channel(t)
                    assertTrue(value in 0f..1f, "$format $name at $t ms = $value")
                    assertTrue(value >= previous - EPSILON, "$format $name stepped back at $t ms: $previous → $value")
                    previous = value
                    t++
                }
            }
            var t = 0L
            while (t <= timeline.totalMs + 200) {
                assertTrue(timeline.hairline(t) in 0f..1f, "$format hairline at $t ms")
                assertTrue(timeline.overlayAlpha(t) in 0f..1f, "$format overlay alpha at $t ms")
                if (t > 0) assertTrue(timeline.overlayAlpha(t) <= timeline.overlayAlpha(t - 1) + EPSILON, "$format overlay alpha rose at $t ms")
                t++
            }
        }
    }

    @Test
    fun `desktop runs 1950 ms plus a 350 ms hold, then a quick fade`() {
        val timeline = LaunchTimeline.Expanded
        assertEquals(1950, timeline.settledAt)
        assertEquals(2300, timeline.holdEnd)
        assertEquals(2300 + LaunchTimeline.FADE_OUT_MS, timeline.totalMs)
        assertSettled(timeline)
        assertEquals(1f, timeline.tagline(1950))
    }

    @Test
    fun `phone runs 1350 ms plus a 250 ms hold, with no tagline`() {
        val timeline = LaunchTimeline.Compact
        assertEquals(1350, timeline.settledAt)
        assertEquals(1600, timeline.holdEnd)
        assertEquals(1600 + LaunchTimeline.FADE_OUT_MS, timeline.totalMs)
        assertSettled(timeline)
        for (t in 0L..timeline.totalMs) assertEquals(0f, timeline.tagline(t))
    }

    @Test
    fun `the split flashes the hairline and breaks the arms to 0_35`() {
        val desktop = LaunchTimeline.Expanded
        assertEquals(1f, desktop.hairline(700), "hairline holds between 630 and 770 ms")
        assertEquals(0f, desktop.hairline(860))
        assertEquals(LaunchTimeline.ARMS_AT_SPLIT, desktop.arms(850), 1e-4f)
        assertEquals(0f, desktop.arms(549))

        val phone = LaunchTimeline.Compact
        assertEquals(1f, phone.hairline(480), "hairline holds between 440 and 540 ms")
        assertEquals(LaunchTimeline.ARMS_AT_SPLIT, phone.arms(600), 1e-4f)
    }

    @Test
    fun `amber trails blue and Ending B resolves only after amber lands`() {
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            var t = 0L
            while (t <= timeline.totalMs) {
                assertTrue(timeline.amberWipe(t) <= timeline.blueWipe(t) + EPSILON, "$format amber leads blue at $t ms")
                if (timeline.amberWipe(t) < 1f) assertEquals(0f, timeline.resolve(t), "$format resolves before amber lands at $t ms")
                t++
            }
        }
    }

    @Test
    fun `the hero C arms open on the right with terminals at 318 and 42 degrees`() {
        for (format in formats) {
            val g = LaunchGeometry.of(format)
            assertEquals(318f, normalise(g.blueArmStart + g.blueArmSweep), 1e-3f, "$format blue terminal")
            assertEquals(42f, normalise(g.amberArmStart + g.amberArmSweep), 1e-3f, "$format amber terminal")
            assertTrue(g.blueArmSweep > 0f && g.amberArmSweep < 0f, "$format blue sweeps up (clockwise), amber down")
            assertTrue(abs(g.blueArmStart - 180f - ARM_HALF_ANGLE) < 0.3f, "$format blue meets the split ≈12° above 180°: ${g.blueArmStart}")
            assertTrue(abs(180f - g.amberArmStart - ARM_HALF_ANGLE) < 0.3f, "$format amber meets the split ≈12° below 180°: ${g.amberArmStart}")
        }
    }

    private fun assertSettled(timeline: LaunchTimeline) {
        val t = timeline.settledAt
        for ((name, channel) in forwardChannels(timeline).filter { it.first !in setOf("tagline", "dots", "resolve") }) {
            assertEquals(1f, channel(t), "$name done by ${timeline.settledAt} ms")
        }
        // Ending B's 150 ms resolve lands inside the hold (on the phone it is what the hold opens with).
        assertEquals(1f, timeline.resolve(timeline.holdEnd), "resolved before the hold ends")
        assertEquals(1f, timeline.overlayAlpha(timeline.holdEnd), "opaque through the hold")
        assertEquals(0f, timeline.overlayAlpha(timeline.totalMs), "gone at the end")
    }

    private fun normalise(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

    private companion object {
        const val EPSILON = 1e-5f
        const val ARM_HALF_ANGLE = 12f
    }
}
