package dev.counterproof.app.presentation.screens.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lab_adversary_description
import dev.counterproof.app.generated.resources.lab_adversary_title
import dev.counterproof.app.generated.resources.lab_agent_adversary
import dev.counterproof.app.generated.resources.lab_agent_detective
import dev.counterproof.app.generated.resources.lab_agent_foundry
import dev.counterproof.app.generated.resources.lab_agent_short_adversary
import dev.counterproof.app.generated.resources.lab_agent_short_detective
import dev.counterproof.app.generated.resources.lab_bundled_caption
import dev.counterproof.app.generated.resources.lab_bundled_empty
import dev.counterproof.app.generated.resources.lab_bundled_title
import dev.counterproof.app.generated.resources.lab_case_label
import dev.counterproof.app.generated.resources.lab_case_none
import dev.counterproof.app.generated.resources.lab_configure
import dev.counterproof.app.generated.resources.lab_deidentify_on
import dev.counterproof.app.generated.resources.lab_demo_body
import dev.counterproof.app.generated.resources.lab_demo_enable
import dev.counterproof.app.generated.resources.lab_demo_own_key
import dev.counterproof.app.generated.resources.lab_demo_title
import dev.counterproof.app.generated.resources.lab_foundry_description
import dev.counterproof.app.generated.resources.lab_foundry_title
import dev.counterproof.app.generated.resources.lab_loading
import dev.counterproof.app.generated.resources.lab_my_runs_empty
import dev.counterproof.app.generated.resources.lab_my_runs_title
import dev.counterproof.app.generated.resources.lab_open_foundry
import dev.counterproof.app.generated.resources.lab_outcome_budget
import dev.counterproof.app.generated.resources.lab_outcome_failed
import dev.counterproof.app.generated.resources.lab_outcome_report
import dev.counterproof.app.generated.resources.lab_outcome_variants
import dev.counterproof.app.generated.resources.lab_outcome_witness
import dev.counterproof.app.generated.resources.lab_provider_fallback_note
import dev.counterproof.app.generated.resources.lab_provider_not_ready
import dev.counterproof.app.generated.resources.lab_replay_only
import dev.counterproof.app.generated.resources.lab_replay_only_note
import dev.counterproof.app.generated.resources.lab_run_not_replayed
import dev.counterproof.app.generated.resources.lab_run_stale
import dev.counterproof.app.generated.resources.lab_run_tools
import dev.counterproof.app.generated.resources.lab_run_verified
import dev.counterproof.app.generated.resources.lab_start_adversary
import dev.counterproof.app.generated.resources.lab_strategy_cd
import dev.counterproof.app.generated.resources.lab_strategy_plan
import dev.counterproof.app.generated.resources.lab_strategy_probe
import dev.counterproof.app.generated.resources.lab_strategy_prove
import dev.counterproof.app.generated.resources.lab_strategy_run
import dev.counterproof.app.generated.resources.lab_strategy_shrink
import dev.counterproof.app.generated.resources.lab_tool_import
import dev.counterproof.app.generated.resources.lab_tool_telemetry
import dev.counterproof.app.generated.resources.title_screen_lab
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.PageGuideButton
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.dividerBottom
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.navigation.LocalPhoneSettingsAction
import dev.counterproof.app.presentation.navigation.PhoneSettingsAction
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Lab's controls. */
object LabTags {
    const val CASE_SELECTOR = "lab_case_selector"
    const val START_ADVERSARY = "lab_start_adversary"
    const val FOUNDRY = "lab_foundry"

    /** The no-provider card's one-tap switch to the contest demo server, and its `Use Own Key` (opens Settings). */
    const val ENABLE_DEMO = "lab_enable_demo"
    const val USE_OWN_KEY = "lab_use_own_key"

    /** The provider pill when no provider is ready: tapping it opens Settings (the Lab has no Settings button). */
    const val OPEN_SETTINGS = "lab_open_settings"

    /** Kept for callers; the Lab no longer shows a Settings tool (Settings lives in the rail and the phone gear). */
    const val TOOL_SETTINGS = "lab_tool_settings"
    const val TOOL_TELEMETRY = "lab_tool_telemetry"
    const val TOOL_IMPORT = "lab_tool_import"

