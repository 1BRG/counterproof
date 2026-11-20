package dev.counterproof.app.presentation.screens.foundry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.foundry_activity_title
import dev.counterproof.app.generated.resources.foundry_contract_label
import dev.counterproof.app.generated.resources.foundry_count_decrease
import dev.counterproof.app.generated.resources.foundry_count_increase
import dev.counterproof.app.generated.resources.foundry_count_label
import dev.counterproof.app.generated.resources.foundry_graph_title
import dev.counterproof.app.generated.resources.foundry_open_case
import dev.counterproof.app.generated.resources.foundry_param_add
import dev.counterproof.app.generated.resources.foundry_param_name
import dev.counterproof.app.generated.resources.foundry_param_remove
import dev.counterproof.app.generated.resources.foundry_params_title
import dev.counterproof.app.generated.resources.foundry_preset_custom
import dev.counterproof.app.generated.resources.foundry_preset_dedup
import dev.counterproof.app.generated.resources.foundry_preset_merge
import dev.counterproof.app.generated.resources.foundry_presets_title
import dev.counterproof.app.generated.resources.foundry_replay_only
import dev.counterproof.app.generated.resources.foundry_replay_only_note
import dev.counterproof.app.generated.resources.foundry_return_type
import dev.counterproof.app.generated.resources.foundry_save
import dev.counterproof.app.generated.resources.foundry_saving
import dev.counterproof.app.generated.resources.foundry_start
import dev.counterproof.app.generated.resources.foundry_statement_label
import dev.counterproof.app.generated.resources.foundry_status_done
import dev.counterproof.app.generated.resources.foundry_status_idle
import dev.counterproof.app.generated.resources.foundry_status_running
import dev.counterproof.app.generated.resources.foundry_stop
import dev.counterproof.app.generated.resources.foundry_title_label
import dev.counterproof.app.generated.resources.foundry_variants_empty
import dev.counterproof.app.generated.resources.foundry_variants_title
import dev.counterproof.app.generated.resources.foundry_view_run
import dev.counterproof.app.generated.resources.title_screen_foundry
import dev.counterproof.app.presentation.components.agent.FoundryVariantCard
import dev.counterproof.app.presentation.components.agent.StrategyGraphView
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Foundry's controls. */
object FoundryTags {
    const val TITLE = "foundry_title"
    const val STATEMENT = "foundry_statement"
    const val CONTRACT = "foundry_contract"
    const val ADD_PARAM = "foundry_add_param"
    const val COUNT_DOWN = "foundry_count_down"
    const val COUNT_UP = "foundry_count_up"
    const val START = "foundry_start"
    const val STOP = "foundry_stop"
    const val SAVE = "foundry_save"
    const val VIEW_RUN = "foundry_view_run"
    const val OPEN_CASE = "foundry_open_case"
    const val VARIANTS = "foundry_variants"

    fun preset(preset: FoundryPreset): String = "foundry_preset_${preset.name}"

    fun paramName(index: Int): String = "foundry_param_name_$index"

    fun paramKind(index: Int, kind: FoundryParamKind): String = "foundry_param_${index}_${kind.name}"

    fun removeParam(index: Int): String = "foundry_param_remove_$index"

    fun returnType(type: KiteType): String = "foundry_return_$type"
}

/**
 * The pushed Foundry route. [onOpenRulings] shows a saved case's Rulings, [onOpenAgentRun] the run's agent run screen;
 * messages surface as snackbars.
 */
