package dev.counterproof.app.presentation.screens.distill

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.distill_close
import dev.counterproof.app.generated.resources.distill_copy
import dev.counterproof.app.generated.resources.distill_counts
import dev.counterproof.app.generated.resources.distill_loading
import dev.counterproof.app.generated.resources.distill_no_matrix
import dev.counterproof.app.generated.resources.distill_redistill
import dev.counterproof.app.generated.resources.distill_save
import dev.counterproof.app.generated.resources.distill_source_overline
import dev.counterproof.app.generated.resources.distill_title
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.presentation.components.distill.DistillConsensusPanel
import dev.counterproof.app.presentation.components.distill.KillMatrixView
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.CodeLineUi
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.SyntaxCodeCard
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.horizontalScrollFade
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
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
    StudioPushedScaffold(
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.distill_title) },
        onBack = { onUiEvent(DistillUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        badge = if (uiState.caseTitle.isNotEmpty()) stringResource(Res.string.distill_title) else null,
        guidePage = GuidePage.ExportTests,
    ) {
        val pad = if (windowClass == AppWindowClass.Compact) 16.dp else 24.dp
        DistillContent(uiState, onUiEvent, windowClass, Modifier.weight(1f).fillMaxWidth().padding(start = pad, end = pad, top = 8.dp, bottom = 16.dp))
    }
}

/**
 * The Export Tests body: Compact stacks the coverage grid (with its actions) above the generated `kotlin.test` source;
 * Medium and Expanded put the grid beside it. The source renders in the North Star [SyntaxCodeCard] (JetBrains Mono,
 * ligatures off), scrolling sideways for long lines. `Save .kt` is the single warm-white action; [onClose] adds a
 * tonal Close (the inline view of Compare & Vote).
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
            Text(uiState.error ?: stringResource(Res.string.distill_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
        }
        return
    }
    when (windowClass) {
        AppWindowClass.Compact -> Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MatrixPane(uiState, onUiEvent, onClose)
            SourcePane(uiState, compact = true)
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(0.45f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MatrixPane(uiState, onUiEvent, onClose)
            }
            Column(Modifier.weight(0.55f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                SourcePane(uiState, compact = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatrixPane(state: DistillUiState, onUiEvent: (DistillUiEvent) -> Unit, onClose: (() -> Unit)?) {
    Text(
        stringResource(Res.string.distill_counts, state.testCount, state.candidateCount, state.obligationCount, state.uncoverableCount),
        style = CounterproofTypography.uiBody,
        color = CounterproofColors.textPrimary,
        maxLines = 2,
    )
    state.message?.let {
        Text(
            it,
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.solved,
            modifier = Modifier.semantics {
                contentDescription = "Export message"
                liveRegion = LiveRegionMode.Polite
            },
        )
    }
    state.error?.let { Text(it, style = CounterproofTypography.uiCaption, color = CounterproofColors.error) }
    val consensus = state.consensus
    val matrix = state.matrix
    if (consensus != DistillSourceFormatter.Consensus.None) {
        val openClauses = (consensus as? DistillSourceFormatter.Consensus.OpenClausesOnly)?.openClauses ?: 0
        DistillConsensusPanel(openClauses = openClauses, candidateCount = state.candidateCount, modifier = Modifier.tourAnchor(TourAnchorId.DistillMatrix))
    } else if (matrix != null) {
        KillMatrixView(matrix, reduceMotion = state.reduceMotion, modifier = Modifier.tourAnchor(TourAnchorId.DistillMatrix))
    } else if (!state.busy) {
        Text(stringResource(Res.string.distill_no_matrix), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }
    state.matrixNote?.let { Text(it, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted) }
    FlowRow(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.DistillActions), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // A consensus has nothing to export: Save .kt and Copy stay disabled rather than hand out an empty class.
        val exportable = state.hasSource && consensus == DistillSourceFormatter.Consensus.None
        PrimaryPillButton(stringResource(Res.string.distill_save), onClick = { onUiEvent(DistillUiEvent.SaveFile) }, enabled = exportable, height = 42.dp)
        TonalPillButton(stringResource(Res.string.distill_copy), onClick = { onUiEvent(DistillUiEvent.Copy) }, enabled = exportable, height = 42.dp)
        if (state.stored) {
            TonalPillButton(stringResource(Res.string.distill_redistill), onClick = { onUiEvent(DistillUiEvent.Redistill) }, enabled = !state.busy, height = 42.dp)
        }
        if (onClose != null) TonalPillButton(stringResource(Res.string.distill_close), onClick = onClose, height = 42.dp)
    }
}

/**
 * The generated suite in a [SyntaxCodeCard]. Long `assertEquals(expected, solve(...))` lines are wrapped for display
 * by [DistillSourceFormatter] (the saved `.kt` is untouched), and a suite with no tests and no checks shows its
 * commented consensus explanation instead of an empty class; the card is as wide as its longest remaining line
 * measured in the real code font, scrolling sideways when that is wider than the pane, with an edge fade as the hint.
 */
@Composable
private fun SourcePane(state: DistillUiState, compact: Boolean) {
    val lines = remember(state.source, state.testCount, state.obligationCount) {
        DistillSourceFormatter.display(state.testCount, state.obligationCount, state.source).lines().mapIndexed { i, text -> CodeLineUi(i + 1, text) }
    }
    val longest = remember(lines) { lines.maxByOrNull { it.text.length }?.text.orEmpty() }
    val codeStyle = if (compact) CounterproofTypography.codeBodyPhone else CounterproofTypography.codeBodyDesktop
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textWidth = remember(longest, codeStyle, density) {
        with(density) { measurer.measure(longest, codeStyle, softWrap = false, maxLines = 1).size.width.toDp() }
    }
    // The gutter bar, spacers, line numbers (8 dp per digit) and trailing margin around the code text.
    val chrome = (lines.size.toString().length * 8).dp + SOURCE_CHROME
    BoxWithConstraints(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.DistillSource)) {
        val wanted = textWidth + chrome
        val width = if (wanted > maxWidth) wanted else maxWidth
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxWidth().horizontalScrollFade(scroll).horizontalScroll(scroll)) {
            SyntaxCodeCard(
                lines = lines,
                contentDescription = "Kotlin test source",
                modifier = Modifier.width(width),
                compact = compact,
                header = {
                    Text(
                        stringResource(Res.string.distill_source_overline, state.fileName, lines.size),
                        style = CounterproofTypography.uiCaption,
                        color = CounterproofColors.textMuted,
                        modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                    )
                },
            )
        }
    }
}

/** [SyntaxCodeCard]'s 2 dp gutter bar, 10 + 12 + 12 dp spacers, plus 20 dp breathing room after the longest line. */
private val SOURCE_CHROME = 56.dp

@Preview
@Composable
private fun DistillScreenCompactPreview() {
    CounterproofPreviewTheme {
        DistillScreen(uiState = DistillPreviewData.merge.copy(reduceMotion = true), onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "06-distill")
@Composable
private fun DistillStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        DistillScreen(uiState = DistillPreviewData.merge.copy(reduceMotion = true), onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
