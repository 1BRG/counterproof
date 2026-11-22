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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lab_adversary_description
import dev.counterproof.app.generated.resources.lab_adversary_title
import dev.counterproof.app.generated.resources.lab_agent_adversary
import dev.counterproof.app.generated.resources.lab_agent_detective
import dev.counterproof.app.generated.resources.lab_agent_foundry
import dev.counterproof.app.generated.resources.lab_agents_title
import dev.counterproof.app.generated.resources.lab_bundled_empty
import dev.counterproof.app.generated.resources.lab_bundled_title
import dev.counterproof.app.generated.resources.lab_case_label
import dev.counterproof.app.generated.resources.lab_case_none
import dev.counterproof.app.generated.resources.lab_deidentify_off
import dev.counterproof.app.generated.resources.lab_deidentify_on
import dev.counterproof.app.generated.resources.lab_loading
import dev.counterproof.app.generated.resources.lab_my_runs_empty
import dev.counterproof.app.generated.resources.lab_my_runs_title
import dev.counterproof.app.generated.resources.lab_open_foundry
import dev.counterproof.app.generated.resources.lab_open_settings
import dev.counterproof.app.generated.resources.lab_outcome_budget
import dev.counterproof.app.generated.resources.lab_outcome_failed
import dev.counterproof.app.generated.resources.lab_outcome_report
import dev.counterproof.app.generated.resources.lab_outcome_variants
import dev.counterproof.app.generated.resources.lab_outcome_witness
import dev.counterproof.app.generated.resources.lab_provider_not_ready
import dev.counterproof.app.generated.resources.lab_provider_title
import dev.counterproof.app.generated.resources.lab_replay_only
import dev.counterproof.app.generated.resources.lab_replay_only_note
import dev.counterproof.app.generated.resources.lab_run_not_replayed
import dev.counterproof.app.generated.resources.lab_run_stale
import dev.counterproof.app.generated.resources.lab_run_tools
import dev.counterproof.app.generated.resources.lab_run_verified
import dev.counterproof.app.generated.resources.lab_start_adversary
import dev.counterproof.app.generated.resources.lab_tool_import
import dev.counterproof.app.generated.resources.lab_tool_telemetry
import dev.counterproof.app.generated.resources.lab_tools_title
import dev.counterproof.app.generated.resources.title_screen_lab
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Lab's controls. */
object LabTags {
    const val CASE_SELECTOR = "lab_case_selector"
    const val START_ADVERSARY = "lab_start_adversary"
    const val FOUNDRY = "lab_foundry"
    const val OPEN_SETTINGS = "lab_open_settings"
    const val TOOL_SETTINGS = "lab_tool_settings"
    const val TOOL_TELEMETRY = "lab_tool_telemetry"
    const val TOOL_IMPORT = "lab_tool_import"

    fun case(caseId: String): String = "lab_case_$caseId"

    fun run(runId: String): String = "lab_run_$runId"
}

/**
 * The Lab tab. [onOpenRun] and [onStartAdversary] push the agent run screen; [onOpenSettings] pushes Settings and
 * [onOpenFoundry] the Foundry, [onOpenTelemetry] the Telemetry screen and [onOpenImport] (desktop only) Import & Thesis
 * Export. Messages answer with a snackbar.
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
 * Pure overload for `@Preview` and headless UI tests. Compact is one scrolling column; Medium and Expanded put the
 * provider, the Adversary launcher and the tools on the left and the bundled and own runs on the right. Desktop-only
 * tools (Import and Thesis Export) appear only when [LabUiState.isDesktop].
 */
