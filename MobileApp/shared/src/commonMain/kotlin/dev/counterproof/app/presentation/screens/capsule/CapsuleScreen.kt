package dev.counterproof.app.presentation.screens.capsule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.capsule_import_another
import dev.counterproof.app.generated.resources.capsule_import_cancel
import dev.counterproof.app.generated.resources.capsule_import_hint
import dev.counterproof.app.generated.resources.capsule_import_label
import dev.counterproof.app.generated.resources.capsule_import_open_file
import dev.counterproof.app.generated.resources.capsule_import_title
import dev.counterproof.app.generated.resources.capsule_import_verify
import dev.counterproof.app.generated.resources.capsule_import_verifying
import dev.counterproof.app.generated.resources.capsule_loading
import dev.counterproof.app.generated.resources.capsule_title
import dev.counterproof.app.presentation.components.capsule.ProofCapsuleCard
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.getPlatform
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.readString
import io.github.vinceglb.filekit.size
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The pushed Capsule route: the stored capsule (or Import mode) with FileKit open and save wired in. */
@Composable
fun CapsuleScreen(
    viewModel: CapsuleViewModel,
    onBack: () -> Unit,
    onShowBench: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberCapsuleShell(viewModel, onBack, onShowBench)
    CapsuleScreen(uiState = uiState, onUiEvent = onUiEvent, windowClass = LocalAppWindowClass.current, modifier = modifier.fillMaxSize())
}

/** The live Capsule panel of the Expanded Bench Inspector: the same content and shell, without the toolbar. */
@Composable
fun CapsulePanel(
    viewModel: CapsuleViewModel,
    onShowBench: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberCapsuleShell(viewModel, onBack = {}, onShowBench = onShowBench)
    CapsuleContent(uiState, onUiEvent, modifier.fillMaxSize())
}

/**
 * The screen shell around a [CapsuleViewModel]: FileKit's picker for Open `.cproof` (UTF-8, capped at
 * [CapsuleViewModel.MAX_IMPORT_CHARS] bytes, then [CapsuleUiEvent.ImportToken]), FileKit's saver for Save `.cproof`
 * (then [CapsuleUiEvent.FileSaved]), Back, and the view model's effects. The pure overload never touches FileKit.
 */
@Composable
internal fun rememberCapsuleShell(viewModel: CapsuleViewModel, onBack: () -> Unit, onShowBench: () -> Unit): (CapsuleUiEvent) -> Unit {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val latestState by rememberUpdatedState(state)
    val back by rememberUpdatedState(onBack)
    val showBench by rememberUpdatedState(onShowBench)
    val scope = rememberCoroutineScope()
    val desktop = getPlatform() == Platform.Desktop

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                CapsuleEffect.ShowBench -> showBench()
            }
        }
    }

    val picker = rememberFilePickerLauncher(
        // Android has no MIME type for .cproof, so it shows every file; desktop filters by extension.
        type = if (desktop) FileKitType.File(setOf(CapsuleCodec.FILE_EXTENSION, "txt")) else FileKitType.File(),
        onResult = { file ->
            if (file != null) {
                scope.launch {
                    val event = try {
                        if (file.size() > CapsuleViewModel.MAX_IMPORT_CHARS) {
                            CapsuleUiEvent.FileUnreadable("${file.name} is larger than 512 KB, so it is not a capsule.")
                        } else {
                            CapsuleUiEvent.ImportToken(file.readString())
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        CapsuleUiEvent.FileUnreadable("Could not read ${file.name}: ${e.message ?: e::class.simpleName}")
                    }
                    viewModel.onUiEvent(event)
                }
            }
        },
    )
    val saver = rememberFileSaverLauncher(
        dialogSettings = FileKitDialogSettings.createDefault(),
        onResult = { file ->
            val token = latestState.card?.token
            if (file == null || token.isNullOrEmpty()) {
                viewModel.onUiEvent(CapsuleUiEvent.FileSaved(null))
            } else {
                scope.launch {
                    val event = try {
                        file.writeString(token)
                        CapsuleUiEvent.FileSaved(file.name)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        CapsuleUiEvent.FileSaved(null, e.message ?: e::class.simpleName)
                    }
                    viewModel.onUiEvent(event)
                }
            }
        },
    )

    return { event ->
        when (event) {
            CapsuleUiEvent.Back -> back()
            CapsuleUiEvent.OpenFile -> picker.launch()
            CapsuleUiEvent.SaveFile -> latestState.card?.let { saver.launch(suggestedName = it.fileName, defaultExtension = CapsuleCodec.FILE_EXTENSION) }
            else -> Unit
        }
        viewModel.onUiEvent(event)
    }
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests. A toolbar with Back over [CapsuleContent];
 * on Medium and Expanded the content keeps a readable width.
 */
@Composable
fun CapsuleScreen(
    uiState: CapsuleUiState,
    onUiEvent: (CapsuleUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = uiState.card?.title ?: stringResource(Res.string.capsule_title),
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(CapsuleUiEvent.Back) },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (windowClass == AppWindowClass.Compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 720.dp)
            CapsuleContent(uiState, onUiEvent, width.fillMaxSize().padding(horizontal = 12.dp))
        }
    }
}

