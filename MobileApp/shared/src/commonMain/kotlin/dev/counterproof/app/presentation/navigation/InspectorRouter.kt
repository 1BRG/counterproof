package dev.counterproof.app.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.InspectorRequest
import org.koin.compose.koinInject

/**
 * Opens Debrief, Capsule, Replay, Rulings and Tunnel where the window class wants them (blueprint Section 7.1): on
 * [AppWindowClass.Expanded] they are not pushed; the request goes to the Bench Inspector through
 * [BenchSessionHolder] and the Bench tab is shown with its own back stack popped to the Bench. Otherwise the route is
 * pushed with the [Navigator]. Any other route (and an empty Capsule id, which means Import) is always pushed.
 */
class InspectorRouter(
    private val navigator: Navigator,
    private val windowClass: AppWindowClass,
    private val holder: BenchSessionHolder,
) {
    fun open(route: ScreenRoute) {
        val request = requestFor(route)
        if (windowClass == AppWindowClass.Expanded && request != null) {
            holder.inspect(request)
            showBench()
        } else {
            navigator.navigate(route)
        }
    }

    /** Shows the Bench tab at its root. */
    fun showBench() {
        navigator.switchToTab(BenchScreenRoute)
        val stack = navigator.state.currentBackstack
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    companion object {
        /** The Inspector request for [route], or null when it is always pushed. */
        fun requestFor(route: ScreenRoute): InspectorRequest? = when (route) {
            is DebriefScreenRoute -> InspectorRequest.Debrief(route.sessionId)
            is CapsuleScreenRoute -> route.capsuleId.takeIf { it.isNotEmpty() }?.let { InspectorRequest.Capsule(it) }
            is ReplayScreenRoute -> InspectorRequest.Replay(route.witnessId, route.initialStep)
            is RulingsScreenRoute -> InspectorRequest.Rulings(route.caseId)
            is TunnelScreenRoute -> InspectorRequest.Tunnel(route.caseId)
            else -> null
        }
    }
}

/** The [InspectorRouter] for the current window class and [LocalNavigator]. */
@Composable
fun rememberInspectorRouter(): InspectorRouter {
    val navigator = LocalNavigator.current
    val windowClass = LocalAppWindowClass.current
    val holder = koinInject<BenchSessionHolder>()
    return remember(navigator, windowClass, holder) { InspectorRouter(navigator, windowClass, holder) }
}
