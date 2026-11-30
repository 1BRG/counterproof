package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.components.brand.CounterproofMarkGeometry
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The app mark sits dead centre on its tile, measured on the curves themselves (round caps and crimson slice included). */
class CounterproofMarkGeometryTest {
    private val tileCenter = CounterproofMarkGeometry.ARTBOARD / 2f

    @Test
    fun `the mark's tight bounding-box centre is the tile centre`() {
        val bounds = CounterproofMarkGeometry.markBounds()
        assertEquals(tileCenter, bounds.centerX, 1f, "horizontal centre")
        assertEquals(tileCenter, bounds.centerY, 1f, "vertical centre")
        // Equal breathing room on opposite sides, to the same pixel.
        assertTrue(abs(bounds.left - (CounterproofMarkGeometry.ARTBOARD - bounds.right)) <= 1f, "left vs right margin")
        assertTrue(abs(bounds.top - (CounterproofMarkGeometry.ARTBOARD - bounds.bottom)) <= 1f, "top vs bottom margin")
    }

    @Test
    fun `tight bounds follow the arc, not its control hull`() {
        // The obsidian arc's top control points overshoot to y = -5.73; the curve itself tops out at the layer's y = 0.
        val obsidian = CounterproofMarkGeometry.obsidian
        val local = CounterproofMarkGeometry.tightBounds(obsidian.pathData)
        assertEquals(0f, local.left, 0.01f)
        assertEquals(0f, local.top, 0.05f)
        assertEquals(obsidian.width, local.right - local.left, 1f)
        assertEquals(obsidian.height, local.bottom - local.top, 1f)
    }

    @Test
    fun `every layer stays inside the tile`() {
        for (layer in CounterproofMarkGeometry.layers) {
            val b = CounterproofMarkGeometry.tightBounds(layer.pathData, layer.x, layer.y)
            assertTrue(b.left > 0f && b.top > 0f && b.right < CounterproofMarkGeometry.ARTBOARD && b.bottom < CounterproofMarkGeometry.ARTBOARD)
        }
    }
}
