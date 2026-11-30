package dev.counterproof.app.presentation.screens.capsule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.capsule_import_cancel
import dev.counterproof.app.generated.resources.capsule_import_hint
import dev.counterproof.app.generated.resources.capsule_import_label
import dev.counterproof.app.generated.resources.capsule_import_open_file
import dev.counterproof.app.generated.resources.capsule_import_title
import dev.counterproof.app.generated.resources.capsule_import_verify
import dev.counterproof.app.generated.resources.capsule_import_verifying
import dev.counterproof.app.generated.resources.capsule_loading
import dev.counterproof.app.generated.resources.capsule_title
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.presentation.components.capsule.ProofCapsuleCard
import dev.counterproof.app.presentation.components.capsule.ProofText
import dev.counterproof.app.presentation.components.common.textEntry
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.StudioTextField
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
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
    CapsuleContent(uiState, onUiEvent, modifier.fillMaxSize().padding(horizontal = 16.dp))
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
                            CapsuleUiEvent.FileUnreadable("${file.name} is larger than 512 KB, so it is not a proof card.")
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
 * Pure overload for `@Preview`, store screenshots and headless UI tests: the North Star pushed scaffold (`←` Proof
 * Card) over [CapsuleContent], centred at a readable width off Compact.
 */
@Composable
fun CapsuleScreen(
    uiState: CapsuleUiState,
    onUiEvent: (CapsuleUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    StudioPushedScaffold(
        title = stringResource(Res.string.capsule_title),
        onBack = { onUiEvent(CapsuleUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        guidePage = GuidePage.ProofCard,
    ) {
        // The Proof Card sizes its glyph plate by window class: previews and screenshots pass it explicitly.
        CompositionLocalProvider(LocalAppWindowClass provides windowClass) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val compact = windowClass == AppWindowClass.Compact
                val width = if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 560.dp)
                CapsuleContent(
                    uiState,
                    onUiEvent,
                    width.fillMaxSize().padding(horizontal = if (compact) 16.dp else 28.dp),
                )
            }
        }
    }
}

/**
 * The Proof Card (or a loading line), feedback, and the import card. While importing, only the import card shows, so
 * the viewport keeps a single warm-white action. Reused by the Expanded Solve drawer's Proof tab.
 */
@Composable
fun CapsuleContent(
    uiState: CapsuleUiState,
    onUiEvent: (CapsuleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        uiState.message?.let {
            MetaPill(
                it,
                modifier = Modifier.semantics {
                    contentDescription = "Proof card message"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        uiState.error?.let { Text(ProofText.clean(it), style = CounterproofTypography.uiCaption, color = CounterproofColors.error) }
        when {
            uiState.loading -> Text(stringResource(Res.string.capsule_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)

            uiState.card != null && !uiState.importing -> ProofCapsuleCard(
                card = uiState.card,
                onVerify = { onUiEvent(CapsuleUiEvent.Verify) },
                onShare = { onUiEvent(CapsuleUiEvent.Share) },
                onSave = { onUiEvent(CapsuleUiEvent.SaveFile) },
                onOpenOnBench = { onUiEvent(CapsuleUiEvent.OpenOnBench) },
                onToggleLane = { onUiEvent(CapsuleUiEvent.ToggleUnseal(it)) },
                onImportAnother = if (uiState.showImport) null else ({ onUiEvent(CapsuleUiEvent.ImportAnother) }),
                modifier = Modifier.tourAnchor(TourAnchorId.CapsuleCard),
            )
        }
        if (uiState.showImport) ImportPanel(uiState, onUiEvent)
    }
}

/** Paste a `cp1.` token and Verify, or open a `.cproof` file. Shows the exact reason a proof card was rejected. */
@Composable
private fun ImportPanel(state: CapsuleUiState, onUiEvent: (CapsuleUiEvent) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.CapsuleImport)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .semantics { contentDescription = "Import proof card" }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(Res.string.capsule_import_title), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        Text(stringResource(Res.string.capsule_import_hint), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        StudioTextField(
            value = state.importText,
            onValueChange = { onUiEvent(CapsuleUiEvent.ImportTextChanged(it)) },
            fieldModifier = Modifier.testTag(IMPORT_FIELD_TAG).textEntry(),
            label = stringResource(Res.string.capsule_import_label),
            placeholder = "cp1.…",
            mono = true,
            enabled = !state.importBusy,
            minLines = 2,
            maxLines = 4,
            isError = state.importError != null,
        )
        state.importError?.let {
            Text(
                ProofText.clean(it),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.error,
                modifier = Modifier.semantics { contentDescription = "Import error" },
            )
        }
        PrimaryPillButton(
            text = stringResource(if (state.importBusy) Res.string.capsule_import_verifying else Res.string.capsule_import_verify),
            onClick = { onUiEvent(CapsuleUiEvent.ImportToken(state.importText)) },
            enabled = !state.importBusy,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TonalPillButton(
                stringResource(Res.string.capsule_import_open_file),
                { onUiEvent(CapsuleUiEvent.OpenFile) },
                Modifier.weight(1f),
                enabled = !state.importBusy,
            )
            if (state.card != null) {
                TonalPillButton(stringResource(Res.string.capsule_import_cancel), { onUiEvent(CapsuleUiEvent.CancelImport) }, Modifier.weight(1f))
            }
        }
    }
}

/** Test tag of the import text field. */
const val IMPORT_FIELD_TAG = "capsule_import_field"

@Preview
@Composable
private fun CapsuleScreenVerifiedPreview() {
    CounterproofPreviewTheme {
        CapsuleScreen(uiState = CapsulePreviewData.verified, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun CapsuleScreenMismatchPreview() {
    CounterproofPreviewTheme {
        CapsuleScreen(uiState = CapsulePreviewData.mismatch, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun CapsuleScreenImportPreview() {
    CounterproofPreviewTheme {
        CapsuleScreen(uiState = CapsulePreviewData.importRejected, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1440, heightDp = 900)
@Composable
private fun CapsuleScreenExpandedPreview() {
    CounterproofPreviewTheme {
        CapsuleScreen(uiState = CapsulePreviewData.verified, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "09-capsule")
@Composable
private fun CapsuleStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        CapsuleScreen(uiState = CapsulePreviewData.verified, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
