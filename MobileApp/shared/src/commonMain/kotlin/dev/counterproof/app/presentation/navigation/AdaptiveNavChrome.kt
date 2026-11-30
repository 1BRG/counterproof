package dev.counterproof.app.presentation.navigation

import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.guide_nav
import dev.counterproof.app.generated.resources.ic_nav_bench
import dev.counterproof.app.generated.resources.ic_nav_docket
import dev.counterproof.app.generated.resources.ic_nav_guide
import dev.counterproof.app.generated.resources.ic_nav_lab
import dev.counterproof.app.generated.resources.ic_nav_ledger
import dev.counterproof.app.generated.resources.ic_nav_settings
import dev.counterproof.app.generated.resources.nav_bench
import dev.counterproof.app.generated.resources.nav_docket
import dev.counterproof.app.generated.resources.nav_lab
import dev.counterproof.app.generated.resources.nav_ledger
import dev.counterproof.app.generated.resources.nav_monogram
import dev.counterproof.app.generated.resources.nav_settings
import dev.counterproof.app.presentation.components.brand.CounterproofLogo
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** One destination of the nav chrome. [accent] tints its active indicator, icon and label (its mode identity). */
data class TopLevelNavItem(
    val route: TopLevelScreenRoute,
    val label: StringResource,
    val icon: DrawableResource,
    val accent: Color = CounterproofColors.textPrimary,
)

/** The four top-level places, in display order: Solve, Puzzles, Progress, AI Lab. */
val TopLevelNavItems: List<TopLevelNavItem> = listOf(
    TopLevelNavItem(BenchScreenRoute, Res.string.nav_bench, Res.drawable.ic_nav_bench, ModeAccents.Amber),
    TopLevelNavItem(DocketScreenRoute, Res.string.nav_docket, Res.drawable.ic_nav_docket, ModeAccents.Sky),
    TopLevelNavItem(LedgerScreenRoute, Res.string.nav_ledger, Res.drawable.ic_nav_ledger, ModeAccents.Mint),
    TopLevelNavItem(LabScreenRoute, Res.string.nav_lab, Res.drawable.ic_nav_lab, ModeAccents.Violet),
)

/** Test tags of the nav chrome. */
object NavChromeTags {
    const val RAIL = "nav_rail"
    const val BOTTOM_BAR = "nav_bottom_bar"
    const val RAIL_SETTINGS = "nav_rail_settings"
    const val RAIL_GUIDE = "nav_rail_guide"
    const val PHONE_SETTINGS = "nav_phone_settings"
}

/**
 * The North Star navigation frame (blueprint Sections 1.3 and 7.1).
 *
 * - **Compact (phone):** a 64 dp `bgRail` bottom bar with a 1 dp `borderDivider` top edge and the four tabs.
 *   [hideBottomBar] removes it (pushed full-screen routes, and from Phase 2 an open puzzle on Solve, whose `←` returns
 *   to Puzzles). [showPhoneSettingsAction] offers the ⚙ Settings button to top-level Progress and AI Lab through
 *   [LocalPhoneSettingsAction]; their headers place it with [PhoneSettingsAction].
 * - **Medium / Expanded:** a 64 dp `bgRail` left rail with a 1 dp `borderDivider` right edge: the app logo (only when
 *   [showRailLogo]), the four tabs, then the How It Works guide ([onOpenGuide]) directly above ⚙ Settings, pinned at the
 *   bottom (Settings' one permanent home on Desktop). Desktop's title bar already shows the logo in the top-left
 *   corner, so its rail starts straight at `Solve`, level with the 52 dp screen headers; an Android tablet has no title
 *   bar and keeps the logo atop the rail.
 *
 * The chrome owns the navigation-bar insets on the side it occupies, so [content] does not pad for them again.
 */
