package dev.counterproof.app.presentation.screens.docket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.docket_clear_filters
import dev.counterproof.app.generated.resources.docket_counts
import dev.counterproof.app.generated.resources.docket_daily_badge
import dev.counterproof.app.generated.resources.docket_daily_case
import dev.counterproof.app.generated.resources.docket_empty
import dev.counterproof.app.generated.resources.docket_filter_all_claims
import dev.counterproof.app.generated.resources.docket_filter_all_families
import dev.counterproof.app.generated.resources.docket_filter_all_states
import dev.counterproof.app.generated.resources.docket_filter_open
import dev.counterproof.app.generated.resources.docket_filter_solved
import dev.counterproof.app.generated.resources.docket_installing
import dev.counterproof.app.generated.resources.docket_lane_sealed
import dev.counterproof.app.generated.resources.docket_lane_struck
import dev.counterproof.app.generated.resources.docket_loading
import dev.counterproof.app.generated.resources.docket_open_on_bench
import dev.counterproof.app.generated.resources.docket_par
import dev.counterproof.app.generated.resources.docket_preview_lanes
import dev.counterproof.app.generated.resources.docket_preview_loading
import dev.counterproof.app.generated.resources.docket_preview_none
import dev.counterproof.app.generated.resources.docket_resilience
import dev.counterproof.app.generated.resources.docket_sort_corpus
import dev.counterproof.app.generated.resources.docket_sort_resilience_asc
import dev.counterproof.app.generated.resources.docket_sort_resilience_desc
import dev.counterproof.app.generated.resources.docket_status_open
import dev.counterproof.app.generated.resources.docket_status_solved
import dev.counterproof.app.generated.resources.docket_status_solved_best
import dev.counterproof.app.generated.resources.title_screen_docket
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource

