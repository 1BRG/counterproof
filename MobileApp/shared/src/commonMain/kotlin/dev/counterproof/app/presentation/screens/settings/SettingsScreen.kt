package dev.counterproof.app.presentation.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.guide_open
import dev.counterproof.app.generated.resources.guide_replay_tour
import dev.counterproof.app.generated.resources.guide_settings_body
import dev.counterproof.app.generated.resources.guide_settings_title
import dev.counterproof.app.generated.resources.settings_base_url
import dev.counterproof.app.generated.resources.settings_deidentify
import dev.counterproof.app.generated.resources.settings_deidentify_hint
import dev.counterproof.app.generated.resources.settings_delete_all
import dev.counterproof.app.generated.resources.settings_delete_body
import dev.counterproof.app.generated.resources.settings_delete_cancel
import dev.counterproof.app.generated.resources.settings_delete_confirm
import dev.counterproof.app.generated.resources.settings_delete_hint
import dev.counterproof.app.generated.resources.settings_delete_title
import dev.counterproof.app.generated.resources.settings_deleting
import dev.counterproof.app.generated.resources.settings_fuzz_auto
import dev.counterproof.app.generated.resources.settings_fuzz_fewer
import dev.counterproof.app.generated.resources.settings_fuzz_more
import dev.counterproof.app.generated.resources.settings_fuzz_workers
import dev.counterproof.app.generated.resources.settings_haptics
import dev.counterproof.app.generated.resources.settings_haptics_hint
import dev.counterproof.app.generated.resources.settings_key_clear
import dev.counterproof.app.generated.resources.settings_key_current
import dev.counterproof.app.generated.resources.settings_key_label
import dev.counterproof.app.generated.resources.settings_key_new
import dev.counterproof.app.generated.resources.settings_key_not_set
import dev.counterproof.app.generated.resources.settings_key_note
import dev.counterproof.app.generated.resources.settings_key_save
import dev.counterproof.app.generated.resources.settings_loading
import dev.counterproof.app.generated.resources.settings_model_default
import dev.counterproof.app.generated.resources.settings_model_label
import dev.counterproof.app.generated.resources.settings_model_suggestions
import dev.counterproof.app.generated.resources.settings_ollama_connected
import dev.counterproof.app.generated.resources.settings_ollama_desktop_only
import dev.counterproof.app.generated.resources.settings_ollama_empty
import dev.counterproof.app.generated.resources.settings_ollama_pick
import dev.counterproof.app.generated.resources.settings_provider_anthropic
import dev.counterproof.app.generated.resources.settings_provider_demo
import dev.counterproof.app.generated.resources.settings_provider_demo_hint
import dev.counterproof.app.generated.resources.settings_provider_google
import dev.counterproof.app.generated.resources.settings_provider_none
import dev.counterproof.app.generated.resources.settings_provider_none_hint
import dev.counterproof.app.generated.resources.settings_provider_ollama
import dev.counterproof.app.generated.resources.settings_provider_openai
import dev.counterproof.app.generated.resources.settings_provider_openrouter
import dev.counterproof.app.generated.resources.settings_reduce_motion
import dev.counterproof.app.generated.resources.settings_reduce_motion_hint
import dev.counterproof.app.generated.resources.settings_section_ai
import dev.counterproof.app.generated.resources.settings_section_bench
import dev.counterproof.app.generated.resources.settings_section_data
import dev.counterproof.app.generated.resources.settings_seed
import dev.counterproof.app.generated.resources.settings_seed_hint
import dev.counterproof.app.generated.resources.settings_sound_effects
import dev.counterproof.app.generated.resources.settings_sound_effects_hint
import dev.counterproof.app.generated.resources.settings_test_connection
import dev.counterproof.app.generated.resources.settings_testing
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.title_screen_settings
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.components.studio.FilterPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.StudioTextField
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Settings fields. */
object SettingsTags {
    const val KEY_FIELD = "settings_key_field"
    const val MODEL_FIELD = "settings_model_field"
    const val BASE_URL_FIELD = "settings_base_url_field"
    const val SEED_FIELD = "settings_seed_field"
    const val OLLAMA_SECTION = "settings_ollama_section"
    const val GUIDE_OPEN = "settings_guide_open"
    const val GUIDE_REPLAY_TOUR = "settings_guide_replay_tour"

