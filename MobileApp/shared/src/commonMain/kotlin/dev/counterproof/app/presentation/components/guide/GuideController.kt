package dev.counterproof.app.presentation.components.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.guide_page_help
import dev.counterproof.app.presentation.navigation.AgentRunScreenRoute
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.BoutScreenRoute
import dev.counterproof.app.presentation.navigation.CapsuleScreenRoute
import dev.counterproof.app.presentation.navigation.DebriefScreenRoute
import dev.counterproof.app.presentation.navigation.DistillScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.FoundryScreenRoute
import dev.counterproof.app.presentation.navigation.ImportDataScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.LedgerScreenRoute
import dev.counterproof.app.presentation.navigation.LineageScreenRoute
import dev.counterproof.app.presentation.navigation.ReplayScreenRoute
import dev.counterproof.app.presentation.navigation.RulingsScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.SettingsScreenRoute
import dev.counterproof.app.presentation.navigation.TelemetryScreenRoute
import dev.counterproof.app.presentation.navigation.TunnelScreenRoute
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * The How It Works guide's five tabs, each tied to the [tourKind] its one-tap tour button starts: the Quick Overview
 * for [Overview], a chapter mini-tour for the others.
 */
enum class GuideTab(val tourKind: TourKind) {
    Overview(TourKind.QuickOverview),
    SolveTrace(TourKind.SolveTrace),
    PuzzlesBots(TourKind.PuzzlesBots),
    ProgressProofs(TourKind.ProgressProofs),
    AiLab(TourKind.AiLab),
    ;

    companion object {
        /** The tab the guide opens on from [route] (the screen on top of the back stack); no route or Settings is the Overview. */
        fun forRoute(route: ScreenRoute?): GuideTab = when (route) {
            null, SettingsScreenRoute -> Overview
            BenchScreenRoute, is ReplayScreenRoute, is RulingsScreenRoute, is TunnelScreenRoute, is LineageScreenRoute -> SolveTrace
            DocketScreenRoute, is BoutScreenRoute -> PuzzlesBots
            LedgerScreenRoute, is CapsuleScreenRoute, is DebriefScreenRoute, is DistillScreenRoute -> ProgressProofs
            LabScreenRoute, is AgentRunScreenRoute, FoundryScreenRoute, TelemetryScreenRoute, ImportDataScreenRoute -> AiLab
        }
    }
}

/**
 * Whether the How It Works guide is open, and on which [activeTab]. Owned by the app root, which draws the [GuideSheet]
 * over everything; the nav host reports the screen on top through [updateRoute], so a plain [open] lands on the tab
 * that explains it.
 */
@Stable
class GuideController {
    var isOpen: Boolean by mutableStateOf(false)
        private set

    var activeTab: GuideTab by mutableStateOf(GuideTab.Overview)
        private set

    private var currentRoute: ScreenRoute? = null

    /** The screen now on top of the back stack (null before the nav host reports one). */
    fun updateRoute(route: ScreenRoute?) {
        currentRoute = route
    }

    /** Opens the guide on [tab], or on the current screen's tab when [tab] is null. */
    fun open(tab: GuideTab? = null) {
        activeTab = tab ?: GuideTab.forRoute(currentRoute)
        isOpen = true
    }

    fun selectTab(tab: GuideTab) {
        activeTab = tab
    }

    fun close() {
        isOpen = false
    }
}

/**
 * The guide's entry actions, offered to every surface that links to it (the rail, the Solve `⋯` and `⌘K` menus,
 * Settings, the page `?` buttons) without threading callbacks through each screen. [replayTour] runs the Quick
 * Overview; [startTour] runs any [TourKind] (the guide's per-tab tour button), and by default falls back to
 * [replayTour]. [openGuideTab] opens the guide on one tab, and by default falls back to [openGuide].
 */
class GuideActions(
    val openGuide: () -> Unit,
    val replayTour: () -> Unit,
    val startTour: (TourKind) -> Unit = { replayTour() },
    val openGuideTab: (GuideTab) -> Unit = { openGuide() },
)

/** The app root's [GuideActions]; no-ops outside it (previews and tests). */
val LocalGuideActions = staticCompositionLocalOf { GuideActions(openGuide = {}, replayTour = {}) }

/**
 * A page header's `?`: a 36 dp `bgElevated` disc inside a 44 dp touch target that opens the guide on [tab] through
 * [LocalGuideActions], so screens keep their public signatures.
 */
@Composable
fun PageGuideButton(tab: GuideTab, modifier: Modifier = Modifier) {
    val actions = LocalGuideActions.current
    val description = stringResource(Res.string.guide_page_help)
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) { actions.openGuideTab(tab) }
            .semantics { contentDescription = description }
            .testTag(GuideTags.PAGE_HELP),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(CounterproofColors.bgElevated), contentAlignment = Alignment.Center) {
            Text("?", style = CounterproofTypography.uiLabel, color = CounterproofColors.textSecondary)
        }
    }
}
