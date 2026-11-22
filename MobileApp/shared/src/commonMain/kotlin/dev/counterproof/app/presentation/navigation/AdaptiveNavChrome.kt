package dev.counterproof.app.presentation.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.counterproof.app.presentation.theme.MonoType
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

/** The four top-level places, in display order: Play, Puzzles, Stats, AI. */
val TopLevelNavItems: List<TopLevelNavItem> = listOf(
    TopLevelNavItem(BenchScreenRoute, Res.string.nav_bench, Res.drawable.ic_nav_bench),
    TopLevelNavItem(DocketScreenRoute, Res.string.nav_docket, Res.drawable.ic_nav_docket),
    TopLevelNavItem(LedgerScreenRoute, Res.string.nav_ledger, Res.drawable.ic_nav_ledger),
    TopLevelNavItem(LabScreenRoute, Res.string.nav_lab, Res.drawable.ic_nav_lab),
)

/** The slim rail's width on Medium and Expanded (`DESIGN.md`). */
private val RailWidth = 60.dp

/**
 * The adaptive navigation frame (`DESIGN.md`, Navigation). Compact puts Koko's [BottomNavigationBar] under [content]
 * behind a 1 dp hairline; Medium and Expanded put a slim 60 dp rail beside it, separated by a 1 dp hairline (labels
 * under the icons on Expanded, icons only on Medium). The active place gets a [BenchTokens.PrimaryAction] indicator.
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
                HorizontalDivider(thickness = 1.dp, color = BenchTokens.Grid)
                BottomNavigationBar(
                    items = items.map { BottomNavItem(label = it.label, icon = it.icon, route = it.route.toString()) },
                    selectedIndex = selectedIndex,
                    indicatorColor = BenchTokens.PrimaryAction.copy(alpha = 0.18f),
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
            VerticalDivider(thickness = 1.dp, color = BenchTokens.Grid)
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

/** A 60 dp rail: the CP mark, then one 52 dp tile per place (icon over a short label on Expanded). */
@Composable
private fun NavRail(
    items: List<TopLevelNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    showLabels: Boolean,
) {
    Column(
        Modifier
            .fillMaxHeight()
            .width(RailWidth)
            .background(BenchTokens.SurfaceRaised)
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(32.dp).border(1.dp, BenchTokens.TextSecondary, RoundedCornerShape(BenchTokens.RadiusTight)),
            contentAlignment = Alignment.Center,
        ) {
            Text("CP", style = MonoType.caption.copy(fontWeight = FontWeight.Medium), color = BenchTokens.TextPrimary)
        }
        Spacer(Modifier.height(10.dp))
        items.forEachIndexed { index, item ->
            val label = stringResource(item.label)
            val selected = index == selectedIndex
            Column(
                Modifier
                    .width(52.dp)
                    .height(if (showLabels) 52.dp else 44.dp)
                    .background(if (selected) BenchTokens.SurfaceElevated else Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .semantics {
                        this.selected = selected
                        role = Role.Tab
                        if (!showLabels) contentDescription = label
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    modifier = Modifier.size(18.dp),
                    painter = painterResource(item.icon),
                    contentDescription = null,
                    tint = if (selected) BenchTokens.PrimaryAction else BenchTokens.TextMuted,
                )
                if (showLabels) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) BenchTokens.TextPrimary else BenchTokens.TextMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun AdaptiveNavChromeCompactPreview() {
    AppTheme(isDarkMode = true) {
        AdaptiveNavChrome(windowClass = AppWindowClass.Compact, items = TopLevelNavItems, selectedIndex = 0, onSelect = {}) {
            Box(Modifier.fillMaxSize().background(BenchTokens.Surface))
        }
    }
}

@Preview(widthDp = 1024, heightDp = 640)
@Composable
private fun AdaptiveNavChromeExpandedPreview() {
    AppTheme(isDarkMode = true) {
        AdaptiveNavChrome(windowClass = AppWindowClass.Expanded, items = TopLevelNavItems, selectedIndex = 1, onSelect = {}) {
            Box(Modifier.fillMaxWidth().fillMaxHeight().background(BenchTokens.Surface))
        }
    }
}