@Composable
fun FoundryScreen(
    viewModel: FoundryViewModel,
    onBack: () -> Unit,
    onOpenRulings: (caseId: String) -> Unit,
    onOpenAgentRun: (runId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    val openRulings by rememberUpdatedState(onOpenRulings)
    val openRun by rememberUpdatedState(onOpenAgentRun)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is FoundryEffect.OpenRulings -> openRulings(effect.caseId)
                is FoundryEffect.OpenAgentRun -> openRun(effect.runId)
                is FoundryEffect.Message -> AppGlobalUiState.showUiMessage(UiMessage.Message(effect.text))
            }
        }
    }
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            AppGlobalUiState.showUiMessage(UiMessage.Message(it))
            viewModel.onUiEvent(FoundryUiEvent.MessageShown)
        }
    }
    FoundryScreen(
        uiState = uiState,
        onUiEvent = { event ->
            if (event == FoundryUiEvent.Back) back()
            viewModel.onUiEvent(event)
        },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Pure overload for `@Preview` and headless UI tests. Compact is one scrolling column; Medium and Expanded put the
 * specification (presets, title, statement, parameters, return type, contract, variant count, Start / Stop) on the left
 * and the run (strategy graph, status, generated variants, Save as Arbitrate case, View run, activity) on the right.
 */
@Composable
fun FoundryScreen(
    uiState: FoundryUiState,
    onUiEvent: (FoundryUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_foundry),
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(FoundryUiEvent.Back) },
    ) {
        val spacing = Arrangement.spacedBy(12.dp)
        when (windowClass) {
            AppWindowClass.Compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = spacing,
            ) {
                FormColumn(uiState, onUiEvent)
                RunColumn(uiState, onUiEvent)
            }

            AppWindowClass.Medium, AppWindowClass.Expanded -> Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = spacing) {
                    FormColumn(uiState, onUiEvent)
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = spacing) {
                    RunColumn(uiState, onUiEvent)
                }
            }
        }
    }
}

