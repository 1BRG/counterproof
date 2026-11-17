package dev.counterproof.app.presentation.navigation

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Back-stack behaviour of [Navigator]. Routes are a sealed hierarchy, so tests can only use the
 * routes that exist; with Bench as the sole destination in Epic 0, a second Bench entry stands in
 * for a pushed screen. Epic 5 restores the multi-tab cases (per-tab back stacks, returning to the
 * primary tab, unregistered tab fails fast) once the four top-level routes land.
 */
class NavigatorTest {

    private fun newState(
        start: TopLevelScreenRoute = BenchScreenRoute,
        topLevel: Set<TopLevelScreenRoute> = setOf(BenchScreenRoute),
        primary: TopLevelScreenRoute = BenchScreenRoute,
    ): NavigationState {
        val topLevelBackStacks: Map<TopLevelScreenRoute, SnapshotStateList<ScreenRoute>> =
            topLevel.associateWith { route -> mutableStateListOf<ScreenRoute>(route) }
        val currentBackstack: SnapshotStateList<ScreenRoute> =
            mutableStateListOf<ScreenRoute>().apply { addAll(topLevelBackStacks.getValue(start)) }
        return NavigationState(
            topLevelBackStacks = topLevelBackStacks,
            defaultBackstack = mutableStateListOf(),
            primaryTopLevelRoute = primary,
            currentBackstack = currentBackstack,
        )
    }

    @Test
    fun `starts on the bench`() {
        val nav = Navigator(newState())
        assertEquals(BenchScreenRoute, nav.state.topLevelRoute)
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute), nav.state.currentBackstack.toList())
    }

    @Test
    fun `add pushes onto the current back stack`() {
        val nav = Navigator(newState())
        nav.add(BenchScreenRoute)
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute, BenchScreenRoute), nav.state.currentBackstack.toList())
    }

    @Test
    fun `navigating to the active top-level route is a no-op`() {
        val nav = Navigator(newState())
        nav.navigate(BenchScreenRoute)
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute), nav.state.currentBackstack.toList())
    }

    @Test
    fun `goBack pops when more than one entry`() {
        val nav = Navigator(newState())
        nav.add(BenchScreenRoute)
        nav.goBack()
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute), nav.state.currentBackstack.toList())
    }

    @Test
    fun `goBack on the primary root is a no-op`() {
        val nav = Navigator(newState())
        nav.goBack()
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute), nav.state.currentBackstack.toList())
        assertEquals(BenchScreenRoute, nav.state.topLevelRoute)
    }

    @Test
    fun `set clears the back stack back to the route root`() {
        val nav = Navigator(newState())
        nav.add(BenchScreenRoute)
        nav.add(BenchScreenRoute)
        nav.set(BenchScreenRoute)
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute), nav.state.currentBackstack.toList())
    }

    @Test
    fun `replace swaps the top entry`() {
        val nav = Navigator(newState())
        nav.add(BenchScreenRoute)
        nav.replace(BenchScreenRoute)
        assertEquals(listOf<ScreenRoute>(BenchScreenRoute, BenchScreenRoute), nav.state.currentBackstack.toList())
    }
}