@Composable
fun LabScreen(
    uiState: LabUiState,
    onUiEvent: (LabUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(modifier = modifier, title = stringResource(Res.string.title_screen_lab)) {
        val spacing = Arrangement.spacedBy(12.dp)
        when (windowClass) {
            AppWindowClass.Compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = spacing,
            ) {
                ControlsColumn(uiState, onUiEvent)
                RunsColumn(uiState, onUiEvent)
            }

            AppWindowClass.Medium, AppWindowClass.Expanded -> Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = spacing) {
                    ControlsColumn(uiState, onUiEvent)
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = spacing) {
                    RunsColumn(uiState, onUiEvent)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ControlsColumn(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    ProviderCard(state, onUiEvent)
    AdversaryCard(state, onUiEvent)
    ToolsShelf(state, onUiEvent)
}

@Composable
private fun ColumnScope.RunsColumn(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    SectionTitle(stringResource(Res.string.lab_bundled_title))
    if (state.bundledRuns.isEmpty()) {
        EmptyNote(stringResource(if (state.loading) Res.string.lab_loading else Res.string.lab_bundled_empty))
    } else {
        state.bundledRuns.forEach { run -> RunCard(run) { onUiEvent(LabUiEvent.OpenRun(run.id)) } }
    }
    SectionTitle(stringResource(Res.string.lab_my_runs_title))
    if (state.myRuns.isEmpty()) {
        EmptyNote(stringResource(if (state.loading) Res.string.lab_loading else Res.string.lab_my_runs_empty))
    } else {
        state.myRuns.forEach { run -> RunCard(run) { onUiEvent(LabUiEvent.OpenRun(run.id)) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderCard(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    val provider = state.provider
    val summary = if (provider.configured) {
        "${provider.providerLabel} · ${provider.modelLabel}"
    } else {
        stringResource(Res.string.lab_replay_only)
    }
    val privacy = stringResource(if (provider.deidentify) Res.string.lab_deidentify_on else Res.string.lab_deidentify_off)
    Column(
        cardModifier().semantics(mergeDescendants = true) {
            contentDescription = "AI provider"
            stateDescription = summary
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MonoText(stringResource(Res.string.lab_provider_title).uppercase(), style = MonoType.caption, maxLines = 1)
        Text(summary, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!provider.configured && provider.kind != AiProviderKind.NONE) {
            MonoText(stringResource(Res.string.lab_provider_not_ready, provider.providerLabel), style = MonoType.caption)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (provider.configured && provider.kind.isCloud) Pill(privacy, BenchTokens.Contract)
            OutlinedButton(
                onClick = { onUiEvent(LabUiEvent.OpenSettings) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(LabTags.OPEN_SETTINGS),
            ) {
                Text(stringResource(Res.string.lab_open_settings), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdversaryCard(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = state.selectedCase
    Column(cardModifier(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MonoText(stringResource(Res.string.lab_agents_title).uppercase(), style = MonoType.caption, maxLines = 1)
        Text(stringResource(Res.string.lab_adversary_title), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.lab_adversary_description), style = MonoType.caption)

        Box {
            OutlinedButton(
                onClick = { if (state.cases.isNotEmpty()) expanded = true },
                enabled = state.cases.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BenchTokens.MinTouch)
                    .testTag(LabTags.CASE_SELECTOR)
                    .semantics { stateDescription = selected?.title ?: "none" },
            ) {
                val label = stringResource(Res.string.lab_case_label)
                Text(
                    if (selected != null) "$label: ${selected.title}" else stringResource(Res.string.lab_case_none),
                    style = MonoType.value,
                    color = BenchTokens.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                state.cases.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                "${option.title} · ${option.claim.name.lowercase()}",
                                style = MonoType.value,
                                color = if (option.id == state.selectedCaseId) BenchTokens.TextPrimary else BenchTokens.TextMuted,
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

        if (!state.provider.configured) MonoText(stringResource(Res.string.lab_replay_only_note), style = MonoType.caption)
        state.message?.let {
            MonoText(
                it,
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                modifier = Modifier.semantics {
                    contentDescription = "Lab message"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { selected?.let { onUiEvent(LabUiEvent.StartAdversary(it.id)) } },
                enabled = state.canStartAdversary,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(LabTags.START_ADVERSARY),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(Res.string.lab_start_adversary), style = MonoType.value, color = BenchTokens.Surface)
            }
            OutlinedButton(
                onClick = { onUiEvent(LabUiEvent.OpenFoundry) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(LabTags.FOUNDRY),
            ) {
                Text(stringResource(Res.string.lab_open_foundry), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsShelf(state: LabUiState, onUiEvent: (LabUiEvent) -> Unit) {
    SectionTitle(stringResource(Res.string.lab_tools_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ToolButton(stringResource(Res.string.lab_open_settings), LabTags.TOOL_SETTINGS) { onUiEvent(LabUiEvent.OpenSettings) }
        ToolButton(stringResource(Res.string.lab_tool_telemetry), LabTags.TOOL_TELEMETRY) { onUiEvent(LabUiEvent.OpenTelemetry) }
        if (state.isDesktop) {
            ToolButton(stringResource(Res.string.lab_tool_import), LabTags.TOOL_IMPORT) { onUiEvent(LabUiEvent.OpenImport) }
        }
    }
}

@Composable
private fun ToolButton(text: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(tag)) {
        Text(text, style = MonoType.value, color = BenchTokens.TextPrimary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunCard(run: LabRunUi, onClick: () -> Unit) {
    val agent = agentLabel(run.agentKind)
    val outcome = outcomeLabel(run.outcome)
    val (status, statusColor) = when (run.replayVerified) {
        true -> stringResource(Res.string.lab_run_verified) to LaneColors.of(2)
        false -> stringResource(Res.string.lab_run_stale) to LaneColors.of(1)
        null -> stringResource(Res.string.lab_run_not_replayed) to BenchTokens.TextMuted
    }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = BenchTokens.MinTouch)
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(LabTags.run(run.id))
            .semantics(mergeDescendants = true) {
                contentDescription = "Agent run ${run.caseTitle}"
                stateDescription = "$agent · $outcome · $status"
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(agent, LaneColors.of(0))
            Text(run.caseTitle, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MonoText(
            "${run.model.ifEmpty { run.provider }} · $outcome · ${stringResource(Res.string.lab_run_tools, run.toolCalls)}",
            style = MonoType.caption,
            maxLines = 1,
        )
        Pill(status, statusColor)
    }
}

@Composable
internal fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    MonoText(
        text,
        modifier = modifier
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        style = MonoType.caption.copy(color = color),
        maxLines = 1,
    )
}

@Composable
internal fun agentLabel(kind: AgentKind): String = stringResource(
    when (kind) {
        AgentKind.ADVERSARY -> Res.string.lab_agent_adversary
        AgentKind.DETECTIVE -> Res.string.lab_agent_detective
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

private fun cardModifier(): Modifier = Modifier
    .fillMaxWidth()
    .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
    .padding(12.dp)

@Composable
private fun SectionTitle(text: String) {
    MonoText(text.uppercase(), modifier = Modifier.padding(top = 4.dp), style = MonoType.caption, maxLines = 1)
}

@Composable
private fun EmptyNote(text: String) {
    MonoText(text, modifier = Modifier.padding(vertical = 2.dp), style = MonoType.caption)
}

@Preview
@Composable
private fun LabScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        LabScreen(uiState = LabPreviewData.replayOnly, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun LabScreenExpandedPreview() {
    AppTheme(isDarkMode = true) {
        LabScreen(uiState = LabPreviewData.desktopCloud, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
