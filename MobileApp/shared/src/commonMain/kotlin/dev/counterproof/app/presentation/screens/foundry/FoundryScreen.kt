package dev.counterproof.app.presentation.screens.foundry

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.foundry_activity_title
import dev.counterproof.app.generated.resources.foundry_contract_hint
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
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.title_screen_foundry
import dev.counterproof.app.presentation.components.agent.AgentTranscriptFormatter
import dev.counterproof.app.presentation.components.agent.FoundryVariantCard
import dev.counterproof.app.presentation.components.agent.StrategyGraphView
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.ColumnDivider
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.StudioTextField
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Puzzle Creator's controls. */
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
 * The pushed Puzzle Creator route. [onOpenRulings] shows a saved puzzle's Compare & Vote, [onOpenAgentRun] the run's
 * agent run screen; messages surface as snackbars.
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
 * Pure overload for `@Preview` and headless UI tests: the Puzzle Creator on the North Star pushed scaffold. Compact is
 * one scrolling column; Medium and Expanded put the spec form (presets, title, description, parameters, return type,
 * the JetBrains Mono input-rules editor, option count, Start / Stop) on the left and the run (strategy graph, status,
 * generated options, Save as Puzzle, View run, activity) on the right. One warm-white action at a time: Start until
 * two or more options are in, then Save as Puzzle.
 */