// region Form

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.FormColumn(state: FoundryUiState, onUiEvent: (FoundryUiEvent) -> Unit) {
    val editable = !state.running && !state.saving
    MonoText(
        if (state.canRunLive) state.providerLabel else stringResource(Res.string.foundry_replay_only),
        style = MonoType.value.copy(color = BenchTokens.TextPrimary),
        maxLines = 1,
    )
    if (!state.canRunLive) MonoText(stringResource(Res.string.foundry_replay_only_note), style = MonoType.caption)

    SectionTitle(stringResource(Res.string.foundry_presets_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FoundryPreset.entries.forEach { preset ->
            val label = stringResource(
                when (preset) {
                    FoundryPreset.MergeIntervals -> Res.string.foundry_preset_merge
                    FoundryPreset.DedupKeepOrder -> Res.string.foundry_preset_dedup
                    FoundryPreset.Custom -> Res.string.foundry_preset_custom
                },
            )
            Chip(label, selected = state.preset == preset, enabled = editable, tag = FoundryTags.preset(preset)) { onUiEvent(FoundryUiEvent.PresetSelected(preset)) }
        }
    }

    OutlinedTextField(
        value = state.title,
        onValueChange = { onUiEvent(FoundryUiEvent.TitleChanged(it)) },
        modifier = Modifier.fillMaxWidth().testTag(FoundryTags.TITLE).textEntry(),
        enabled = editable,
        label = { Text(stringResource(Res.string.foundry_title_label), style = MonoType.caption) },
        textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
        singleLine = true,
    )
    OutlinedTextField(
        value = state.statement,
        onValueChange = { onUiEvent(FoundryUiEvent.StatementChanged(it)) },
        modifier = Modifier.fillMaxWidth().testTag(FoundryTags.STATEMENT).textEntry(),
        enabled = editable,
        label = { Text(stringResource(Res.string.foundry_statement_label), style = MonoType.caption) },
        textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
        minLines = 3,
    )

    SectionTitle(stringResource(Res.string.foundry_params_title))
    state.params.forEachIndexed { index, param -> ParamRow(index, param, canRemove = state.params.size > 1, editable = editable, onUiEvent = onUiEvent) }
    OutlinedButton(
        onClick = { onUiEvent(FoundryUiEvent.AddParam) },
        enabled = editable && state.params.size < FoundryUiState.MAX_PARAMS,
        modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(FoundryTags.ADD_PARAM),
    ) {
        Text(stringResource(Res.string.foundry_param_add), style = MonoType.value, color = BenchTokens.TextPrimary)
    }

    SectionTitle(stringResource(Res.string.foundry_return_type))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FoundryUiState.RETURN_TYPES.forEach { type ->
            Chip(type.toString(), selected = state.returnType == type, enabled = editable, tag = FoundryTags.returnType(type)) { onUiEvent(FoundryUiEvent.ReturnTypeChanged(type)) }
        }
    }

    OutlinedTextField(
        value = state.contractSource,
        onValueChange = { onUiEvent(FoundryUiEvent.ContractChanged(it)) },
        modifier = Modifier.fillMaxWidth().testTag(FoundryTags.CONTRACT).textEntry().semantics { contentDescription = "Foundry contract" },
        enabled = editable,
        label = { Text(stringResource(Res.string.foundry_contract_label), style = MonoType.caption) },
        textStyle = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        isError = state.contractError != null,
        supportingText = state.contractError?.let { error -> { Text(error, style = MonoType.caption.copy(color = BenchTokens.Signal)) } },
        minLines = 4,
    )

    val countText = stringResource(Res.string.foundry_count_label, state.count)
    Row(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Variant count"
            stateDescription = countText
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("−", stringResource(Res.string.foundry_count_decrease), FoundryTags.COUNT_DOWN, state.canDecreaseCount) { onUiEvent(FoundryUiEvent.CountChanged(state.count - 1)) }
        MonoText(countText, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1)
        StepButton("+", stringResource(Res.string.foundry_count_increase), FoundryTags.COUNT_UP, state.canIncreaseCount) { onUiEvent(FoundryUiEvent.CountChanged(state.count + 1)) }
    }

    state.error?.let {
        MonoText(
            it,
            style = MonoType.caption.copy(color = BenchTokens.Signal),
            modifier = Modifier.semantics {
                contentDescription = "Foundry error"
                liveRegion = LiveRegionMode.Polite
            },
        )
    }

    if (state.running) {
        Button(
            onClick = { onUiEvent(FoundryUiEvent.Stop) },
            modifier = Modifier.fillMaxWidth().heightIn(min = BenchTokens.MinTouch).testTag(FoundryTags.STOP),
            colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
        ) {
            Text(stringResource(Res.string.foundry_stop), style = MonoType.value, color = BenchTokens.Surface)
        }
    } else {
        Button(
            onClick = { onUiEvent(FoundryUiEvent.Start) },
            enabled = state.canStart,
            modifier = Modifier.fillMaxWidth().heightIn(min = BenchTokens.MinTouch).testTag(FoundryTags.START),
            colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
        ) {
            Text(stringResource(Res.string.foundry_start, state.count), style = MonoType.value, color = BenchTokens.Surface)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParamRow(index: Int, param: FoundryParamUi, canRemove: Boolean, editable: Boolean, onUiEvent: (FoundryUiEvent) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, BenchTokens.Grid, shape)
            .semantics { contentDescription = "Parameter ${index + 1}" }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = param.name,
                onValueChange = { onUiEvent(FoundryUiEvent.ParamNameChanged(index, it)) },
                modifier = Modifier.weight(1f).testTag(FoundryTags.paramName(index)).textEntry(),
                enabled = editable,
                label = { Text(stringResource(Res.string.foundry_param_name), style = MonoType.caption) },
                textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
                singleLine = true,
            )
            OutlinedButton(
                onClick = { onUiEvent(FoundryUiEvent.RemoveParam(index)) },
                enabled = editable && canRemove,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(FoundryTags.removeParam(index)),
            ) {
                Text(stringResource(Res.string.foundry_param_remove), style = MonoType.caption, color = if (editable && canRemove) BenchTokens.TextPrimary else BenchTokens.TextMuted)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FoundryParamKind.entries.forEach { kind ->
                Chip(kind.label, selected = param.kind == kind, enabled = editable, tag = FoundryTags.paramKind(index, kind)) { onUiEvent(FoundryUiEvent.ParamKindChanged(index, kind)) }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, style = MonoType.caption) },
        modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(tag),
        colors = FilterChipDefaults.filterChipColors(
            labelColor = BenchTokens.TextMuted,
            selectedLabelColor = BenchTokens.Surface,
            selectedContainerColor = BenchTokens.GaugeFill,
        ),
    )
}

@Composable
private fun StepButton(symbol: String, description: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(tag).semantics { contentDescription = description },
    ) {
        Text(symbol, style = MonoType.value, color = if (enabled) BenchTokens.TextPrimary else BenchTokens.TextMuted)
    }
}

// endregion

