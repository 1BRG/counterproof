package dev.counterproof.app.presentation.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.generated.resources.Res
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
import dev.counterproof.app.generated.resources.settings_test_connection
import dev.counterproof.app.generated.resources.settings_testing
import dev.counterproof.app.generated.resources.title_screen_settings
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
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

    fun provider(kind: AiProviderKind): String = "settings_provider_${kind.id}"
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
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
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onUiEvent: (SettingsUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_settings),
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(SettingsUiEvent.Back) },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (windowClass == AppWindowClass.Compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 720.dp)
            Column(
                width.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.loading) {
                    MonoText(stringResource(Res.string.settings_loading), style = MonoType.caption)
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
            title = { Text(stringResource(Res.string.settings_delete_title), style = MonoType.value) },
            text = { Text(stringResource(Res.string.settings_delete_body), style = MonoType.caption) },
            confirmButton = {
                TextButton(onClick = { onUiEvent(SettingsUiEvent.ConfirmDeleteAllData) }) {
                    Text(stringResource(Res.string.settings_delete_confirm), style = MonoType.value, color = BenchTokens.Signal)
                }
            },
            dismissButton = {
                TextButton(onClick = { onUiEvent(SettingsUiEvent.DismissDeleteAllData) }) {
                    Text(stringResource(Res.string.settings_delete_cancel), style = MonoType.value, color = BenchTokens.TextPrimary)
                }
            },
            containerColor = BenchTokens.SurfaceRaised,
            titleContentColor = BenchTokens.TextPrimary,
            textContentColor = BenchTokens.TextMuted,
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .semantics { contentDescription = title },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        content()
    }
}

