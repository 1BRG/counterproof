package dev.counterproof.app.presentation.screens.distill

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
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
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.distill_close
import dev.counterproof.app.generated.resources.distill_copy
import dev.counterproof.app.generated.resources.distill_counts
import dev.counterproof.app.generated.resources.distill_loading
import dev.counterproof.app.generated.resources.distill_no_matrix
import dev.counterproof.app.generated.resources.distill_redistill
import dev.counterproof.app.generated.resources.distill_save
import dev.counterproof.app.generated.resources.distill_title
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.distill.KillMatrixView
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The pushed Distill route: toolbar with Back over [DistillContent], FileKit's saver wired to Save `.kt`. */
@Composable
fun DistillScreen(
    viewModel: DistillViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(uiState)
    val back by rememberUpdatedState(onBack)
    val save = rememberSuiteSaver { name, error -> viewModel.onUiEvent(DistillUiEvent.FileSaved(name, error)) }
    DistillScreen(
        uiState = uiState,
        onUiEvent = { event ->
            when (event) {
                DistillUiEvent.Back -> back()
                DistillUiEvent.SaveFile -> if (latest.hasSource) save(latest.fileName, latest.source)
                else -> viewModel.onUiEvent(event)
            }
        },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * FileKit 0.15's saver for a `.kt` suite (the Capsule screen's pattern): returns a launcher taking the file name and
 * the source; [onResult] gets the saved file's name, or null with an error (null and null when cancelled).
 */
@Composable
fun rememberSuiteSaver(onResult: (name: String?, error: String?) -> Unit): (fileName: String, source: String) -> Unit {
    val scope = rememberCoroutineScope()
    val result by rememberUpdatedState(onResult)
    // The source to write once the dialog returns; survives recomposition while the dialog is open.
    val pending = remember { arrayOfNulls<String>(1) }
    val saver = rememberFileSaverLauncher(
        dialogSettings = FileKitDialogSettings.createDefault(),
        onResult = { file ->
            val text = pending[0]
            if (file == null || text == null) {
                result(null, null)
            } else {
                scope.launch {
                    try {
                        file.writeString(text)
                        result(file.name, null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        result(null, e.message ?: e::class.simpleName)
                    }
                }
            }
        },
    )
    return { fileName, source ->
        pending[0] = source
        saver.launch(suggestedName = fileName.removeSuffix(".$SUITE_EXTENSION"), defaultExtension = SUITE_EXTENSION)
    }
}

/** The extension FileKit's saver proposes for a distilled suite. */
const val SUITE_EXTENSION = "kt"

/** Pure overload for `@Preview`, store screenshots and headless UI tests. */
@Composable
fun DistillScreen(
    uiState: DistillUiState,
    onUiEvent: (DistillUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.distill_title) },
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(DistillUiEvent.Back) },
    ) {
        DistillContent(uiState, onUiEvent, windowClass, Modifier.fillMaxSize().padding(horizontal = 12.dp))
    }
}

/**
 * The Distill body: Compact stacks the kill matrix above the `kotlin.test` source; Medium and Expanded put the matrix
 * beside it. [onClose] adds a Close action (the Rulings' inline view).
 */
@Composable
fun DistillContent(
    uiState: DistillUiState,
    onUiEvent: (DistillUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
) {
    if (uiState.loading || (uiState.error != null && !uiState.hasSource)) {
        Box(modifier.padding(vertical = 12.dp)) {
            MonoText(uiState.error ?: stringResource(Res.string.distill_loading), style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
        }
        return
    }
    when (windowClass) {
        AppWindowClass.Compact -> Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MatrixPane(uiState, onUiEvent, onClose)
            SourcePane(uiState, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 520.dp))
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(0.45f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MatrixPane(uiState, onUiEvent, onClose)
            }
            SourcePane(uiState, Modifier.weight(0.55f).fillMaxHeight())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatrixPane(state: DistillUiState, onUiEvent: (DistillUiEvent) -> Unit, onClose: (() -> Unit)?) {
    MonoText(
        stringResource(Res.string.distill_counts, state.testCount, state.candidateCount, state.obligationCount, state.uncoverableCount),
        style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        maxLines = 2,
    )
    state.message?.let {
        MonoText(
            it,
            style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
            modifier = Modifier.semantics {
                contentDescription = "Distill message"
                liveRegion = LiveRegionMode.Polite
            },
        )
    }
    state.error?.let { MonoText(it, style = MonoType.caption.copy(color = BenchTokens.TextPrimary)) }
    val matrix = state.matrix
    if (matrix != null) {
        KillMatrixView(matrix, reduceMotion = state.reduceMotion)
    } else if (!state.busy) {
        MonoText(stringResource(Res.string.distill_no_matrix), style = MonoType.caption)
    }
    state.matrixNote?.let { MonoText(it, style = MonoType.caption) }
    val touch = Modifier.heightIn(min = BenchTokens.MinTouch)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = { onUiEvent(DistillUiEvent.Copy) },
            enabled = state.hasSource,
            modifier = touch,
            colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
        ) { Text(stringResource(Res.string.distill_copy), style = MonoType.value, color = BenchTokens.Surface) }
        OutlinedButton(onClick = { onUiEvent(DistillUiEvent.SaveFile) }, enabled = state.hasSource, modifier = touch) {
            Text(stringResource(Res.string.distill_save), style = MonoType.value, color = BenchTokens.TextPrimary)
        }
        if (state.stored) {
            OutlinedButton(onClick = { onUiEvent(DistillUiEvent.Redistill) }, enabled = !state.busy, modifier = touch) {
                Text(stringResource(Res.string.distill_redistill), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
        if (onClose != null) {
            TextButton(onClick = onClose, modifier = touch) {
                Text(stringResource(Res.string.distill_close), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
    }
}

@Composable
private fun SourcePane(state: DistillUiState, modifier: Modifier) {
    Box(
        modifier
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(10.dp))
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState())
            .padding(10.dp)
            .semantics { contentDescription = "Kotlin test source" },
    ) {
        MonoText(state.source, style = MonoType.code.copy(color = BenchTokens.TextPrimary))
    }
}

@Preview
@Composable
private fun DistillScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        DistillScreen(uiState = DistillPreviewData.merge.copy(reduceMotion = true), onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "06-distill")
@Composable
private fun DistillStoreScreenshot_Tablet_en() {
    AppTheme(isDarkMode = true) {
        DistillScreen(uiState = DistillPreviewData.merge.copy(reduceMotion = true), onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