@Composable
fun FoundryScreen(
    uiState: FoundryUiState,
    onUiEvent: (FoundryUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    StudioPushedScaffold(
        title = stringResource(Res.string.title_screen_foundry),
        onBack = { onUiEvent(FoundryUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        badge = if (uiState.canRunLive) uiState.providerLabel else stringResource(Res.string.foundry_replay_only),
        guidePage = GuidePage.PuzzleCreator,
    ) {
        when (windowClass) {
            AppWindowClass.Compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FormColumn(uiState, onUiEvent)
                RunColumn(uiState, onUiEvent)
            }

            AppWindowClass.Medium, AppWindowClass.Expanded -> Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.weight(0.48f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FormColumn(uiState, onUiEvent)
                }
                ColumnDivider()
                Column(
                    Modifier.weight(0.52f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    RunColumn(uiState, onUiEvent)
                }
            }
        }
    }
}

@Composable
private fun FormCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

// region Form

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.FormColumn(state: FoundryUiState, onUiEvent: (FoundryUiEvent) -> Unit) {
    val editable = !state.running && !state.saving
    if (!state.canRunLive) {
        Text(stringResource(Res.string.foundry_replay_only_note), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }

    FormCard(Modifier.tourAnchor(TourAnchorId.FoundryForm)) {
        Overline(stringResource(Res.string.foundry_presets_title))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FoundryPreset.entries.forEach { preset ->
                val label = stringResource(
                    when (preset) {
                        FoundryPreset.MergeIntervals -> Res.string.foundry_preset_merge
                        FoundryPreset.DedupKeepOrder -> Res.string.foundry_preset_dedup
                        FoundryPreset.Custom -> Res.string.foundry_preset_custom
                    },
                )
                ChoicePill(label, selected = state.preset == preset, enabled = editable, tag = FoundryTags.preset(preset)) { onUiEvent(FoundryUiEvent.PresetSelected(preset)) }
            }
        }
        StudioTextField(
            value = state.title,
            onValueChange = { onUiEvent(FoundryUiEvent.TitleChanged(it)) },
            fieldModifier = Modifier.testTag(FoundryTags.TITLE).textEntry(),
            label = stringResource(Res.string.foundry_title_label),
            enabled = editable,
            singleLine = true,
        )
        StudioTextField(
            value = state.statement,
            onValueChange = { onUiEvent(FoundryUiEvent.StatementChanged(it)) },
            fieldModifier = Modifier.testTag(FoundryTags.STATEMENT).textEntry(),
            label = stringResource(Res.string.foundry_statement_label),
            enabled = editable,
            minLines = 3,
        )
    }

    FormCard {
        Overline(stringResource(Res.string.foundry_params_title))
        state.params.forEachIndexed { index, param -> ParamRow(index, param, canRemove = state.params.size > 1, editable = editable, onUiEvent = onUiEvent) }
        TonalPillButton(
            stringResource(Res.string.foundry_param_add),
            { onUiEvent(FoundryUiEvent.AddParam) },
            Modifier.testTag(FoundryTags.ADD_PARAM),
            enabled = editable && state.params.size < FoundryUiState.MAX_PARAMS,
            height = 40.dp,
        )
        Overline(stringResource(Res.string.foundry_return_type))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FoundryUiState.RETURN_TYPES.forEach { type ->
                ChoicePill(type.toString(), selected = state.returnType == type, enabled = editable, tag = FoundryTags.returnType(type)) { onUiEvent(FoundryUiEvent.ReturnTypeChanged(type)) }
            }
        }
    }

    FormCard {
        StudioTextField(
            value = state.contractSource,
            onValueChange = { onUiEvent(FoundryUiEvent.ContractChanged(it)) },
            fieldModifier = Modifier.testTag(FoundryTags.CONTRACT).textEntry().semantics { contentDescription = "Input rules" },
            label = stringResource(Res.string.foundry_contract_label),
            mono = true,
            enabled = editable,
            isError = state.contractError != null,
            minLines = 4,
            fill = CounterproofColors.bgRail,
        )
        Text(stringResource(Res.string.foundry_contract_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        state.contractError?.let { Text(it, style = CounterproofTypography.codeInline, color = CounterproofColors.error) }

        val countText = stringResource(Res.string.foundry_count_label, state.count)
        Row(
            Modifier.semantics(mergeDescendants = true) {
                contentDescription = "Option count"
                stateDescription = countText
            },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepButton("−", stringResource(Res.string.foundry_count_decrease), FoundryTags.COUNT_DOWN, state.canDecreaseCount) { onUiEvent(FoundryUiEvent.CountChanged(state.count - 1)) }
            Text(countText, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
            StepButton("+", stringResource(Res.string.foundry_count_increase), FoundryTags.COUNT_UP, state.canIncreaseCount) { onUiEvent(FoundryUiEvent.CountChanged(state.count + 1)) }
        }
    }

    state.error?.let {
        Text(
            it,
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.error,
            modifier = Modifier.semantics {
                contentDescription = "Puzzle Creator error"
                liveRegion = LiveRegionMode.Polite
            },
        )
    }

    when {
        state.running -> TonalPillButton(stringResource(Res.string.foundry_stop), { onUiEvent(FoundryUiEvent.Stop) }, Modifier.fillMaxWidth().testTag(FoundryTags.STOP))

        // Once options are in, Save as Puzzle carries the warm-white CTA and Start steps back to tonal.
        state.canSave -> TonalPillButton(
            stringResource(Res.string.foundry_start, state.count),
            { onUiEvent(FoundryUiEvent.Start) },
            Modifier.fillMaxWidth().testTag(FoundryTags.START),
            enabled = state.canStart,
        )

        else -> PrimaryPillButton(
            stringResource(Res.string.foundry_start, state.count),
            { onUiEvent(FoundryUiEvent.Start) },
            Modifier.fillMaxWidth().testTag(FoundryTags.START),
            enabled = state.canStart,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParamRow(index: Int, param: FoundryParamUi, canRemove: Boolean, editable: Boolean, onUiEvent: (FoundryUiEvent) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgRail)
            .semantics { contentDescription = "Parameter ${index + 1}" }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            StudioTextField(
                value = param.name,
                onValueChange = { onUiEvent(FoundryUiEvent.ParamNameChanged(index, it)) },
                modifier = Modifier.weight(1f),
                fieldModifier = Modifier.testTag(FoundryTags.paramName(index)).textEntry(),
                placeholder = stringResource(Res.string.foundry_param_name),
                mono = true,
                enabled = editable,
                singleLine = true,
            )
            TonalPillButton(
                stringResource(Res.string.foundry_param_remove),
                { onUiEvent(FoundryUiEvent.RemoveParam(index)) },
                Modifier.testTag(FoundryTags.removeParam(index)),
                enabled = editable && canRemove,
                height = 40.dp,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FoundryParamKind.entries.forEach { kind ->
                ChoicePill(kind.label, selected = param.kind == kind, enabled = editable, tag = FoundryTags.paramKind(index, kind)) { onUiEvent(FoundryUiEvent.ParamKindChanged(index, kind)) }
            }
        }
    }
}

/** A borderless choice pill: warm-white when selected, `bgElevated` otherwise; selectable semantics for tests. */
@Composable
private fun ChoicePill(label: String, selected: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.ctaPrimaryFill else CounterproofColors.bgElevated)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = if (selected) CounterproofTypography.uiLabel else CounterproofTypography.uiBody,
            color = when {
                selected -> CounterproofColors.ctaPrimaryInk
                enabled -> CounterproofColors.textPrimary
                else -> CounterproofColors.textSecondary
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun StepButton(symbol: String, description: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    TonalPillButton(
        symbol,
        onClick,
        Modifier.size(44.dp).testTag(tag).semantics { contentDescription = description },
        enabled = enabled,
    )
}

// endregion

// region Run

@Composable
private fun ColumnScope.RunColumn(state: FoundryUiState, onUiEvent: (FoundryUiEvent) -> Unit) {
    val status = when {
        state.running -> stringResource(Res.string.foundry_status_running, state.variants.size, state.count)
        state.runId != null || state.variants.isNotEmpty() -> stringResource(Res.string.foundry_status_done, state.variants.size)
        else -> stringResource(Res.string.foundry_status_idle)
    }
    FormCard(Modifier.tourAnchor(TourAnchorId.FoundryGraph)) {
        Overline(stringResource(Res.string.foundry_graph_title))
        StrategyGraphView(
            activeNode = state.activeNode,
            visitedNodes = state.visitedNodes,
            running = state.running,
            reduceMotion = state.reduceMotion,
        )
        Text(
            status,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = "Puzzle Creator status"
                stateDescription = status
                liveRegion = LiveRegionMode.Polite
            },
            style = CounterproofTypography.uiBody,
            color = if (state.running) CounterproofColors.buggyAccent else CounterproofColors.textSecondary,
        )
    }

    val optionsTitle = stringResource(Res.string.foundry_variants_title, state.variants.size)
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.FoundryVariants)
            .semantics {
                contentDescription = "Generated options"
                stateDescription = optionsTitle
            }
            .testTag(FoundryTags.VARIANTS),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Overline(optionsTitle)
        if (state.variants.isEmpty()) {
            Text(stringResource(Res.string.foundry_variants_empty), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        }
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

    val saveText = stringResource(if (state.saving) Res.string.foundry_saving else Res.string.foundry_save)
    val saveModifier = Modifier.fillMaxWidth().testTag(FoundryTags.SAVE).semantics { contentDescription = "Save as puzzle" }
    if (state.canSave) {
        PrimaryPillButton(saveText, { onUiEvent(FoundryUiEvent.SaveAsCase) }, saveModifier)
    } else {
        TonalPillButton(saveText, { onUiEvent(FoundryUiEvent.SaveAsCase) }, saveModifier, enabled = false)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.runId != null) {
            TonalPillButton(
                stringResource(Res.string.foundry_view_run),
                { onUiEvent(FoundryUiEvent.OpenRunDetail) },
                Modifier.testTag(FoundryTags.VIEW_RUN),
                enabled = !state.running,
                height = 40.dp,
            )
        }
        if (state.savedCaseId != null) {
            TonalPillButton(
                stringResource(Res.string.foundry_open_case),
                { onUiEvent(FoundryUiEvent.OpenSavedCase) },
                Modifier.testTag(FoundryTags.OPEN_CASE),
                height = 40.dp,
            )
        }
    }

    if (state.transcript.isNotEmpty()) {
        Overline(stringResource(Res.string.foundry_activity_title))
        state.transcript.takeLast(MAX_ACTIVITY).forEach { ActivityRow(it) }
    }
}

/** One activity line, formatted like the agent run transcript (never a raw tool dump). */
@Composable
private fun ActivityRow(item: AgentTranscriptItemUi) {
    val text = when (item) {
        is AgentTranscriptItemUi.ModelTurn -> "${item.index} · " + AgentTranscriptFormatter.formatProse(item.text)

        is AgentTranscriptItemUi.ToolCall -> {
            val f = AgentTranscriptFormatter.formatToolCall(item.tool, item.argsPreview, item.resultPreview)
            f.title + " · " + (f.resultSummary ?: f.argsSummary)
        }

        is AgentTranscriptItemUi.StatusNote -> if (item.isError) AgentTranscriptFormatter.formatError(item.text).let { it.headline + " · " + it.summary } else item.text
    }
    val color = when {
        item is AgentTranscriptItemUi.StatusNote && item.isError -> CounterproofColors.error
        item is AgentTranscriptItemUi.ToolCall -> CounterproofColors.textSecondary
        else -> CounterproofColors.textPrimary
    }
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CounterproofColors.bgSurface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = CounterproofTypography.uiCaption,
        color = color,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

// endregion

private const val MAX_ACTIVITY = 8

@Preview
@Composable
private fun FoundryScreenCompactPreview() {
    CounterproofPreviewTheme {
        FoundryScreen(uiState = FoundryPreviewData.idle, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun FoundryScreenExpandedPreview() {
    CounterproofPreviewTheme {
        FoundryScreen(uiState = FoundryPreviewData.finished, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@Composable
private fun FoundryScreenContractErrorPreview() {
    CounterproofPreviewTheme {
        FoundryScreen(uiState = FoundryPreviewData.contractError, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
