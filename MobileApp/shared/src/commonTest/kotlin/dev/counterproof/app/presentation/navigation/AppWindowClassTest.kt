package dev.counterproof.app.presentation.navigation

import androidx.window.core.layout.WindowSizeClass
import kotlin.test.Test
import kotlin.test.assertEquals

class AppWindowClassTest {
    @Test
    fun `widths map to the Material breakpoints`() {
        assertEquals(AppWindowClass.Compact, WindowSizeClass(minWidthDp = 360, minHeightDp = 800).toAppWindowClass())
        assertEquals(AppWindowClass.Compact, WindowSizeClass(minWidthDp = 599, minHeightDp = 800).toAppWindowClass())
        assertEquals(AppWindowClass.Medium, WindowSizeClass(minWidthDp = 600, minHeightDp = 800).toAppWindowClass())
        assertEquals(AppWindowClass.Medium, WindowSizeClass(minWidthDp = 839, minHeightDp = 800).toAppWindowClass())
        assertEquals(AppWindowClass.Expanded, WindowSizeClass(minWidthDp = 840, minHeightDp = 600).toAppWindowClass())
        assertEquals(AppWindowClass.Expanded, WindowSizeClass(minWidthDp = 1440, minHeightDp = 900).toAppWindowClass())
    }

    @Test
    fun `live bounds map to a window class with phone landscape kept out of Expanded`() {
        assertEquals(AppWindowClass.Compact, appWindowClassFor(widthDp = 390, heightDp = 844))
        assertEquals(AppWindowClass.Medium, appWindowClassFor(widthDp = 844, heightDp = 390))
        assertEquals(AppWindowClass.Expanded, appWindowClassFor(widthDp = 1024, heightDp = 700))
        assertEquals(AppWindowClass.Medium, appWindowClassFor(widthDp = 600, heightDp = 800))
        assertEquals(AppWindowClass.Compact, appWindowClassFor(widthDp = 599, heightDp = 800))
        assertEquals(AppWindowClass.Expanded, appWindowClassFor(widthDp = 840, heightDp = 480))
        assertEquals(AppWindowClass.Medium, appWindowClassFor(widthDp = 840, heightDp = 479))
    }

    @Test
    fun `the nav chrome lists the four top-level places with Bench first`() {
        assertEquals(
            listOf(BenchScreenRoute, DocketScreenRoute, LedgerScreenRoute, LabScreenRoute),
            TopLevelNavItems.map { it.route },
        )
    }
}
