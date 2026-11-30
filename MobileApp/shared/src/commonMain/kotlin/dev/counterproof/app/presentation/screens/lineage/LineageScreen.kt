package dev.counterproof.app.presentation.screens.lineage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lineage_active
import dev.counterproof.app.generated.resources.lineage_find_input
import dev.counterproof.app.generated.resources.lineage_hint
import dev.counterproof.app.generated.resources.lineage_loading
import dev.counterproof.app.generated.resources.lineage_needs_input
import dev.counterproof.app.generated.resources.lineage_open
import dev.counterproof.app.generated.resources.lineage_pair
import dev.counterproof.app.generated.resources.lineage_pair_active
import dev.counterproof.app.generated.resources.lineage_pair_found
import dev.counterproof.app.generated.resources.lineage_pair_open
import dev.counterproof.app.generated.resources.lineage_progress
import dev.counterproof.app.generated.resources.lineage_separated
import dev.counterproof.app.generated.resources.lineage_title
import dev.counterproof.app.generated.resources.mode_versions
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.LineagePairStrip
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.SpecCard
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.bench.versionLabel
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource
import dev.counterproof.app.presentation.components.studio.LineagePairUi as StripPairUi

/** The pushed Version History route: `←` goes to [onBack]; a selected pair calls [onShowBench] once Solve holds it. */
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

/**
 * Pure overload for `@Preview` and headless UI tests: `←`, the serif puzzle title, a tonal `Version History` pill and
 * the `2 of 3 pairs separated` badge over a centred column (760 dp at most on Expanded).
 */
@Composable
fun LineageScreen(
    uiState: LineageUiState,
    onUiEvent: (LineageUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val progress = stringResource(Res.string.lineage_progress, uiState.separatedCount, uiState.pairs.size)
    val ready = !uiState.loading && uiState.error == null
    StudioPushedScaffold(
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.lineage_title) },
        onBack = { onUiEvent(LineageUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        badge = if (uiState.caseTitle.isNotEmpty() && windowClass != AppWindowClass.Compact) stringResource(Res.string.mode_versions) else null,
        guidePage = GuidePage.Versions,
        trailing = {
            if (ready && uiState.pairs.isNotEmpty()) {
                MetaPill(
                    progress,
                    modifier = Modifier.tourAnchor(TourAnchorId.LineageProgress).semantics { contentDescription = "Lineage progress" },
                    fill = if (uiState.separatedCount == uiState.pairs.size) CounterproofColors.solvedTint else CounterproofColors.bgElevated,
                    ink = if (uiState.separatedCount == uiState.pairs.size) CounterproofColors.solved else CounterproofColors.textPrimary,
                )
            }
        },
    ) {
        val width = if (windowClass == AppWindowClass.Expanded) Modifier.widthIn(max = 760.dp).fillMaxWidth() else Modifier.fillMaxWidth()
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
            LineageContent(uiState, onUiEvent, width)
        }
    }
}

/**
 * The version ladder: the pinned spec, the compact pair strip, then each version as a borderless card joined to the
 * next by a 1 dp stem and their pair card between them (`✓ Separated` with the counterexample, or `Needs input` with a
 * tonal `Find input`). The pair being solved lifts to `bgSelected` with a blue `Active` dot.
 */
@Composable
fun LineageContent(uiState: LineageUiState, onUiEvent: (LineageUiEvent) -> Unit, modifier: Modifier = Modifier) {
    if (uiState.loading || uiState.error != null) {
        Text(
            uiState.error ?: stringResource(Res.string.lineage_loading),
            modifier = modifier.padding(vertical = 12.dp),
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textSecondary,
        )
        return
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        if (uiState.statement.isNotEmpty()) SpecCard(uiState.statement)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(Res.string.lineage_hint), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
        if (uiState.pairs.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            LineagePairStrip(
                pairs = uiState.pairs.map { StripPairUi(versionLabel(it.index), versionLabel(it.index + 1), it.witnessFound, it.index == uiState.activePair) },
                onSelect = { onUiEvent(LineageUiEvent.PairSelected(uiState.pairs[it].index)) },
                modifier = Modifier.tourAnchor(TourAnchorId.LineagePairs),
            )
        }
        Spacer(Modifier.height(20.dp))
        uiState.revisions.forEachIndexed { i, revision ->
            RevisionCard(revision)
            uiState.pairs.getOrNull(i)?.takeIf { i < uiState.revisions.lastIndex }?.let { pair ->
                Stem()
                PairCard(pair, active = pair.index == uiState.activePair, onSelect = { onUiEvent(LineageUiEvent.PairSelected(pair.index)) })
                Stem()
            }
        }
    }
}

/** The 1 dp `borderDivider` stem joining two rungs of the ladder. */
@Composable
private fun Stem() {
    Box(Modifier.padding(start = 31.dp).width(1.dp).height(16.dp).background(CounterproofColors.borderDivider))
}

@Composable
private fun RevisionCard(revision: LineageRevisionUi) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgSurface)
            .semantics(mergeDescendants = true) { contentDescription = "Revision ${revision.label}" }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MetaPill(versionLabel(revision.index), ink = CounterproofColors.textPrimary, height = 26.dp)
        Text(revision.label, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PairCard(pair: LineagePairUi, active: Boolean, onSelect: () -> Unit) {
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
            .padding(start = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) CounterproofColors.bgSelected else CounterproofColors.bgSurface)
            .clickable(onClickLabel = open, onClick = onSelect)
            .semantics(mergeDescendants = true) {
                contentDescription = "Pair ${pair.index + 1}"
                stateDescription = listOfNotNull(title, status, activeText).joinToString(" · ")
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "${versionLabel(pair.index)} → ${versionLabel(pair.index + 1)}",
                style = CounterproofTypography.codeInline,
                color = CounterproofColors.textSecondary,
                maxLines = 1,
            )
            Text(title, style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (pair.witnessFound) {
                MetaPill(stringResource(Res.string.lineage_separated), fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved, height = 24.dp)
            } else {
                MetaPill(stringResource(Res.string.lineage_needs_input), height = 24.dp)
            }
        }
        if (active) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusDot(CounterproofColors.buggyAccent)
                Text(stringResource(Res.string.lineage_active), style = CounterproofTypography.uiCaption, color = CounterproofColors.buggyAccent)
            }
        }
        val probe = pair.probeText
        if (pair.witnessFound && probe != null) {
            Text(
                probe,
                style = CounterproofTypography.codeInline,
                color = CounterproofColors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(CounterproofColors.bgElevated).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        } else if (!pair.witnessFound) {
            TonalPillButton(stringResource(Res.string.lineage_find_input), onClick = onSelect, height = 36.dp)
        }
    }
}

/** Version History states for previews and headless UI tests (L03 `lineage-max-subarray`). */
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
    CounterproofPreviewTheme {
        LineageScreen(uiState = LineagePreviewData.ladder, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun LineageScreenExpandedPreview() {
    CounterproofPreviewTheme {
        LineageScreen(uiState = LineagePreviewData.ladder, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