/** The capsule card (or a loading line), feedback, and the import panel. Reused by the Expanded Bench Inspector. */
@Composable
fun CapsuleContent(
    uiState: CapsuleUiState,
    onUiEvent: (CapsuleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        uiState.message?.let {
            MonoText(
                it,
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                modifier = Modifier.semantics {
                    contentDescription = "Capsule message"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        uiState.error?.let { MonoText(it, style = MonoType.caption.copy(color = BenchTokens.Signal)) }
        when {
            uiState.loading -> MonoText(stringResource(Res.string.capsule_loading), style = MonoType.caption)

            uiState.card != null -> {
                ProofCapsuleCard(
                    card = uiState.card,
                    onVerify = { onUiEvent(CapsuleUiEvent.Verify) },
                    onShare = { onUiEvent(CapsuleUiEvent.Share) },
                    onSave = { onUiEvent(CapsuleUiEvent.SaveFile) },
                    onOpenOnBench = { onUiEvent(CapsuleUiEvent.OpenOnBench) },
                    onToggleLane = { onUiEvent(CapsuleUiEvent.ToggleUnseal(it)) },
                )
                if (!uiState.showImport) {
                    TextButton(onClick = { onUiEvent(CapsuleUiEvent.ImportAnother) }, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                        Text(stringResource(Res.string.capsule_import_another), style = MonoType.caption, color = BenchTokens.TextPrimary)
                    }
                }
            }
        }
        if (uiState.showImport) ImportPanel(uiState, onUiEvent)
    }
}

/** Paste a `cp1.` token and Verify, or open a `.cproof` file. Shows the exact reason a capsule was rejected. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportPanel(state: CapsuleUiState, onUiEvent: (CapsuleUiEvent) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .semantics { contentDescription = "Import capsule" },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.capsule_import_title), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.capsule_import_hint), style = MonoType.caption)
        OutlinedTextField(
            value = state.importText,
            onValueChange = { onUiEvent(CapsuleUiEvent.ImportTextChanged(it)) },
            modifier = Modifier.fillMaxWidth().testTag(IMPORT_FIELD_TAG).textEntry(),
            label = { Text(stringResource(Res.string.capsule_import_label), style = MonoType.caption) },
            textStyle = MonoType.value.copy(color = BenchTokens.TextPrimary),
            enabled = !state.importBusy,
            minLines = 2,
            maxLines = 4,
            isError = state.importError != null,
        )
        state.importError?.let {
            MonoText(it, style = MonoType.caption.copy(color = BenchTokens.Signal), modifier = Modifier.semantics { contentDescription = "Import error" })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(
                onClick = { onUiEvent(CapsuleUiEvent.ImportToken(state.importText)) },
                enabled = !state.importBusy,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(if (state.importBusy) Res.string.capsule_import_verifying else Res.string.capsule_import_verify), style = MonoType.value, color = BenchTokens.Surface)
            }
            OutlinedButton(onClick = { onUiEvent(CapsuleUiEvent.OpenFile) }, enabled = !state.importBusy, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                Text(stringResource(Res.string.capsule_import_open_file), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
            if (state.card != null) {
                TextButton(onClick = { onUiEvent(CapsuleUiEvent.CancelImport) }, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                    Text(stringResource(Res.string.capsule_import_cancel), style = MonoType.caption, color = BenchTokens.TextPrimary)
                }
            }
        }
    }
}

/** Test tag of the import text field. */
const val IMPORT_FIELD_TAG = "capsule_import_field"

@Preview
@Composable
private fun CapsuleScreenVerifiedPreview() {
    AppTheme(isDarkMode = true) {
        CapsuleScreen(uiState = CapsulePreviewData.verified, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun CapsuleScreenMismatchPreview() {
    AppTheme(isDarkMode = true) {
        CapsuleScreen(uiState = CapsulePreviewData.mismatch, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun CapsuleScreenImportPreview() {
    AppTheme(isDarkMode = true) {
        CapsuleScreen(uiState = CapsulePreviewData.importRejected, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "09-capsule")
@Composable
private fun CapsuleStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        CapsuleScreen(uiState = CapsulePreviewData.verified, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
