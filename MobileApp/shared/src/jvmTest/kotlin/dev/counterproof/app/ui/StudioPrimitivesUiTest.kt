package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.studio.ClosenessBar
import dev.counterproof.app.presentation.components.studio.CodeLineHighlight
import dev.counterproof.app.presentation.components.studio.CodeLineUi
import dev.counterproof.app.presentation.components.studio.FilterPill
import dev.counterproof.app.presentation.components.studio.LineagePairStrip
import dev.counterproof.app.presentation.components.studio.LineagePairUi
import dev.counterproof.app.presentation.components.studio.OutputPill
import dev.counterproof.app.presentation.components.studio.OutputSide
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.SpecCard
import dev.counterproof.app.presentation.components.studio.SyntaxCodeCard
import dev.counterproof.app.presentation.navigation.AdaptiveNavChrome
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.NavChromeTags
import dev.counterproof.app.presentation.navigation.PhoneSettingsAction
import dev.counterproof.app.presentation.navigation.TopLevelNavItems
import dev.counterproof.app.presentation.theme.CounterproofTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlin.test.Test
import kotlin.test.assertEquals

/** The North Star `studio` primitives and nav chrome render with the bundled fonts and expose their semantics. */
@OptIn(ExperimentalTestApi::class)
class StudioPrimitivesUiTest {
    @Test
    fun `every typography style loads its bundled font and renders`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                CounterproofTheme {
                    Column {
                        Text("Is the graph a tree?", style = CounterproofTypography.displayHero)
                        Text("titleDesktop", style = CounterproofTypography.titleDesktop)
                        Text("titlePhone", style = CounterproofTypography.titlePhone)
                        Text("titleCard", style = CounterproofTypography.titleCard)
                        Text("bodySpecDesktop", style = CounterproofTypography.bodySpecDesktop)
                        Text("bodySpecPhone", style = CounterproofTypography.bodySpecPhone)
                        Text("uiLabel", style = CounterproofTypography.uiLabel)
                        Text("uiBody", style = CounterproofTypography.uiBody)
                        Text("uiCaption", style = CounterproofTypography.uiCaption)
                        Text("MICRO", style = CounterproofTypography.microOverline)
                        Text("g.m == g.n - 1", style = CounterproofTypography.codeBodyDesktop)
                        Text("a != b && x >= 0", style = CounterproofTypography.codeBodyPhone)
                        Text("false", style = CounterproofTypography.codeInline)
                    }
                }
            }
        }
        onNodeWithText("Is the graph a tree?").assertIsDisplayed()
        onNodeWithText("a != b && x >= 0").assertIsDisplayed()
    }

    @Test
    fun `closeness bar reports its target fraction and state`() = runComposeUiTest {
        var fraction by mutableStateOf(0.62f)
        setContent {
            AppTheme(isDarkMode = true) { ClosenessBar(fraction = fraction, contentDescription = "Closeness", stateDescription = "62% close") }
        }
        val bar = onNodeWithContentDescription("Closeness")
        bar.assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.62f, 0f..1f)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "62% close"))
        fraction = 1.4f
        waitForIdle()
        bar.assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(1f, 0f..1f)))
    }

    @Test
    fun `pills, buttons, spec and code cards render and react`() = runComposeUiTest {
        var clicks = 0
        var filter by mutableStateOf(false)
        val picked = mutableListOf<Int>()
        setContent {
            AppTheme(isDarkMode = true) {
                Column {
                    PrimaryPillButton(text = "Run", onClick = { clicks++ }, shortcut = "⌘↵")
                    FilterPill(text = "Compare", selected = filter, onClick = { filter = !filter })
                    OutputPill(side = OutputSide.Buggy, label = "Buggy:", value = "false")
                    SpecCard(text = "Return true if the graph is a tree.", compact = false)
                    SyntaxCodeCard(
                        contentDescription = "Buggy Code",
                        lines = listOf(CodeLineUi(11, "fun solve(g: Graph): Boolean {"), CodeLineUi(12, "return g.m == g.n - 1", CodeLineHighlight.Active, "1×")),
                    )
                    LineagePairStrip(
                        pairs = listOf(LineagePairUi("v1", "v2", separated = true), LineagePairUi("v2", "v3", separated = false, active = true)),
                        onSelect = { picked += it },
                    )
                }
            }
        }
        onNodeWithText("Run").performClick()
        assertEquals(1, clicks)
        onNodeWithText("Compare").assertIsNotSelected().performClick().assertIsSelected()
        onNodeWithContentDescription("Buggy: false").assertIsDisplayed()
        onNodeWithText("SPEC").assertIsDisplayed()
        onNodeWithContentDescription("Buggy Code").assertIsDisplayed()
        onNodeWithText("return g.m == g.n - 1").assertIsDisplayed()
        onNodeWithText("v2→v3").performClick()
        assertEquals(listOf(1), picked)
    }

    @Test
    fun `phone chrome shows four tabs, the settings action, and hides the bar on request`() = runComposeUiTest {
        var hide by mutableStateOf(false)
        val selected = mutableListOf<Int>()
        var settings = 0
        setContent {
            AppTheme(isDarkMode = true) {
                AdaptiveNavChrome(
                    windowClass = AppWindowClass.Compact,
                    items = TopLevelNavItems,
                    selectedIndex = 2,
                    onSelect = { selected += it },
                    onOpenSettings = { settings++ },
                    hideBottomBar = hide,
                    showPhoneSettingsAction = true,
                ) { Box(Modifier.fillMaxSize()) { PhoneSettingsAction() } }
            }
        }
        onNodeWithTag(NavChromeTags.BOTTOM_BAR).assertIsDisplayed()
        for (label in listOf("Solve", "Puzzles", "Progress", "AI Lab")) onNodeWithText(label).assertIsDisplayed()
        onNodeWithText("Progress").assertIsSelected()
        onNodeWithText("AI Lab").performClick()
        assertEquals(listOf(3), selected)
        onNodeWithTag(NavChromeTags.PHONE_SETTINGS).performClick()
        assertEquals(1, settings)
        hide = true
        waitForIdle()
        onNodeWithTag(NavChromeTags.BOTTOM_BAR).assertDoesNotExist()
    }

    @Test
    fun `desktop rail has four tabs and a pinned settings gear but no duplicate logo`() = runComposeUiTest {
        var settings = 0
        setContent {
            AppTheme(isDarkMode = true) {
                AdaptiveNavChrome(
                    windowClass = AppWindowClass.Expanded,
                    items = TopLevelNavItems,
                    selectedIndex = 0,
                    onSelect = {},
                    onOpenSettings = { settings++ },
                ) { Box(Modifier.fillMaxSize()) }
            }
        }
        onNodeWithTag(NavChromeTags.RAIL).assertIsDisplayed()
        // The Desktop title bar shows the logo; the rail does not repeat it.
        onNode(hasContentDescription("Counterproof")).assertDoesNotExist()
        onNodeWithText("Solve").assertIsSelected()
        onNodeWithTag(NavChromeTags.RAIL_SETTINGS).assertIsNotSelected().performClick()
        assertEquals(1, settings)
        onNodeWithTag(NavChromeTags.BOTTOM_BAR).assertDoesNotExist()
    }

    @Test
    fun `tablet rail keeps the logo it has no title bar for`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                AdaptiveNavChrome(
                    windowClass = AppWindowClass.Medium,
                    items = TopLevelNavItems,
                    selectedIndex = 0,
                    onSelect = {},
                    onOpenSettings = {},
                    showRailLogo = true,
                ) { Box(Modifier.fillMaxSize()) }
            }
        }
        onNode(hasContentDescription("Counterproof")).assertIsDisplayed()
    }
}