/** The Docket tab: collects [DocketEffect.ShowBench] (a case was opened) and calls [onShowBench]. */
@Composable
fun DocketScreen(
    viewModel: DocketViewModel,
    onShowBench: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val showBench by rememberUpdatedState(onShowBench)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                DocketEffect.ShowBench -> showBench()
            }
        }
    }
    DocketScreen(
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests (blueprint Section 1.3): Compact is the Daily
 * Case, filters and a single-column list; Medium the same over a two-column grid; Expanded the grid beside a persistent
 * preview pane. Off Expanded a tap opens the case on the Bench; on Expanded it previews it, and the pane's
 * "Open on Bench" opens it.
 */
@Composable
fun DocketScreen(
    uiState: DocketUiState,
    onUiEvent: (DocketUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(modifier = modifier, title = stringResource(Res.string.title_screen_docket)) {
        val onCase: (String) -> Unit = when (windowClass) {
            AppWindowClass.Expanded -> { id -> onUiEvent(DocketUiEvent.CaseSelected(id)) }
            else -> { id -> onUiEvent(DocketUiEvent.CaseOpened(id)) }
        }
        val content = Modifier.fillMaxSize()
        when (windowClass) {
            AppWindowClass.Compact -> LazyColumn(
                content,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "header") { DocketHeader(uiState, onUiEvent, onCase) }
                listBody(uiState, onUiEvent, onCase)
            }

            AppWindowClass.Medium -> DocketGrid(uiState, onUiEvent, onCase, content)

            AppWindowClass.Expanded -> Row(content, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DocketGrid(uiState, onUiEvent, onCase, Modifier.weight(0.6f).fillMaxHeight())
                CasePreviewPane(
                    uiState.preview,
                    onOpen = { onUiEvent(DocketUiEvent.CaseOpened(it)) },
                    modifier = Modifier.weight(0.4f).fillMaxHeight().padding(top = 8.dp, end = 12.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DocketGrid(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, onCase: (String) -> Unit, modifier: Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) { DocketHeader(uiState, onUiEvent, onCase) }
        gridBody(uiState, onUiEvent, onCase)
    }
}

private fun LazyListScope.listBody(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, onCase: (String) -> Unit) {
    if (uiState.loading || uiState.isEmpty) {
        item(key = "empty") { EmptyNote(uiState, onUiEvent) }
        return
    }
    items(uiState.cases, key = { it.id }) { case ->
        CaseCard(case, selected = false, onClick = { onCase(case.id) })
    }
}

private fun LazyGridScope.gridBody(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, onCase: (String) -> Unit) {
    if (uiState.loading || uiState.isEmpty) {
        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyNote(uiState, onUiEvent) }
        return
    }
    items(uiState.cases, key = { it.id }) { case ->
        CaseCard(case, selected = case.id == uiState.selectedCaseId, onClick = { onCase(case.id) })
    }
}

/** Daily Case banner, counts and the filter rows. */
@Composable
private fun DocketHeader(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, onCase: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        uiState.daily?.let { DailyBanner(it, onClick = { onCase(it.id) }) }
        if (!uiState.loading && uiState.totalCount > 0) {
            MonoText(
                stringResource(Res.string.docket_counts, uiState.solvedCount, uiState.totalCount, uiState.cases.size),
                style = MonoType.caption,
                maxLines = 1,
            )
        }
        Filters(uiState, onUiEvent)
    }
}

@Composable
private fun DailyBanner(case: DocketCaseUi, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .border(1.dp, BenchTokens.GaugeFill.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "Daily Case"
                stateDescription = case.title
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MonoText(stringResource(Res.string.docket_daily_case).uppercase(), style = MonoType.caption, maxLines = 1)
        Text(case.title, style = MonoType.code.copy(color = BenchTokens.TextPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
        MonoText("${case.claimLabel} · ${case.familyLabel}", style = MonoType.caption, maxLines = 1)
        MonoText(
            stringResource(Res.string.docket_resilience, case.resilience, case.resilienceBand) + " · " + statusText(case),
            style = MonoType.caption,
            maxLines = 1,
        )
    }
}

@Composable
private fun Filters(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit) {
    val f = uiState.filter
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ChipRow {
            ClaimFilter.entries.forEach { claim ->
                val label = if (claim == ClaimFilter.All) stringResource(Res.string.docket_filter_all_claims) else claim.name
                Chip(label, f.claim == claim) { onUiEvent(DocketUiEvent.ClaimFilterChanged(claim)) }
            }
        }
        ChipRow {
            Chip(stringResource(Res.string.docket_filter_all_families), f.family == null) { onUiEvent(DocketUiEvent.FamilyFilterChanged(null)) }
            uiState.families.forEach { option ->
                Chip(option.label, f.family == option.id) { onUiEvent(DocketUiEvent.FamilyFilterChanged(option.id)) }
            }
        }
        ChipRow {
            StatusFilter.entries.forEach { status ->
                val label = stringResource(
                    when (status) {
                        StatusFilter.All -> Res.string.docket_filter_all_states
                        StatusFilter.Open -> Res.string.docket_filter_open
                        StatusFilter.Solved -> Res.string.docket_filter_solved
                    },
                )
                Chip(label, f.status == status) { onUiEvent(DocketUiEvent.StatusFilterChanged(status)) }
            }
            val sortLabel = stringResource(
                when (f.sort) {
                    DocketSort.Corpus -> Res.string.docket_sort_corpus
                    DocketSort.ResilienceAsc -> Res.string.docket_sort_resilience_asc
                    DocketSort.ResilienceDesc -> Res.string.docket_sort_resilience_desc
                },
            )
            Chip(sortLabel, f.sort != DocketSort.Corpus) { onUiEvent(DocketUiEvent.SortChanged(f.sort.next)) }
            if (f.isFiltering) {
                Chip(stringResource(Res.string.docket_clear_filters), false) { onUiEvent(DocketUiEvent.ClearFilters) }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MonoType.value, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = BenchTokens.TextPrimary,
            selectedContainerColor = BenchTokens.GaugeFill,
            selectedLabelColor = BenchTokens.Surface,
        ),
    )
}

@Composable
private fun CaseCard(case: DocketCaseUi, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = BenchTokens.MinTouch)
            .background(BenchTokens.SurfaceRaised, shape)
            .border(1.dp, if (selected) BenchTokens.GaugeFill.copy(alpha = 0.7f) else BenchTokens.Grid, shape)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "Case ${case.title}"
                stateDescription = if (case.closed) "Solved" else "Unsolved"
                this.selected = selected
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                case.title,
                modifier = Modifier.weight(1f),
                style = MonoType.value.copy(color = BenchTokens.TextPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (case.isDaily) Badge(stringResource(Res.string.docket_daily_badge))
        }
        MonoText("${case.claimLabel} · ${case.familyLabel}", style = MonoType.caption, maxLines = 1)
        MonoText(stringResource(Res.string.docket_resilience, case.resilience, case.resilienceBand), style = MonoType.caption, maxLines = 1)
        MonoText(
            statusText(case),
            style = MonoType.caption.copy(color = if (case.closed) BenchTokens.TextPrimary else BenchTokens.TextMuted),
            maxLines = 1,
        )
    }
}

@Composable
private fun Badge(text: String) {
    MonoText(
        text,
        modifier = Modifier.background(BenchTokens.Grid, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
        style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        maxLines = 1,
    )
}

@Composable
private fun statusText(case: DocketCaseUi): String = when {
    !case.closed -> stringResource(Res.string.docket_status_open)
    case.bestEfficiency != null -> stringResource(Res.string.docket_status_solved_best, case.bestEfficiency)
    else -> stringResource(Res.string.docket_status_solved)
}

@Composable
private fun EmptyNote(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val text = when {
            uiState.loading -> stringResource(Res.string.docket_loading)
            uiState.totalCount == 0 -> stringResource(Res.string.docket_installing)
            else -> stringResource(Res.string.docket_empty)
        }
        MonoText(text, style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
        if (!uiState.loading && uiState.totalCount > 0 && uiState.filter.isFiltering) {
            Chip(stringResource(Res.string.docket_clear_filters), false) { onUiEvent(DocketUiEvent.ClearFilters) }
        }
    }
}

/** The Expanded preview pane: statement, lanes with sealed badges, par, Resilience, solved state and Open on Bench. */
@Composable
private fun CasePreviewPane(preview: DocketPreviewUi?, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .semantics { contentDescription = "Case preview" }
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (preview == null) {
            MonoText(stringResource(Res.string.docket_preview_none), style = MonoType.caption)
            return@Column
        }
        val case = preview.case
        Text(case.title, style = MonoType.code.copy(color = BenchTokens.TextPrimary))
        MonoText("${case.claimLabel} · ${case.familyLabel}", style = MonoType.caption)
        MonoText(stringResource(Res.string.docket_resilience, case.resilience, case.resilienceBand), style = MonoType.value)
        MonoText(statusText(case), style = MonoType.caption.copy(color = if (case.closed) BenchTokens.TextPrimary else BenchTokens.TextMuted))
        if (preview.loading) {
            MonoText(stringResource(Res.string.docket_preview_loading), style = MonoType.caption)
        } else {
            if (preview.statement.isNotEmpty()) {
                Text(preview.statement, style = MonoType.code.copy(color = BenchTokens.TextPrimary))
            }
            preview.parProbes?.let { MonoText(stringResource(Res.string.docket_par, it), style = MonoType.caption) }
            if (preview.lanes.isNotEmpty()) {
                MonoText(stringResource(Res.string.docket_preview_lanes), style = MonoType.caption)
                preview.lanes.forEachIndexed { i, lane -> LaneRow(i, lane) }
            }
        }
        Box(Modifier.padding(top = 4.dp)) {
            Button(
                onClick = { onOpen(case.id) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(Res.string.docket_open_on_bench), style = MonoType.value, color = BenchTokens.Surface)
            }
        }
    }
}

@Composable
private fun LaneRow(index: Int, lane: DocketLaneUi) {
    val tags = buildList {
        if (lane.sealed) add(stringResource(Res.string.docket_lane_sealed))
        if (lane.struck) add(stringResource(Res.string.docket_lane_struck))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "Lane ${lane.label}"
                stateDescription = if (lane.sealed) "Sealed" else "Open"
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val color = if (lane.struck) LaneColors.struck(index) else LaneColors.of(index)
        Box(Modifier.size(8.dp).background(color, CircleShape))
        MonoText(lane.label, style = MonoType.value, maxLines = 1)
        MonoText(lane.role.name.lowercase().replaceFirstChar { it.uppercase() }, style = MonoType.caption, maxLines = 1)
        tags.forEach { Badge(it) }
    }
}

@Preview
@Composable
private fun DocketScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun DocketScreenExpandedPreview() {
    AppTheme(isDarkMode = true) {
        DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "11-docket")
@Composable
private fun DocketStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