    fun case(caseId: String): String = "lab_case_$caseId"

    fun run(runId: String): String = "lab_run_$runId"
}

/**
 * The AI Lab tab. [onOpenRun] and [onStartAdversary] push the agent run screen; [onOpenSettings] pushes Settings (from
 * the provider pill when no provider is ready), [onOpenFoundry] the Puzzle Creator, [onOpenTelemetry] Diagnostics &
 * Telemetry and [onOpenImport] (desktop only) Import & Thesis Export. Messages answer with a snackbar.
 */
@Composable
fun LabScreen(
    viewModel: LabViewModel,
    onOpenRun: (runId: String) -> Unit,
    onStartAdversary: (caseId: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFoundry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTelemetry: () -> Unit = {},
    onOpenImport: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val openTelemetry by rememberUpdatedState(onOpenTelemetry)
    val openImport by rememberUpdatedState(onOpenImport)
    val openFoundry by rememberUpdatedState(onOpenFoundry)
    val openRun by rememberUpdatedState(onOpenRun)
    val startAdversary by rememberUpdatedState(onStartAdversary)
    val openSettings by rememberUpdatedState(onOpenSettings)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is LabEffect.OpenRun -> openRun(effect.runId)
                is LabEffect.StartAdversary -> startAdversary(effect.caseId)
                LabEffect.OpenSettings -> openSettings()
                LabEffect.OpenFoundry -> openFoundry()
                LabEffect.OpenTelemetry -> openTelemetry()
                LabEffect.OpenImport -> openImport()
                is LabEffect.Message -> AppGlobalUiState.showUiMessage(UiMessage.Message(effect.text))
            }
        }
    }
    LabScreen(
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Pure overload for `@Preview` and headless UI tests: the AI Lab as a centred studio launchpad (max 960 dp off
 * Compact). A 56 dp header (`AI Lab` · provider status pill · `Code redacted`), the Bug Hunter AI and Puzzle Creator
 * cards side by side (stacked on Compact), the Bundled runs and My runs shelves, and a quiet footer of tools. There is
 * no Settings button here: Settings lives in the Desktop rail footer and the phone's top-right gear.
 */
@Composable
fun LabScreen(
    uiState: LabUiState,
    onUiEvent: (LabUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val compact = windowClass == AppWindowClass.Compact
    // Top-level tab: the screen owns the status-bar inset (the chrome only consumes the navigation bar on Compact).
    Column(modifier.fillMaxSize().background(CounterproofColors.bgCanvas).windowInsetsPadding(WindowInsets.safeDrawing)) {
        LabHeader(uiState, compact, onUiEvent)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .then(if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 960.dp).fillMaxWidth())
                    .padding(horizontal = if (compact) 16.dp else 28.dp, vertical = if (compact) 16.dp else 28.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 20.dp else 28.dp),
            ) {
                if (compact) ProviderStatus(uiState, onUiEvent)
                if (!uiState.loading && uiState.provider.kind == AiProviderKind.NONE) DemoOfferCard(onUiEvent)
                // A provider is chosen but cannot run (no key yet, Ollama off Desktop): say what still works.
                if (!uiState.loading && uiState.provider.kind != AiProviderKind.NONE && !uiState.provider.configured) {
                    Text(stringResource(Res.string.lab_provider_fallback_note), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
                }
                if (compact) {
                    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.LabAgents), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        BugHunterCard(uiState, onUiEvent, Modifier.fillMaxWidth())
                        PuzzleCreatorCard(onUiEvent, Modifier.fillMaxWidth())
                    }
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).tourAnchor(TourAnchorId.LabAgents), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        BugHunterCard(uiState, onUiEvent, Modifier.weight(1f).fillMaxHeight())
                        PuzzleCreatorCard(onUiEvent, Modifier.weight(1f).fillMaxHeight())
                    }
                }
                RunsShelf(
                    title = stringResource(Res.string.lab_bundled_title),
                    runs = uiState.bundledRuns,
                    empty = stringResource(if (uiState.loading) Res.string.lab_loading else Res.string.lab_bundled_empty),
                    onUiEvent = onUiEvent,
                    caption = stringResource(Res.string.lab_bundled_caption),
                    modifier = Modifier.tourAnchor(TourAnchorId.LabReplays),
                )
                RunsShelf(
                    title = stringResource(Res.string.lab_my_runs_title),
                    runs = uiState.myRuns,
                    empty = stringResource(if (uiState.loading) Res.string.lab_loading else Res.string.lab_my_runs_empty),
                    onUiEvent = onUiEvent,
                )
                ToolsFooter(uiState, onUiEvent)
            }
        }
    }
}