    fun provider(kind: AiProviderKind): String = "settings_provider_${kind.id}"
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenGuide: () -> Unit = {},
    onReplayTour: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.Message -> AppGlobalUiState.showUiMessage(UiMessage.Message(effect.text))
                SettingsEffect.DataCleared -> Unit
            }
        }
    }

    SettingsScreen(
        uiState = uiState,
        onUiEvent = { event ->
            if (event == SettingsUiEvent.Back) back()
            viewModel.onUiEvent(event)
        },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier,
        onOpenGuide = onOpenGuide,
        onReplayTour = onReplayTour,
    )
}

/**
 * Pure overload for `@Preview` and headless UI tests: the North Star pushed scaffold over centred (max 720 dp)
 * borderless section cards (a compact `Guide & Onboarding`, `AI provider`, `Workspace & Engine`, `Data`) and a calm
 * delete confirmation.
 */
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onUiEvent: (SettingsUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    onOpenGuide: () -> Unit = {},
    onReplayTour: () -> Unit = {},
) {
    val compact = windowClass == AppWindowClass.Compact
    StudioPushedScaffold(
        title = stringResource(Res.string.title_screen_settings),
        onBack = { onUiEvent(SettingsUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 720.dp)
            Column(
                width.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (compact) 16.dp else 28.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GuideSection(onOpenGuide, onReplayTour)
                if (uiState.loading) {
                    Text(stringResource(Res.string.settings_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
                } else {
                    AiSection(uiState, onUiEvent)
                    BenchSection(uiState, onUiEvent)
                    DataSection(uiState, onUiEvent)
                }
            }
        }
    }
    if (uiState.confirmDelete) {
        AlertDialog(
            onDismissRequest = { onUiEvent(SettingsUiEvent.DismissDeleteAllData) },
            title = { Text(stringResource(Res.string.settings_delete_title), style = CounterproofTypography.titleCard) },
            text = { Text(stringResource(Res.string.settings_delete_body), style = CounterproofTypography.uiBody) },
            confirmButton = {
                TextButton(onClick = { onUiEvent(SettingsUiEvent.ConfirmDeleteAllData) }) {
                    Text(stringResource(Res.string.settings_delete_confirm), style = CounterproofTypography.uiLabel, color = CounterproofColors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onUiEvent(SettingsUiEvent.DismissDeleteAllData) }) {
                    Text(stringResource(Res.string.settings_delete_cancel), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                }
            },
            shape = RoundedCornerShape(16.dp),
            containerColor = CounterproofColors.bgElevated,
            titleContentColor = CounterproofColors.textPrimary,
            textContentColor = CounterproofColors.textSecondary,
            tonalElevation = 0.dp,
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .semantics { contentDescription = title }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        content()
    }
}

/** The compact top card: what the guide is, then `How It Works` and `Replay Guided Tour`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideSection(onOpenGuide: () -> Unit, onReplayTour: () -> Unit) {
    Section(stringResource(Res.string.guide_settings_title)) {
        Hint(stringResource(Res.string.guide_settings_body), CounterproofColors.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalPillButton(stringResource(Res.string.guide_open), onOpenGuide, Modifier.testTag(SettingsTags.GUIDE_OPEN), height = 40.dp)
            TonalPillButton(stringResource(Res.string.guide_replay_tour), onReplayTour, Modifier.testTag(SettingsTags.GUIDE_REPLAY_TOUR), height = 40.dp)
        }
    }
}

@Composable
private fun Hint(text: String, color: Color = CounterproofColors.textMuted) {
    Text(text, style = CounterproofTypography.uiCaption, color = color)
}

private fun providerLabel(kind: AiProviderKind): StringResource = when (kind) {
    AiProviderKind.NONE -> Res.string.settings_provider_none
    AiProviderKind.DEMO -> Res.string.settings_provider_demo
    AiProviderKind.OPENAI -> Res.string.settings_provider_openai
    AiProviderKind.ANTHROPIC -> Res.string.settings_provider_anthropic
    AiProviderKind.GOOGLE -> Res.string.settings_provider_google
    AiProviderKind.OPENROUTER -> Res.string.settings_provider_openrouter
    AiProviderKind.OLLAMA -> Res.string.settings_provider_ollama
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSection(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    Section(stringResource(Res.string.settings_section_ai)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in state.providers) {
                FilterPill(
                    text = stringResource(providerLabel(kind)),
                    selected = state.provider == kind,
                    onClick = { onUiEvent(SettingsUiEvent.ProviderChanged(kind)) },
                    modifier = Modifier.testTag(SettingsTags.provider(kind)),
                )
            }
        }
        when {
            state.provider == AiProviderKind.NONE -> Hint(stringResource(Res.string.settings_provider_none_hint))
            state.isDemo -> Hint(stringResource(Res.string.settings_provider_demo_hint, state.defaultModel), CounterproofColors.textSecondary)
            state.isCloud -> CloudKeyPanel(state, onUiEvent)
            state.isOllama -> OllamaPanel(state, onUiEvent)
        }
        if (!state.isDesktop) Hint(stringResource(Res.string.settings_ollama_desktop_only))
        if (state.provider != AiProviderKind.NONE && !state.isDemo) ModelPanel(state, onUiEvent)
        // The demo proxy relays code to Google just like a cloud key does, so redaction applies to it too.
        if (state.isCloud || state.isDemo) {
            SwitchRow(
                title = stringResource(Res.string.settings_deidentify),
                hint = stringResource(Res.string.settings_deidentify_hint),
                checked = state.deidentify,
                onChange = { onUiEvent(SettingsUiEvent.DeidentifyToggled(it)) },
            )
        }
    }
}

/** The selected cloud provider's key: masked, a new-key field the screen owns (never in the state), Save and Clear. */
@Composable
private fun CloudKeyPanel(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    val kind = state.provider
    val key = state.activeKey
    var draft by remember(kind) { mutableStateOf("") }
    val notSet = stringResource(Res.string.settings_key_not_set)
    val masked = key?.masked ?: notSet
    val label = stringResource(Res.string.settings_key_label, stringResource(providerLabel(kind)))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(Res.string.settings_key_current, masked),
            style = CounterproofTypography.codeInline,
            color = CounterproofColors.textPrimary,
            modifier = Modifier.semantics {
                contentDescription = "API key"
                stateDescription = masked
            },
        )
        StudioTextField(
            value = draft,
            onValueChange = { draft = it },
            fieldModifier = Modifier.testTag(SettingsTags.KEY_FIELD).textEntry(),
            label = label,
            placeholder = stringResource(Res.string.settings_key_new),
            mono = true,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TonalPillButton(
                stringResource(Res.string.settings_key_save),
                {
                    onUiEvent(SettingsUiEvent.SaveApiKey(kind, draft))
                    draft = ""
                },
                enabled = draft.isNotBlank(),
                height = 40.dp,
            )
            TonalPillButton(stringResource(Res.string.settings_key_clear), { onUiEvent(SettingsUiEvent.ClearApiKey(kind)) }, enabled = key?.isSet == true, height = 40.dp)
        }
        Hint(stringResource(Res.string.settings_key_note))
    }
}

@Composable
private fun ModelPanel(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioTextField(
            value = state.model,
            onValueChange = { onUiEvent(SettingsUiEvent.ModelChanged(it)) },
            fieldModifier = Modifier.testTag(SettingsTags.MODEL_FIELD).textEntry(),
            label = stringResource(Res.string.settings_model_label),
            placeholder = state.defaultModel.ifEmpty { null },
            mono = true,
            singleLine = true,
        )
        if (state.defaultModel.isNotEmpty()) Hint(stringResource(Res.string.settings_model_default, state.defaultModel))
        if (state.modelSuggestions.isNotEmpty()) {
            Overline(stringResource(Res.string.settings_model_suggestions))
            ModelPills(state.modelSuggestions, selected = state.model.trim().ifEmpty { state.defaultModel }, onUiEvent = onUiEvent)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPills(models: List<String>, selected: String, onUiEvent: (SettingsUiEvent) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (model in models) {
            FilterPill(text = model, selected = model == selected, onClick = { onUiEvent(SettingsUiEvent.ModelChanged(model)) })
        }
    }
}

/** Desktop only: the Ollama address, Test connection, and the installed models as pills. */
@Composable
private fun OllamaPanel(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    val test = state.ollamaTest
    Column(Modifier.testTag(SettingsTags.OLLAMA_SECTION), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StudioTextField(
            value = state.baseUrl,
            onValueChange = { onUiEvent(SettingsUiEvent.BaseUrlChanged(it)) },
            fieldModifier = Modifier.testTag(SettingsTags.BASE_URL_FIELD).textEntry(),
            label = stringResource(Res.string.settings_base_url),
            mono = true,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        TonalPillButton(
            stringResource(if (test == OllamaTestState.Testing) Res.string.settings_testing else Res.string.settings_test_connection),
            { onUiEvent(SettingsUiEvent.TestOllamaConnection) },
            enabled = test != OllamaTestState.Testing,
            height = 40.dp,
        )
        val status = when (test) {
            OllamaTestState.Idle, OllamaTestState.Testing -> null

            is OllamaTestState.Connected -> if (test.models.isEmpty()) {
                stringResource(Res.string.settings_ollama_empty)
            } else {
                stringResource(Res.string.settings_ollama_connected, test.models.size)
            }

            is OllamaTestState.Failed -> test.message
        }
        status?.let {
            Text(
                it,
                style = CounterproofTypography.uiCaption,
                color = if (test is OllamaTestState.Failed) CounterproofColors.error else CounterproofColors.solved,
                modifier = Modifier.semantics {
                    contentDescription = "Ollama connection"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        if (test is OllamaTestState.Connected && test.models.isNotEmpty()) {
            Overline(stringResource(Res.string.settings_ollama_pick))
            ModelPills(test.models, selected = state.model.trim(), onUiEvent = onUiEvent)
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
            hint?.let { Hint(it) }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CounterproofColors.ctaPrimaryInk,
                checkedTrackColor = CounterproofColors.solved,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = CounterproofColors.textSecondary,
                uncheckedTrackColor = CounterproofColors.bgHover,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun StepPill(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    TonalPillButton(symbol, onClick, Modifier.size(40.dp).semantics { contentDescription = description }, enabled = enabled, height = 40.dp)
}

@Composable
private fun BenchSection(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    Section(stringResource(Res.string.settings_section_bench)) {
        SwitchRow(
            title = stringResource(Res.string.settings_haptics),
            hint = stringResource(Res.string.settings_haptics_hint),
            checked = state.haptics,
            onChange = { onUiEvent(SettingsUiEvent.HapticsToggled(it)) },
        )
        SwitchRow(
            title = stringResource(Res.string.settings_sound_effects),
            hint = stringResource(Res.string.settings_sound_effects_hint),
            checked = state.soundEffects,
            onChange = { onUiEvent(SettingsUiEvent.SoundEffectsToggled(it)) },
        )
        SwitchRow(
            title = stringResource(Res.string.settings_reduce_motion),
            hint = stringResource(Res.string.settings_reduce_motion_hint),
            checked = state.reduceMotion,
            onChange = { onUiEvent(SettingsUiEvent.ReduceMotionToggled(it)) },
        )
        val workers = if (state.fuzzWorkers == 0) {
            stringResource(Res.string.settings_fuzz_auto, state.defaultParallelism)
        } else {
            state.fuzzWorkers.toString()
        }
        val workersTitle = stringResource(Res.string.settings_fuzz_workers)
        Row(
            Modifier.fillMaxWidth().semantics {
                contentDescription = workersTitle
                stateDescription = workers
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(workersTitle, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, modifier = Modifier.weight(1f))
            StepPill("−", stringResource(Res.string.settings_fuzz_fewer), state.canDecreaseWorkers) { onUiEvent(SettingsUiEvent.FuzzWorkersChanged(state.fuzzWorkers - 1)) }
            Text(workers, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary)
            StepPill("+", stringResource(Res.string.settings_fuzz_more), state.canIncreaseWorkers) { onUiEvent(SettingsUiEvent.FuzzWorkersChanged(state.fuzzWorkers + 1)) }
        }
        StudioTextField(
            value = state.seedText,
            onValueChange = { onUiEvent(SettingsUiEvent.SessionSeedChanged(it)) },
            fieldModifier = Modifier.testTag(SettingsTags.SEED_FIELD).textEntry(),
            label = stringResource(Res.string.settings_seed),
            mono = true,
            isError = state.seedError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Hint(state.seedError ?: stringResource(Res.string.settings_seed_hint), color = if (state.seedError != null) CounterproofColors.error else CounterproofColors.textMuted)
    }
}

@Composable
private fun DataSection(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    Section(stringResource(Res.string.settings_section_data)) {
        Hint(stringResource(Res.string.settings_delete_hint))
        // A borderless tonal pill with coral ink: destructive, but never louder than the screen.
        Box(
            Modifier
                .height(40.dp)
                .clip(CircleShape)
                .background(CounterproofColors.bgElevated)
                .clickable(enabled = !state.deleting, role = Role.Button) { onUiEvent(SettingsUiEvent.RequestDeleteAllData) }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(if (state.deleting) Res.string.settings_deleting else Res.string.settings_delete_all),
                style = CounterproofTypography.uiLabel,
                color = if (state.deleting) CounterproofColors.textSecondary else CounterproofColors.error,
            )
        }
    }
}

/** Sample states for previews and screenshots. */
object SettingsPreviewData {
    val cloud = SettingsUiState(
        loading = false,
        isDesktop = false,
        provider = AiProviderKind.ANTHROPIC,
        defaultModel = "claude-sonnet-5-5",
        modelSuggestions = listOf("claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5", "claude-fable-5-2"),
        keys = AiProviderKind.cloud.map { ApiKeyUi(it, if (it == AiProviderKind.ANTHROPIC) "••••1234" else null) },
        defaultParallelism = 3,
    )

    val ollama = SettingsUiState(
        loading = false,
        isDesktop = true,
        provider = AiProviderKind.OLLAMA,
        model = "llama3.2",
        defaultModel = "llama3.2:latest",
        ollamaTest = OllamaTestState.Connected(listOf("llama3.2:latest", "qwen2.5-coder:32b")),
        fuzzWorkers = 4,
        defaultParallelism = 7,
    )
}

@Preview
@Composable
private fun SettingsScreenCloudPreview() {
    CounterproofPreviewTheme {
        SettingsScreen(uiState = SettingsPreviewData.cloud, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1024, heightDp = 900)
@Composable
private fun SettingsScreenOllamaPreview() {
    CounterproofPreviewTheme {
        SettingsScreen(uiState = SettingsPreviewData.ollama, onUiEvent = {}, windowClass = AppWindowClass.Medium)
    }
}