// region Run

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.RunColumn(state: FoundryUiState, onUiEvent: (FoundryUiEvent) -> Unit) {
    SectionTitle(stringResource(Res.string.foundry_graph_title))
    StrategyGraphView(
        activeNode = state.activeNode,
        visitedNodes = state.visitedNodes,
        running = state.running,
        reduceMotion = state.reduceMotion,
    )
    val status = when {
        state.running -> stringResource(Res.string.foundry_status_running, state.variants.size, state.count)
        state.runId != null || state.variants.isNotEmpty() -> stringResource(Res.string.foundry_status_done, state.variants.size)
        else -> stringResource(Res.string.foundry_status_idle)
    }
    MonoText(
        status,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = "Foundry status"
            stateDescription = status
            liveRegion = LiveRegionMode.Polite
        },
        style = MonoType.value.copy(color = if (state.running) LaneColors.of(0) else BenchTokens.TextPrimary),
        maxLines = 1,
    )

    Column(
        Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Foundry variants"
                stateDescription = "${state.variants.size} variants"
            }
            .testTag(FoundryTags.VARIANTS),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionTitle(stringResource(Res.string.foundry_variants_title, state.variants.size))
        if (state.variants.isEmpty()) MonoText(stringResource(Res.string.foundry_variants_empty), style = MonoType.caption)
        state.variants.forEach { v ->
            FoundryVariantCard(
                lane = v.lane,
                label = v.label,
                rationale = v.rationale,
                source = v.source,
                expanded = v.expanded,
                onToggle = { onUiEvent(FoundryUiEvent.ToggleVariant(v.lane)) },
            )
        }
    }

    Button(
        onClick = { onUiEvent(FoundryUiEvent.SaveAsCase) },
        enabled = state.canSave,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BenchTokens.MinTouch)
            .testTag(FoundryTags.SAVE)
            .semantics { contentDescription = "Save as Arbitrate case" },
        colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
    ) {
        Text(stringResource(if (state.saving) Res.string.foundry_saving else Res.string.foundry_save), style = MonoType.value, color = BenchTokens.Surface)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.runId != null) {
            OutlinedButton(
                onClick = { onUiEvent(FoundryUiEvent.OpenRunDetail) },
                enabled = !state.running,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(FoundryTags.VIEW_RUN),
            ) {
                Text(stringResource(Res.string.foundry_view_run), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
        if (state.savedCaseId != null) {
            OutlinedButton(
                onClick = { onUiEvent(FoundryUiEvent.OpenSavedCase) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(FoundryTags.OPEN_CASE),
            ) {
                Text(stringResource(Res.string.foundry_open_case), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
    }

    if (state.transcript.isNotEmpty()) {
        SectionTitle(stringResource(Res.string.foundry_activity_title))
        state.transcript.takeLast(MAX_ACTIVITY).forEach { ActivityRow(it) }
    }
}

@Composable
private fun ActivityRow(item: AgentTranscriptItemUi) {
    val text = when (item) {
        is AgentTranscriptItemUi.ModelTurn -> "#${item.index} ${item.text}"
        is AgentTranscriptItemUi.ToolCall -> "${item.tool} → " + (item.resultPreview ?: "…")
        is AgentTranscriptItemUi.StatusNote -> item.text
    }
    val color = when {
        item is AgentTranscriptItemUi.StatusNote && item.isError -> BenchTokens.Signal
        item is AgentTranscriptItemUi.ToolCall -> BenchTokens.TextMuted
        else -> BenchTokens.TextPrimary
    }
    MonoText(
        text,
        modifier = Modifier.fillMaxWidth().background(BenchTokens.SurfaceRaised, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        style = MonoType.caption.copy(color = color),
        maxLines = 2,
    )
}

// endregion

@Composable
private fun SectionTitle(text: String) {
    MonoText(text.uppercase(), modifier = Modifier.padding(top = 4.dp), style = MonoType.caption, maxLines = 1)
}

private const val MAX_ACTIVITY = 8

@Preview
@Composable
private fun FoundryScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        FoundryScreen(uiState = FoundryPreviewData.idle, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun FoundryScreenExpandedPreview() {
    AppTheme(isDarkMode = true) {
        FoundryScreen(uiState = FoundryPreviewData.finished, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@Composable
private fun FoundryScreenContractErrorPreview() {
    AppTheme(isDarkMode = true) {
        FoundryScreen(uiState = FoundryPreviewData.contractError, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