private fun providerLabel(kind: AiProviderKind): StringResource = when (kind) {
    AiProviderKind.NONE -> Res.string.settings_provider_none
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (kind in state.providers) {
                FilterChip(
                    selected = state.provider == kind,
                    onClick = { onUiEvent(SettingsUiEvent.ProviderChanged(kind)) },
                    label = { Text(stringResource(providerLabel(kind)), style = MonoType.caption) },
                    modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(SettingsTags.provider(kind)),
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = BenchTokens.TextMuted,
                        selectedLabelColor = BenchTokens.Surface,
                        selectedContainerColor = BenchTokens.GaugeFill,
                    ),
                )
            }
        }
        when {
            state.provider == AiProviderKind.NONE -> MonoText(stringResource(Res.string.settings_provider_none_hint), style = MonoType.caption)
            state.isCloud -> CloudKeyPanel(state, onUiEvent)
            state.isOllama -> OllamaPanel(state, onUiEvent)
        }
        if (!state.isDesktop) MonoText(stringResource(Res.string.settings_ollama_desktop_only), style = MonoType.caption)
        if (state.provider != AiProviderKind.NONE) ModelPanel(state, onUiEvent)
        if (state.isCloud) {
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudKeyPanel(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    val kind = state.provider
    val key = state.activeKey
    var draft by remember(kind) { mutableStateOf("") }
    val notSet = stringResource(Res.string.settings_key_not_set)
    val masked = key?.masked ?: notSet
    val label = stringResource(Res.string.settings_key_label, stringResource(providerLabel(kind)))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MonoText(
            stringResource(Res.string.settings_key_current, masked),
            style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
            modifier = Modifier.semantics {
                contentDescription = "API key"
                stateDescription = masked
            },
        )
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth().testTag(SettingsTags.KEY_FIELD).textEntry(),
            label = { Text(label, style = MonoType.caption) },
            placeholder = { Text(stringResource(Res.string.settings_key_new), style = MonoType.caption) },
            textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(
                onClick = {
                    onUiEvent(SettingsUiEvent.SaveApiKey(kind, draft))
                    draft = ""
                },
                enabled = draft.isNotBlank(),
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(Res.string.settings_key_save), style = MonoType.value, color = BenchTokens.Surface)
            }
            OutlinedButton(
                onClick = { onUiEvent(SettingsUiEvent.ClearApiKey(kind)) },
                enabled = key?.isSet == true,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
            ) {
                Text(stringResource(Res.string.settings_key_clear), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
        MonoText(stringResource(Res.string.settings_key_note), style = MonoType.caption)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPanel(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = state.model,
            onValueChange = { onUiEvent(SettingsUiEvent.ModelChanged(it)) },
            modifier = Modifier.fillMaxWidth().testTag(SettingsTags.MODEL_FIELD).textEntry(),
            label = { Text(stringResource(Res.string.settings_model_label), style = MonoType.caption) },
            placeholder = { Text(state.defaultModel, style = MonoType.caption) },
            supportingText = {
                if (state.defaultModel.isNotEmpty()) Text(stringResource(Res.string.settings_model_default, state.defaultModel), style = MonoType.caption)
            },
            textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
            singleLine = true,
        )
        if (state.modelSuggestions.isNotEmpty()) {
            MonoText(stringResource(Res.string.settings_model_suggestions), style = MonoType.caption)
            ModelChips(state.modelSuggestions, selected = state.model.trim().ifEmpty { state.defaultModel }, onUiEvent = onUiEvent)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelChips(models: List<String>, selected: String, onUiEvent: (SettingsUiEvent) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (model in models) {
            FilterChip(
                selected = model == selected,
                onClick = { onUiEvent(SettingsUiEvent.ModelChanged(model)) },
                label = { Text(model, style = MonoType.caption) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                colors = FilterChipDefaults.filterChipColors(
                    labelColor = BenchTokens.TextMuted,
                    selectedLabelColor = BenchTokens.Surface,
                    selectedContainerColor = BenchTokens.Contract,
                ),
            )
        }
    }
}

/** Desktop only: the Ollama address, Test connection, and the installed models as chips. */
@Composable
private fun OllamaPanel(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    val test = state.ollamaTest
    Column(Modifier.testTag(SettingsTags.OLLAMA_SECTION), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = state.baseUrl,
            onValueChange = { onUiEvent(SettingsUiEvent.BaseUrlChanged(it)) },
            modifier = Modifier.fillMaxWidth().testTag(SettingsTags.BASE_URL_FIELD).textEntry(),
            label = { Text(stringResource(Res.string.settings_base_url), style = MonoType.caption) },
            textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedButton(
            onClick = { onUiEvent(SettingsUiEvent.TestOllamaConnection) },
            enabled = test != OllamaTestState.Testing,
            modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
        ) {
            Text(
                stringResource(if (test == OllamaTestState.Testing) Res.string.settings_testing else Res.string.settings_test_connection),
                style = MonoType.value,
                color = BenchTokens.TextPrimary,
            )
        }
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
            MonoText(
                it,
                style = MonoType.caption.copy(color = if (test is OllamaTestState.Failed) BenchTokens.Signal else BenchTokens.TextPrimary),
                modifier = Modifier.semantics {
                    contentDescription = "Ollama connection"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        if (test is OllamaTestState.Connected && test.models.isNotEmpty()) {
            MonoText(stringResource(Res.string.settings_ollama_pick), style = MonoType.caption)
            ModelChips(test.models, selected = state.model.trim(), onUiEvent = onUiEvent)
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = BenchTokens.MinTouch)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
            hint?.let { MonoText(it, style = MonoType.caption) }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(workersTitle, style = MonoType.value.copy(color = BenchTokens.TextPrimary), modifier = Modifier.weight(1f))
            val fewer = stringResource(Res.string.settings_fuzz_fewer)
            val more = stringResource(Res.string.settings_fuzz_more)
            OutlinedButton(
                onClick = { onUiEvent(SettingsUiEvent.FuzzWorkersChanged(state.fuzzWorkers - 1)) },
                enabled = state.canDecreaseWorkers,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).semantics { contentDescription = fewer },
            ) { Text("−", style = MonoType.value, color = BenchTokens.TextPrimary) }
            MonoText(workers, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
            OutlinedButton(
                onClick = { onUiEvent(SettingsUiEvent.FuzzWorkersChanged(state.fuzzWorkers + 1)) },
                enabled = state.canIncreaseWorkers,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).semantics { contentDescription = more },
            ) { Text("+", style = MonoType.value, color = BenchTokens.TextPrimary) }
        }
        OutlinedTextField(
            value = state.seedText,
            onValueChange = { onUiEvent(SettingsUiEvent.SessionSeedChanged(it)) },
            modifier = Modifier.fillMaxWidth().testTag(SettingsTags.SEED_FIELD).textEntry(),
            label = { Text(stringResource(Res.string.settings_seed), style = MonoType.caption) },
            supportingText = { Text(state.seedError ?: stringResource(Res.string.settings_seed_hint), style = MonoType.caption) },
            isError = state.seedError != null,
            textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

@Composable
private fun DataSection(state: SettingsUiState, onUiEvent: (SettingsUiEvent) -> Unit) {
    Section(stringResource(Res.string.settings_section_data)) {
        MonoText(stringResource(Res.string.settings_delete_hint), style = MonoType.caption)
        Button(
            onClick = { onUiEvent(SettingsUiEvent.RequestDeleteAllData) },
            enabled = !state.deleting,
            modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
            colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.Signal, contentColor = BenchTokens.Surface),
        ) {
            Text(
                stringResource(if (state.deleting) Res.string.settings_deleting else Res.string.settings_delete_all),
                style = MonoType.value,
                color = BenchTokens.Surface,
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
    AppTheme(isDarkMode = true) {
        SettingsScreen(uiState = SettingsPreviewData.cloud, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun SettingsScreenOllamaPreview() {
    AppTheme(isDarkMode = true) {
        SettingsScreen(uiState = SettingsPreviewData.ollama, onUiEvent = {}, windowClass = AppWindowClass.Medium)
    }
}
