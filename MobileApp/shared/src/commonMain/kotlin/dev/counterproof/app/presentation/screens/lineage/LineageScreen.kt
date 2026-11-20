package dev.counterproof.app.presentation.screens.lineage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lineage_hint
import dev.counterproof.app.generated.resources.lineage_loading
import dev.counterproof.app.generated.resources.lineage_open
import dev.counterproof.app.generated.resources.lineage_pair
import dev.counterproof.app.generated.resources.lineage_pair_active
import dev.counterproof.app.generated.resources.lineage_pair_found
import dev.counterproof.app.generated.resources.lineage_pair_open
import dev.counterproof.app.generated.resources.lineage_progress
import dev.counterproof.app.generated.resources.lineage_title
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/** The pushed Lineage route: Back goes to [onBack]; a selected pair calls [onShowBench] once the Bench holds it. */
@Composable
fun LineageScreen(
    viewModel: LineageViewModel,
    onBack: () -> Unit,
    onShowBench: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    val showBench by rememberUpdatedState(onShowBench)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                LineageEffect.ShowBench -> showBench()
            }
        }
    }
    LineageScreen(
        uiState = uiState,
        onUiEvent = { event -> if (event == LineageUiEvent.Back) back() else viewModel.onUiEvent(event) },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Composable
fun LineageScreen(
    uiState: LineageUiState,
    onUiEvent: (LineageUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.lineage_title) },
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(LineageUiEvent.Back) },
    ) {
        val width = if (windowClass == AppWindowClass.Compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 720.dp)
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.TopCenter) {
            LineageContent(uiState, onUiEvent, width)
        }
    }
}

/**
 * The revision ladder: each revision, and between two revisions their pair with its witness status and "Probe this
 * pair" (the Bench focused on it). The pair on the Bench is outlined.
 */
@Composable
fun LineageContent(uiState: LineageUiState, onUiEvent: (LineageUiEvent) -> Unit, modifier: Modifier = Modifier) {
    if (uiState.loading || uiState.error != null) {
        MonoText(uiState.error ?: stringResource(Res.string.lineage_loading), modifier = modifier.padding(vertical = 12.dp), style = MonoType.caption)
        return
    }
    val progress = stringResource(Res.string.lineage_progress, uiState.separatedCount, uiState.pairs.size)
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(uiState.statement, style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.lineage_hint), style = MonoType.caption)
        MonoText(
            progress,
            modifier = Modifier.semantics { contentDescription = "Lineage progress" },
            style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        )
        uiState.revisions.forEachIndexed { i, revision ->
            RevisionRow(revision)
            uiState.pairs.getOrNull(i)?.takeIf { i < uiState.revisions.lastIndex }?.let { pair ->
                PairRow(pair, active = pair.index == uiState.activePair, onSelect = { onUiEvent(LineageUiEvent.PairSelected(pair.index)) })
            }
        }
    }
}

@Composable
private fun RevisionRow(revision: LineageRevisionUi) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Revision ${revision.label}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(revision.label, style = MonoType.value, color = BenchTokens.TextPrimary, maxLines = 1)
    }
}

@Composable
private fun PairRow(pair: LineagePairUi, active: Boolean, onSelect: () -> Unit) {
    val status = when {
        pair.witnessFound -> stringResource(Res.string.lineage_pair_found, pair.probeText.orEmpty())
        else -> stringResource(Res.string.lineage_pair_open)
    }
    val activeText = if (active) stringResource(Res.string.lineage_pair_active) else null
    val title = stringResource(Res.string.lineage_pair, pair.fromLabel, pair.toLabel)
    val open = stringResource(Res.string.lineage_open)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp)
            .then(if (active) Modifier.border(1.dp, BenchTokens.TextPrimary) else Modifier)
            .clickable(onClickLabel = open, onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Pair ${pair.index + 1}"
                stateDescription = listOfNotNull(title, status, activeText).joinToString(" · ")
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MonoText("↓ $title", style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1)
        MonoText(
            listOfNotNull(status, activeText).joinToString(" · "),
            style = MonoType.caption,
            color = if (pair.witnessFound) BenchTokens.Signal else BenchTokens.TextMuted,
            maxLines = 2,
        )
        OutlinedButton(onClick = onSelect, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
            Text(open, style = MonoType.caption, color = BenchTokens.TextPrimary)
        }
    }
}

/** Lineage states for previews and headless UI tests (L03 `lineage-max-subarray`). */
object LineagePreviewData {
    val ladder = LineageUiState(
        loading = false,
        caseId = "lineage-max-subarray",
        caseTitle = "Maximum subarray, three revisions",
        statement = "Return the largest sum of a non-empty run of consecutive elements. Each revision fixes one fault of the one before.",
        revisions = listOf(LineageRevisionUi(0, "S1 zero seed"), LineageRevisionUi(1, "S2 prefix only"), LineageRevisionUi(2, "S3 Kadane")),
        pairs = listOf(
            LineagePairUi(0, "S1 zero seed", "S2 prefix only", witnessFound = true, probeText = "[-1]"),
            LineagePairUi(1, "S2 prefix only", "S3 Kadane"),
        ),
        activePair = 1,
    )

    val loading = LineageUiState()
}

@Preview
@Composable
private fun LineageScreenPreview() {
    AppTheme(isDarkMode = true) {
        LineageScreen(uiState = LineagePreviewData.ladder, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