@Composable
private fun LabHeader(state: LabUiState, compact: Boolean, onUiEvent: (LabUiEvent) -> Unit) {
    val phoneSettings = compact && LocalPhoneSettingsAction.current != null
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .dividerBottom()
            // On phone the chrome's ⚙ closes the row (a 44 dp touch target whose icon lines up with the 16 dp margin).
            .padding(
                start = if (compact) 16.dp else 28.dp,
                end = if (phoneSettings) {
                    4.dp
                } else if (compact) {
                    16.dp
                } else {
                    28.dp
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(Res.string.title_screen_lab),
            style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop.copy(fontSize = 28.sp, lineHeight = 32.sp),
            color = CounterproofColors.textPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (!compact) ProviderStatus(state, onUiEvent)
        PageGuideButton(GuidePage.AiLab)
        if (phoneSettings) PhoneSettingsAction()
    }
}

/**
 * The quiet provider status: a `bgSurface` pill with a mint dot and `Google · gemini-3.8-flash`, or a muted
 * `Offline Replay Only · Configure ›` on a lifted `bgElevated` pill that opens Settings (unmistakably a button), plus a
 * `Code redacted` pill whenever a configured provider receives de-identified code.
 */
@Composable
private fun ProviderStatus(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    val provider = state.provider
    val summary = if (provider.configured) "${provider.providerLabel} · ${provider.modelLabel}" else stringResource(Res.string.lab_replay_only)
    Row(Modifier.tourAnchor(TourAnchorId.LabProvider), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .heightIn(min = 36.dp)
                .clip(CircleShape)
                .background(if (provider.configured) CounterproofColors.bgSurface else CounterproofColors.bgElevated)
                .then(
                    if (provider.configured) {
                        Modifier
                    } else {
                        Modifier.clickable(role = Role.Button) { onUiEvent(LabUiEvent.OpenSettings) }.testTag(LabTags.OPEN_SETTINGS)
                    },
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = "AI provider"
                    stateDescription = summary
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusDot(if (provider.configured) ModeAccents.Mint else ModeAccents.Amber)
            Text(
                summary,
                style = CounterproofTypography.uiBody,
                color = if (provider.configured) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // A long model id ellipsizes here instead of pushing `Code redacted` off a 1024 dp window.
                modifier = Modifier.widthIn(max = PROVIDER_SUMMARY_MAX),
            )
            if (!provider.configured) {
                Text("·", style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
                Text(stringResource(Res.string.lab_configure), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
            }
        }
        if (provider.configured && provider.deidentify) MetaPill(stringResource(Res.string.lab_deidentify_on))
    }
    if (!provider.configured && provider.kind != AiProviderKind.NONE) {
        Text(stringResource(Res.string.lab_provider_not_ready, provider.providerLabel), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }
}

/** The widest the provider summary (`Anthropic · claude-sonnet-5-5`) grows before it ellipsizes. */
private val PROVIDER_SUMMARY_MAX = 280.dp

/**
 * Shown only while no provider is chosen: a compact tonal card offering the contest demo server in one tap, or the
 * user's own key (Settings). Bundled runs below stay one tap away and replay offline either way.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DemoOfferCard(onUiEvent: (LabUiEvent) -> Unit) {
    val title = stringResource(Res.string.lab_demo_title)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .semantics { contentDescription = title }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        Text(stringResource(Res.string.lab_demo_body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryPillButton(
                text = stringResource(Res.string.lab_demo_enable),
                onClick = { onUiEvent(LabUiEvent.EnableDemo) },
                modifier = Modifier.testTag(LabTags.ENABLE_DEMO),
                height = 40.dp,
            )
            TonalPillButton(
                stringResource(Res.string.lab_demo_own_key),
                { onUiEvent(LabUiEvent.OpenSettings) },
                Modifier.testTag(LabTags.USE_OWN_KEY),
                height = 40.dp,
            )
        }
    }
}

/**
 * A launch card on `bgSurface` with a 1 dp [accent]-tinted hairline ([borderAlpha]) and a 3 dp [accent] bar inset
 * from its left edge, so each agent reads in its own mode colour.
 */
@Composable
private fun LaunchCard(modifier: Modifier, accent: Color, borderAlpha: Float, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(CounterproofColors.bgSurface)
            .border(1.dp, accent.copy(alpha = borderAlpha), shape)
            .insetAccentBar(accent)
            .padding(start = 28.dp, top = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(text, style = CounterproofTypography.uiLabel.copy(fontSize = 16.sp, lineHeight = 22.sp), color = CounterproofColors.textPrimary)
}

@Composable
private fun BugHunterCard(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val selected = state.selectedCase
    LaunchCard(modifier, accent = ModeAccents.Violet, borderAlpha = ModeAccents.BORDER_ALPHA) {
        StrategySchematic()
        CardTitle(stringResource(Res.string.lab_adversary_title))
        Text(stringResource(Res.string.lab_adversary_description), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        Box {
            val label = stringResource(Res.string.lab_case_label)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CounterproofColors.bgElevated)
                    .clickable(enabled = state.cases.isNotEmpty(), role = Role.DropdownList) { expanded = true }
                    .testTag(LabTags.CASE_SELECTOR)
                    .semantics { stateDescription = selected?.title ?: "none" }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (selected != null) "$label: ${selected.title}" else stringResource(Res.string.lab_case_none),
                    style = CounterproofTypography.uiBody,
                    color = CounterproofColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("▾", style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                shape = RoundedCornerShape(12.dp),
                containerColor = CounterproofColors.bgElevated,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                state.cases.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                option.title,
                                style = CounterproofTypography.uiBody,
                                color = if (option.id == state.selectedCaseId) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = {
                            expanded = false
                            onUiEvent(LabUiEvent.CaseSelected(option.id))
                        },
                        modifier = Modifier.testTag(LabTags.case(option.id)),
                    )
                }
            }
        }
        if (!state.provider.configured) {
            Text(stringResource(Res.string.lab_replay_only_note), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        }
        state.message?.let {
            Text(
                it,
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textSecondary,
                modifier = Modifier.semantics {
                    contentDescription = "Lab message"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        Spacer(Modifier.weight(1f))
        PrimaryPillButton(
            text = stringResource(Res.string.lab_start_adversary),
            onClick = { selected?.let { onUiEvent(LabUiEvent.StartAdversary(it.id)) } },
            enabled = state.canStartAdversary,
            modifier = Modifier.fillMaxWidth().testTag(LabTags.START_ADVERSARY),
        )
    }
}

@Composable
private fun PuzzleCreatorCard(onUiEvent: (LabUiEvent) -> Unit, modifier: Modifier) {
    LaunchCard(modifier, accent = ModeAccents.Sky, borderAlpha = 0.22f) {
        CardTitle(stringResource(Res.string.lab_foundry_title))
        Text(stringResource(Res.string.lab_foundry_description), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        Spacer(Modifier.weight(1f))
        TonalPillButton(
            text = stringResource(Res.string.lab_open_foundry),
            onClick = { onUiEvent(LabUiEvent.OpenFoundry) },
            modifier = Modifier.fillMaxWidth().testTag(LabTags.FOUNDRY),
        )
    }
}

/** The 3 dp rounded accent bar, inset 12 dp from the left edge and 20 dp from top and bottom (the [AccentCard] look). */
private fun Modifier.insetAccentBar(accent: Color): Modifier = drawWithCache {
    val width = CounterproofTokens.SpecAccentWidth.toPx()
    val inset = CounterproofTokens.SpecAccentInset.toPx()
    val vertical = 20.dp.toPx()
    val topLeft = Offset(inset, vertical)
    val barSize = Size(width, (size.height - vertical * 2f).coerceAtLeast(0f))
    val corner = CornerRadius(width / 2f)
    onDrawBehind { drawRoundRect(accent, topLeft = topLeft, size = barSize, cornerRadius = corner) }
}

/**
 * A slim Koog strategy schematic: five labelled capsule nodes (`Plan → Probe → Run → Shrink → Prove`) joined by arrows,
 * so it reads as a strategy graph. The entry node is a solid violet tint, the middle nodes violet outlines, and the
 * proving node mint. Geometry and the measured labels are built once in `drawWithCache`; the draw lambda allocates
 * nothing.
 */
@Composable
private fun StrategySchematic() {
    val description = stringResource(Res.string.lab_strategy_cd)
    val labels = listOf(
        stringResource(Res.string.lab_strategy_plan),
        stringResource(Res.string.lab_strategy_probe),
        stringResource(Res.string.lab_strategy_run),
        stringResource(Res.string.lab_strategy_shrink),
        stringResource(Res.string.lab_strategy_prove),
    )
    val measurer = rememberTextMeasurer()
    val labelStyle = CounterproofTypography.uiCaption.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
    val labelInk = CounterproofColors.textPrimary
    Box(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .semantics { contentDescription = description }
            .drawWithCache {
                val nodes = labels.size
                val gap = 14.dp.toPx()
                val nodeH = 24.dp.toPx()
                val nodeW = ((size.width - gap * (nodes - 1)) / nodes).coerceAtLeast(1f)
                val top = (size.height - nodeH) / 2f
                val corner = CornerRadius(nodeH / 2f)
                val nodeSize = Size(nodeW, nodeH)
                val outline = Stroke(width = 1.dp.toPx())
                val arrowStroke = 1.25.dp.toPx()
                val head = 3.5.dp.toPx()
                val cy = size.height / 2f
                val violetFill = ModeAccents.Violet.copy(alpha = 0.30f)
                val violetSoft = ModeAccents.Violet.copy(alpha = 0.10f)
                val violetLine = ModeAccents.Violet.copy(alpha = 0.55f)
                val mintFill = ModeAccents.Mint.copy(alpha = 0.18f)
                val arrowInk = ModeAccents.Violet.copy(alpha = 0.45f)
                val origins = Array(nodes) { Offset(it * (nodeW + gap), top) }
                val arrows = Path().apply {
                    for (i in 0 until nodes - 1) {
                        val start = origins[i].x + nodeW + 3.dp.toPx()
                        val end = origins[i + 1].x - 3.dp.toPx()
                        moveTo(start, cy)
                        lineTo(end, cy)
                        moveTo(end - head, cy - head)
                        lineTo(end, cy)
                        lineTo(end - head, cy + head)
                    }
                }
                val arrowStyle = Stroke(width = arrowStroke)
                val texts = Array(nodes) { measurer.measure(labels[it], labelStyle, softWrap = false, maxLines = 1) }
                val textOrigins = Array(nodes) { i ->
                    Offset(origins[i].x + (nodeW - texts[i].size.width) / 2f, cy - texts[i].size.height / 2f)
                }
                onDrawBehind {
                    drawPath(arrows, arrowInk, style = arrowStyle)
                    for (i in 0 until nodes) {
                        val origin = origins[i]
                        when (i) {
                            0 -> drawRoundRect(violetFill, topLeft = origin, size = nodeSize, cornerRadius = corner)

                            nodes - 1 -> {
                                drawRoundRect(mintFill, topLeft = origin, size = nodeSize, cornerRadius = corner)
                                drawRoundRect(ModeAccents.Mint, topLeft = origin, size = nodeSize, cornerRadius = corner, style = outline)
                            }

                            else -> {
                                drawRoundRect(violetSoft, topLeft = origin, size = nodeSize, cornerRadius = corner)
                                drawRoundRect(violetLine, topLeft = origin, size = nodeSize, cornerRadius = corner, style = outline)
                            }
                        }
                        drawText(texts[i], color = labelInk, topLeft = textOrigins[i])
                    }
                }
            },
    )
}

@Composable
private fun RunsShelf(title: String, runs: List<LabRunUi>, empty: String, onUiEvent: (LabUiEvent) -> Unit, caption: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Overline(title)
        caption?.let { Text(it, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted) }
        if (runs.isEmpty()) {
            Text(empty, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        } else {
            runs.forEach { run -> RunRow(run) { onUiEvent(LabUiEvent.OpenRun(run.id)) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsFooter(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TonalPillButton(
            stringResource(Res.string.lab_tool_telemetry),
            { onUiEvent(LabUiEvent.OpenTelemetry) },
            Modifier.testTag(LabTags.TOOL_TELEMETRY),
            height = 40.dp,
        )
        if (state.isDesktop) {
            TonalPillButton(
                stringResource(Res.string.lab_tool_import),
                { onUiEvent(LabUiEvent.OpenImport) },
                Modifier.testTag(LabTags.TOOL_IMPORT),
                height = 40.dp,
            )
        }
    }
}

@Composable
private fun RunRow(run: LabRunUi, onClick: () -> Unit) {
    val agent = agentLabel(run.agentKind)
    val outcome = outcomeLabel(run.outcome)
    val status = when (run.replayVerified) {
        true -> stringResource(Res.string.lab_run_verified)
        false -> stringResource(Res.string.lab_run_stale)
        null -> stringResource(Res.string.lab_run_not_replayed)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgSurface)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(LabTags.run(run.id))
            .semantics(mergeDescendants = true) {
                contentDescription = "Agent run ${run.caseTitle}"
                stateDescription = "$agent · $outcome · $status"
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(run.caseTitle, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetaPill(agentShortLabel(run.agentKind), height = 22.dp)
                Text(
                    "${run.model.ifEmpty { run.provider }} · ${stringResource(Res.string.lab_run_tools, run.toolCalls)}",
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val accent = outcomeAccent(run.outcome)
        MetaPill(outcome, fill = accent.copy(alpha = 0.14f), ink = accent, height = 22.dp)
        if (run.replayVerified == true) {
            Text("✓ $status", style = CounterproofTypography.uiLabel.copy(fontSize = 12.sp), color = CounterproofColors.solved, maxLines = 1)
        }
    }
}

/** A borderless tinted pill (shared with the agent run screen): [color] ink on a 14% tint of it. */
@Composable
internal fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    MetaPill(text, modifier, fill = color.copy(alpha = 0.14f), ink = color)
}

@Composable
internal fun agentLabel(kind: AgentKind): String = stringResource(
    when (kind) {
        AgentKind.ADVERSARY -> Res.string.lab_agent_adversary
        AgentKind.DETECTIVE -> Res.string.lab_agent_detective
        AgentKind.FOUNDRY -> Res.string.lab_agent_foundry
    },
)

/** The compact badge name: `Bug Hunter`, `Explainer`, `Puzzle Creator`. */
@Composable
internal fun agentShortLabel(kind: AgentKind): String = stringResource(
    when (kind) {
        AgentKind.ADVERSARY -> Res.string.lab_agent_short_adversary
        AgentKind.DETECTIVE -> Res.string.lab_agent_short_detective
        AgentKind.FOUNDRY -> Res.string.lab_agent_foundry
    },
)

@Composable
internal fun outcomeLabel(outcome: AgentOutcome): String = stringResource(
    when (outcome) {
        AgentOutcome.WITNESS -> Res.string.lab_outcome_witness
        AgentOutcome.REPORT -> Res.string.lab_outcome_report
        AgentOutcome.VARIANTS -> Res.string.lab_outcome_variants
        AgentOutcome.FAILED -> Res.string.lab_outcome_failed
        AgentOutcome.BUDGET -> Res.string.lab_outcome_budget
    },
)

/**
 * The outcome badge's accent: emerald `Bug Found`, coral `Failed`, sky `Report`, violet `Generated`, amber
 * `Budget spent`.
 */
internal fun outcomeAccent(outcome: AgentOutcome): Color = when (outcome) {
    AgentOutcome.WITNESS -> ModeAccents.Mint
    AgentOutcome.FAILED -> ModeAccents.Coral
    AgentOutcome.REPORT -> ModeAccents.Sky
    AgentOutcome.VARIANTS -> ModeAccents.Violet
    AgentOutcome.BUDGET -> ModeAccents.Amber
}

@Preview
@Composable
private fun LabScreenCompactPreview() {
    CounterproofPreviewTheme {
        CompositionLocalProvider(LocalPhoneSettingsAction provides {}) {
            LabScreen(uiState = LabPreviewData.replayOnly, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun LabScreenExpandedPreview() {
    CounterproofPreviewTheme {
        LabScreen(uiState = LabPreviewData.desktopCloud, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