@Composable
fun AdaptiveNavChrome(
    windowClass: AppWindowClass,
    items: List<TopLevelNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    hideBottomBar: Boolean = false,
    settingsSelected: Boolean = false,
    showPhoneSettingsAction: Boolean = false,
    onOpenGuide: () -> Unit = {},
    showRailLogo: Boolean = getPlatform() == Platform.Android,
    content: @Composable () -> Unit,
) {
    when (windowClass) {
        AppWindowClass.Compact -> Column(modifier = modifier.fillMaxSize().background(CounterproofColors.bgCanvas)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .let { if (!hideBottomBar) it.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else it },
            ) {
                // The ⚙ is not floated over the screen: top-level Progress and AI Lab place [PhoneSettingsAction] in
                // their own header row, below the status bar.
                CompositionLocalProvider(LocalPhoneSettingsAction provides if (showPhoneSettingsAction) onOpenSettings else null) {
                    content()
                }
            }
            if (!hideBottomBar) {
                PhoneBottomBar(items = items, selectedIndex = selectedIndex, onSelect = onSelect)
            }
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier = modifier.fillMaxSize().background(CounterproofColors.bgCanvas)) {
            NavRail(
                items = items,
                selectedIndex = if (settingsSelected) -1 else selectedIndex,
                onSelect = onSelect,
                settingsSelected = settingsSelected,
                onOpenSettings = onOpenSettings,
                onOpenGuide = onOpenGuide,
                showLogo = showRailLogo,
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

// ── Desktop / tablet rail ───────────────────────────────────────────────────────

@Composable
private fun NavRail(
    items: List<TopLevelNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    settingsSelected: Boolean,
    onOpenSettings: () -> Unit,
    onOpenGuide: () -> Unit,
    showLogo: Boolean,
) {
    Column(
        modifier = Modifier
            .width(CounterproofTokens.RailWidth)
            .fillMaxHeight()
            .background(CounterproofColors.bgRail)
            .drawBehind {
                val stroke = CounterproofTokens.DividerWidth.toPx()
                val x = size.width - stroke / 2f
                drawLine(CounterproofColors.borderDivider, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
            }
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .padding(top = if (showLogo) 14.dp else 0.dp, bottom = 14.dp)
            .testTag(NavChromeTags.RAIL),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showLogo) {
            RailLogo()
            Spacer(Modifier.height(20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            items.forEachIndexed { index, item ->
                NavTab(
                    label = stringResource(item.label),
                    icon = item.icon,
                    accent = item.accent,
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    modifier = Modifier.width(CounterproofTokens.RailWidth).height(56.dp),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        val guide = stringResource(Res.string.guide_nav)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onOpenGuide)
                .semantics { contentDescription = guide }
                .testTag(NavChromeTags.RAIL_GUIDE),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painter = painterResource(Res.drawable.ic_nav_guide), contentDescription = null, tint = CounterproofColors.textMuted, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(6.dp))
        val settings = stringResource(Res.string.nav_settings)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (settingsSelected) CounterproofColors.bgHover else CounterproofColors.bgRail)
                .selectable(selected = settingsSelected, role = Role.Tab, onClick = onOpenSettings)
                .semantics { contentDescription = settings }
                .testTag(NavChromeTags.RAIL_SETTINGS),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_nav_settings),
                contentDescription = null,
                tint = if (settingsSelected) CounterproofColors.textPrimary else CounterproofColors.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RailLogo() {
    val name = stringResource(Res.string.nav_monogram)
    CounterproofLogo(modifier = Modifier.size(36.dp).semantics { contentDescription = name })
}

// ── Phone bottom bar ────────────────────────────────────────────────────────────

@Composable
private fun PhoneBottomBar(
    items: List<TopLevelNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CounterproofColors.bgRail)
            .drawBehind {
                val stroke = CounterproofTokens.DividerWidth.toPx()
                drawLine(CounterproofColors.borderDivider, Offset(0f, stroke / 2f), Offset(size.width, stroke / 2f), strokeWidth = stroke)
            }
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .height(CounterproofTokens.BottomBarHeight)
            .testTag(NavChromeTags.BOTTOM_BAR),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            NavTab(
                label = stringResource(item.label),
                icon = item.icon,
                accent = item.accent,
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/**
 * The phone chrome's Settings action, offered to the current top-level screen (`null` when it has none: off Compact,
 * on Solve / Puzzles, or on a pushed route). Read by [PhoneSettingsAction].
 */
val LocalPhoneSettingsAction = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The phone ⚙ Settings button for a top-level header row (Progress beside `+ Import Proof`, AI Lab beside its title).
 * Renders nothing unless the chrome offers [LocalPhoneSettingsAction].
 */
@Composable
fun PhoneSettingsAction(modifier: Modifier = Modifier) {
    val onClick = LocalPhoneSettingsAction.current ?: return
    val settings = stringResource(Res.string.nav_settings)
    Box(
        modifier = modifier
            .size(CounterproofTokens.MinTouch)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = settings }
            .testTag(NavChromeTags.PHONE_SETTINGS),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_nav_settings),
            contentDescription = null,
            tint = CounterproofColors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

// ── Shared tab ──────────────────────────────────────────────────────────────────

/**
 * An icon in a pill indicator over a small sans label. Selected, the indicator takes a 14% [accent] fill and the icon
 * and label take the [accent] itself, so each tab carries its own mode colour. Borderless.
 */
@Composable
private fun NavTab(
    label: String,
    icon: DrawableResource,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = if (selected) accent else CounterproofColors.textMuted
    Column(
        modifier = modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(CircleShape)
                .background(if (selected) ModeAccents.tint(accent) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painter = painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = CounterproofTypography.uiCaption.copy(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = ink,
            maxLines = 1,
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AdaptiveNavChromeCompactPreview() {
    AppTheme(isDarkMode = true) {
        AdaptiveNavChrome(
            windowClass = AppWindowClass.Compact,
            items = TopLevelNavItems,
            selectedIndex = 2,
            onSelect = {},
            onOpenSettings = {},
            showPhoneSettingsAction = true,
        ) {
            Box(Modifier.fillMaxSize()) { PhoneSettingsAction(Modifier.align(Alignment.TopEnd)) }
        }
    }
}

@Preview(widthDp = 1440, heightDp = 900)
@Composable
private fun AdaptiveNavChromeExpandedPreview() {
    AppTheme(isDarkMode = true) {
        AdaptiveNavChrome(windowClass = AppWindowClass.Expanded, items = TopLevelNavItems, selectedIndex = 0, onSelect = {}, onOpenSettings = {}, showRailLogo = false) {
            Box(Modifier.fillMaxSize())
        }
    }
}
