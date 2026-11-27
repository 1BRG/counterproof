package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.components.brand.LaunchFormat
import dev.counterproof.app.presentation.components.brand.LaunchTimeline
import dev.counterproof.app.presentation.components.brand.SPEED_SCALE
import dev.counterproof.app.presentation.components.brand.landHero
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LaunchTimelineTest {
    private val formats = LaunchFormat.entries

    /** The tracks that only ever move forward (the coral hairline flashes and the overlay fades, so they are checked apart). */
    private fun forwardTracks(timeline: LaunchTimeline): List<Pair<String, (Float) -> Float>> = listOf(
        "dotScale" to timeline::dotScale,
        "trimEnd" to timeline::trimEnd,
        "trimStart" to timeline::trimStart,
        "heroGlide" to timeline::heroGlide,
        "cCrossfade" to timeline::cCrossfade,
        "wordmarkClip" to timeline::wordmarkClip,
        "tagline" to timeline::tagline,
    )

    @Test
    fun `every track stays within 0 to 1 and forward tracks never step back`() {
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            for ((name, track) in forwardTracks(timeline)) {
                var previous = track(-50f)
                assertEquals(0f, previous, "$format $name starts at 0")
                var t = -50f
                while (t <= timeline.totalMs + 200) {
                    val value = track(t)
                    assertTrue(value in 0f..1f, "$format $name at $t ms = $value")
                    assertTrue(value >= previous - EPSILON, "$format $name stepped back at $t ms: $previous → $value")
                    previous = value
                    t += 1f
                }
            }
            var t = 0f
            while (t <= timeline.totalMs + 200) {
                assertTrue(timeline.coral(t) in 0f..1f, "$format coral at $t ms")
                assertTrue(timeline.overlayAlpha(t) in 0f..1f, "$format overlay alpha at $t ms")
                assertTrue(timeline.overlayAlpha(t) <= timeline.overlayAlpha(t - 1f) + EPSILON, "$format overlay alpha rose at $t ms")
                t += 1f
            }
        }
    }

    @Test
    fun `one speed knob paces everything at 1x`() {
        assertEquals(1.0f, SPEED_SCALE, "ship at the spec's pace")
        assertEquals(250, LaunchTimeline.WARM_UP_MS)
    }

    @Test
    fun `desktop runs 3800 ms of motion, a 450 ms hold and a 300 ms fade, with the tagline`() {
        val timeline = LaunchTimeline.Expanded
        assertEquals(3800, timeline.settledAt)
        assertEquals(4250, timeline.holdEnd)
        assertEquals(4550, timeline.totalMs)
        assertEquals(300, timeline.fadeOutMs)
        assertSettled(timeline)
        assertTrue(timeline.hasTagline)
        assertEquals(1f, timeline.tagline(3800f))
        assertEquals(0f, timeline.tagline(3549f))
    }

    @Test
    fun `phone runs 3200 ms of motion, a 350 ms hold and a 250 ms fade, with no tagline`() {
        val timeline = LaunchTimeline.Compact
        assertEquals(3200, timeline.settledAt)
        assertEquals(3550, timeline.holdEnd)
        assertEquals(3800, timeline.totalMs)
        assertEquals(250, timeline.fadeOutMs)
        assertSettled(timeline)
        assertTrue(!timeline.hasTagline)
        var t = 0f
        while (t <= timeline.totalMs) {
            assertEquals(0f, timeline.tagline(t))
            t += 1f
        }
    }

    @Test
    fun `the split sits at 1150 ms on desktop and at 0_842 of that on the phone`() {
        assertEquals(1150f, LaunchTimeline.Expanded.splitAt)
        assertEquals(1150f * LaunchTimeline.PHONE_PACE, LaunchTimeline.Compact.splitAt, 2f)
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            assertEquals(timeline.splitFraction, timeline.trimEnd(timeline.splitAt), 1e-5f, "$format tips reach the split point")
        }
    }

    @Test
    fun `trimEnd glides through the split with matched velocity, never braking to a crawl`() {
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            val split = timeline.splitAt
            val h = 1f
            val before = (timeline.trimEnd(split) - timeline.trimEnd(split - h)) / h
            val after = (timeline.trimEnd(split + h) - timeline.trimEnd(split)) / h
            assertTrue(abs(before - after) <= 0.06f * after, "$format velocity jumps at the split: $before → $after")
            assertEquals(timeline.splitVelocity, after, 0.06f * timeline.splitVelocity, "$format split velocity")

            // At least a third of the runway's average speed: the tips are still clearly moving through the hairline.
            val runwayAverage = timeline.splitFraction / (split - timeline.trimEndStart())
            assertTrue(after >= runwayAverage / 3f, "$format crawls through the split: $after vs average $runwayAverage")

            // And the coral hairline is lit as they cross.
            assertEquals(1f, timeline.coral(split), "$format coral at the split")
        }
    }

    @Test
    fun `trimStart stops exactly at the C spine, so the remaining arc is the hero C`() {
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            assertEquals(timeline.spineFraction, timeline.trimStart(timeline.totalMs.toFloat()), 1e-6f)
            var t = 0f
            while (t <= timeline.totalMs) {
                assertTrue(timeline.trimStart(t) <= timeline.spineFraction + EPSILON, "$format trimStart passed the spine at $t")
                assertTrue(timeline.trimStart(t) <= timeline.trimEnd(t) + EPSILON, "$format trim window inverted at $t")
                t += 1f
            }
        }
        assertEquals(0.8228f, LaunchTimeline.Expanded.spineFraction)
        assertEquals(0.6291f, LaunchTimeline.Compact.spineFraction)
    }

    @Test
    fun `the tail is still retracting while the arms finish drawing, and the glide waits for a near-complete C`() {
        for (format in formats) {
            val timeline = LaunchTimeline.of(format)
            var overlap = false
            var t = 0f
            while (t <= timeline.totalMs) {
                if (timeline.trimStart(t) > 0f && timeline.trimEnd(t) < 1f) overlap = true
                if (timeline.heroGlide(t) > 0f) {
                    assertEquals(1f, timeline.trimEnd(t), "$format glides before the arms are drawn at $t")
                    assertTrue(timeline.trimStart(t) >= timeline.spineFraction * 0.99f, "$format glides with a tail at $t")
                }
                t += 1f
            }
            assertTrue(overlap, "$format retract and draw overlap (one continuous motion)")
        }
    }

    @Test
    fun `the hero C lands on the glyph ink box, edges and height matched`() {
        // Desktop hero C ink box (596.4..819.2 × 320..580 about 720, 450) onto a 114.8 px glyph at x 243.6.
        val landing = landHero(596.4f, 320f, 580f, 720f, 450f, glyphLeft = 243.6f, glyphTop = 372.9f, glyphBottom = 487.7f)
        assertEquals(0.4415f, landing.scale, 1e-3f)
        assertEquals(298.2f, landing.cx, 0.1f)
        val landedLeft = landing.cx + (596.4f - 720f) * landing.scale
        val landedTop = landing.cy + (320f - 450f) * landing.scale
        val landedBottom = landing.cy + (580f - 450f) * landing.scale
        assertEquals(243.6f, landedLeft, 1e-3f)
        assertEquals(372.9f, landedTop, 1e-3f)
        assertEquals(487.7f, landedBottom, 1e-3f)
    }

    private fun LaunchTimeline.trimEndStart(): Float {
        var t = 0f
        while (trimEnd(t) <= 0f) t += 1f
        return t - 1f
    }

    private fun assertSettled(timeline: LaunchTimeline) {
        val t = timeline.settledAt.toFloat()
        for ((name, track) in forwardTracks(timeline).filter { it.first != "tagline" && it.first != "trimStart" }) {
            assertEquals(1f, track(t), 1e-5f, "$name done by $t ms")
        }
        assertEquals(timeline.spineFraction, timeline.trimStart(t), 1e-6f, "tail tucked in by $t ms")
        assertEquals(0f, timeline.coral(t), "coral out by $t ms")
        assertEquals(1f, timeline.overlayAlpha(timeline.holdEnd.toFloat()), "opaque through the hold")
        assertEquals(0f, timeline.overlayAlpha(timeline.totalMs.toFloat()), "gone at the end")
    }

    private companion object {
        const val EPSILON = 1e-5f
    }
}
