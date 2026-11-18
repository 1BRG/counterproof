package dev.counterproof.app.presentation.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.components.bottomnav.BottomNavItem
import dev.counterproof.app.designsystem.components.bottomnav.BottomNavigationBar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.ic_nav_bench
import dev.counterproof.app.generated.resources.ic_nav_docket
import dev.counterproof.app.generated.resources.ic_nav_lab
import dev.counterproof.app.generated.resources.ic_nav_ledger
import dev.counterproof.app.generated.resources.nav_bench
import dev.counterproof.app.generated.resources.nav_docket
import dev.counterproof.app.generated.resources.nav_lab
import dev.counterproof.app.generated.resources.nav_ledger
import dev.counterproof.app.presentation.theme.BenchTokens
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** One destination of the nav chrome. */
data class TopLevelNavItem(
    val route: TopLevelScreenRoute,
    val label: StringResource,
    val icon: DrawableResource,
)

/** The four top-level places, in display order. */
val TopLevelNavItems: List<TopLevelNavItem> = listOf(
    TopLevelNavItem(BenchScreenRoute, Res.string.nav_bench, Res.drawable.ic_nav_bench),
    TopLevelNavItem(DocketScreenRoute, Res.string.nav_docket, Res.drawable.ic_nav_docket),
    TopLevelNavItem(LedgerScreenRoute, Res.string.nav_ledger, Res.drawable.ic_nav_ledger),
    TopLevelNavItem(LabScreenRoute, Res.string.nav_lab, Res.drawable.ic_nav_lab),
)

/**
 * The adaptive navigation frame (blueprint Sections 1.3 and 7.1). Compact puts Koko's [BottomNavigationBar] under
 * [content]; Medium puts an icons-only Material 3 [NavigationRail] beside it; Expanded adds labels to the rail.
 *
 * [showBar] hides the Compact bottom bar on pushed full-screen routes; the rail is always shown. The chrome owns the
 * navigation-bar insets on the side it occupies, so [content] does not pad for them again.
 */
@Composable
fun AdaptiveNavChrome(
    windowClass: AppWindowClass,
    items: List<TopLevelNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showBar: Boolean = true,
    content: @Composable () -> Unit,
) {
    when (windowClass) {
        AppWindowClass.Compact -> Column(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .let { if (showBar) it.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else it },
            ) {
                content()
            }
            if (showBar) {
                BottomNavigationBar(
                    items = items.map { BottomNavItem(label = it.label, icon = it.icon, route = it.route.toString()) },
                    selectedIndex = selectedIndex,
                    onClickItem = { clicked -> items.indexOfFirst { it.label == clicked.label }.takeIf { it >= 0 }?.let(onSelect) },
                )
            }
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier = modifier.fillMaxSize()) {
            NavRail(
                items = items,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                showLabels = windowClass == AppWindowClass.Expanded,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .consumeWindowInsets(WindowInsets.systemBars.only(WindowInsetsSides.Start))
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun NavRail(
    items: List<TopLevelNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    showLabels: Boolean,
) {
    NavigationRail(
        modifier = Modifier.fillMaxHeight(),
        containerColor = AppTheme.colors.bottomNav.background,
    ) {
        Spacer(Modifier.height(8.dp))
        items.forEachIndexed { index, item ->
            val label = stringResource(item.label)
            val selected = index == selectedIndex
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(index) },
                icon = {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        painter = painterResource(item.icon),
                        contentDescription = if (showLabels) null else label,
                    )
                },
                label = if (showLabels) {
                    {
                        Text(
                            text = label,
                            style = AppTheme.typography.bodyExtraSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                } else {
                    null
                },
                alwaysShowLabel = showLabels,
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = AppTheme.colors.bottomNav.selectedTextIcon,
                    selectedTextColor = AppTheme.colors.bottomNav.selectedTextIcon,
                    indicatorColor = BenchTokens.Grid,
                    unselectedIconColor = AppTheme.colors.bottomNav.unselectedTextIcon,
                    unselectedTextColor = AppTheme.colors.bottomNav.unselectedTextIcon,
                ),
            )
        }
    }
}

@Preview
@Composable
private fun AdaptiveNavChromeCompactPreview() {
    AppTheme(isDarkMode = true) {
        AdaptiveNavChrome(windowClass = AppWindowClass.Compact, items = TopLevelNavItems, selectedIndex = 0, onSelect = {}) {
            Box(Modifier.fillMaxSize())
        }
    }
}

@Preview(widthDp = 1024, heightDp = 640)
@Composable
private fun AdaptiveNavChromeExpandedPreview() {
    AppTheme(isDarkMode = true) {
        AdaptiveNavChrome(windowClass = AppWindowClass.Expanded, items = TopLevelNavItems, selectedIndex = 1, onSelect = {}) {
            Box(Modifier.fillMaxSize())
        }
    }
}
