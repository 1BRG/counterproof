package dev.counterproof.app.presentation.screens.docket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.bots.EdgewalkerProber
import dev.counterproof.app.engine.bots.GradientProber
import dev.counterproof.app.engine.bots.SaboteurProber
import dev.counterproof.app.engine.bots.ScatterProber
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bot_with_rating
import dev.counterproof.app.generated.resources.docket_bug_type
import dev.counterproof.app.generated.resources.docket_clear
import dev.counterproof.app.generated.resources.docket_clear_filters
import dev.counterproof.app.generated.resources.docket_code_included
import dev.counterproof.app.generated.resources.docket_code_state_hidden
import dev.counterproof.app.generated.resources.docket_code_state_visible
import dev.counterproof.app.generated.resources.docket_daily_badge
import dev.counterproof.app.generated.resources.docket_daily_case
import dev.counterproof.app.generated.resources.docket_difficulty
import dev.counterproof.app.generated.resources.docket_empty
import dev.counterproof.app.generated.resources.docket_filter_all_families
import dev.counterproof.app.generated.resources.docket_filter_open
import dev.counterproof.app.generated.resources.docket_filter_solved
import dev.counterproof.app.generated.resources.docket_installing
import dev.counterproof.app.generated.resources.docket_lane_struck
import dev.counterproof.app.generated.resources.docket_loading
import dev.counterproof.app.generated.resources.docket_mode_all
import dev.counterproof.app.generated.resources.docket_par
import dev.counterproof.app.generated.resources.docket_preview_description
import dev.counterproof.app.generated.resources.docket_preview_loading
import dev.counterproof.app.generated.resources.docket_preview_none
import dev.counterproof.app.generated.resources.docket_puzzle_cd
import dev.counterproof.app.generated.resources.docket_race_bot
import dev.counterproof.app.generated.resources.docket_race_hint
import dev.counterproof.app.generated.resources.docket_solved_badge
import dev.counterproof.app.generated.resources.docket_solved_count
import dev.counterproof.app.generated.resources.docket_solved_plain
import dev.counterproof.app.generated.resources.docket_sort_corpus
import dev.counterproof.app.generated.resources.docket_sort_menu_asc
import dev.counterproof.app.generated.resources.docket_sort_menu_default
import dev.counterproof.app.generated.resources.docket_sort_menu_desc
import dev.counterproof.app.generated.resources.docket_sort_resilience_asc
import dev.counterproof.app.generated.resources.docket_sort_resilience_desc
import dev.counterproof.app.generated.resources.docket_start_puzzle
import dev.counterproof.app.generated.resources.docket_status
import dev.counterproof.app.generated.resources.docket_status_all
import dev.counterproof.app.generated.resources.docket_status_open
import dev.counterproof.app.generated.resources.docket_status_solved
import dev.counterproof.app.generated.resources.docket_vs_bot
import dev.counterproof.app.generated.resources.docket_vs_bot_cd
import dev.counterproof.app.generated.resources.docket_vs_bot_closed
import dev.counterproof.app.generated.resources.docket_vs_bot_open
import dev.counterproof.app.generated.resources.docket_what_it_should_do
import dev.counterproof.app.generated.resources.menu_race
import dev.counterproof.app.generated.resources.mode_compare_pill
import dev.counterproof.app.generated.resources.mode_find_bug
import dev.counterproof.app.generated.resources.mode_stress
import dev.counterproof.app.generated.resources.mode_versions_pill
import dev.counterproof.app.generated.resources.option_letter
import dev.counterproof.app.generated.resources.solve_buggy_code
import dev.counterproof.app.generated.resources.solve_expected
import dev.counterproof.app.generated.resources.solve_option_hidden
import dev.counterproof.app.generated.resources.title_screen_docket
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.PageGuideButton
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourScroller
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.AccentCard
import dev.counterproof.app.presentation.components.studio.ColumnDivider
import dev.counterproof.app.presentation.components.studio.FilterPill
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.dividerTop
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.bench.DEFAULT_RACE_PROBER
import dev.counterproof.app.presentation.screens.bench.modeName
import dev.counterproof.app.presentation.screens.bench.versionLabel
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource

/** One of the four local deterministic bots a Match vs Bot can be played against. */
data class RaceBotUi(val id: String, val name: String, val rating: Int)

/** Test tags of the Puzzles tab's bot match entry on phones and tablets. */
object DocketTags {
    /** The `vs Bot` pill on the puzzle card (or Daily Puzzle card) of [caseId]. */
    fun vsBot(caseId: String): String = "docket_vs_bot_$caseId"

    /** The in-layout bot picker under a card. */
    const val BOT_PICKER = "docket_bot_picker"
}

/** The bundled bot roster, weakest first (ids and ratings mirror `engine/bots`). */
object RaceBots {
    val all: List<RaceBotUi> = listOf(
        RaceBotUi(ScatterProber.ID, "Scatter", 800),
        RaceBotUi(EdgewalkerProber.ID, "Edgewalker", 1150),
        RaceBotUi(SaboteurProber.ID, "Saboteur", 1300),
        RaceBotUi(GradientProber.ID, "Gradient", 1500),
    )
}

/**
 * The Puzzles tab: collects [DocketEffect.ShowBench] (a puzzle was opened) and calls [onShowBench]. [onStartBotRace]
 * starts a Match vs Bot against a local bot, from the Desktop preview pane or a card's `vs Bot` picker.
 */
@Composable
fun DocketScreen(
    viewModel: DocketViewModel,
    onShowBench: () -> Unit,
    modifier: Modifier = Modifier,
    onStartBotRace: (caseId: String, proberId: String) -> Unit = { _, _ -> },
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
        onStartBotRace = onStartBotRace,
    )
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests: the North Star Puzzles library. Compact is
 * the header, Daily Puzzle, the compact filter bar and a single-column list; Medium the same over a two-column grid;
 * Expanded the catalog (~62%) beside a persistent preview pane (~38%) with `Start Puzzle` and the Match vs Bot picker.
 * Off Expanded a tap opens the puzzle, and every card that supports a bot match carries a tonal `vs Bot` pill that
 * unfolds the same four-bot picker right under it; on Expanded a tap previews the puzzle.
 */
@Composable
fun DocketScreen(
    uiState: DocketUiState,
    onUiEvent: (DocketUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    onStartBotRace: (caseId: String, proberId: String) -> Unit = { _, _ -> },
) {
    val onCase: (String) -> Unit = when (windowClass) {
        AppWindowClass.Expanded -> { id -> onUiEvent(DocketUiEvent.CaseSelected(id)) }
        else -> { id -> onUiEvent(DocketUiEvent.CaseOpened(id)) }
    }
    // Off Expanded there is no preview pane: the bot match unfolds under the card whose `vs Bot` was tapped.
    var pickerFor by rememberSaveable { mutableStateOf<String?>(null) }
    val race = if (windowClass == AppWindowClass.Expanded) {
        null
    } else {
        BotRaceEntry(
            openFor = pickerFor,
            onToggle = { id -> pickerFor = if (pickerFor == id) null else id },
            onStart = { caseId, proberId ->
                pickerFor = null
                onStartBotRace(caseId, proberId)
            },
        )
    }
    Box(
        modifier
            .fillMaxSize()
            .background(CounterproofColors.bgCanvas)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        when (windowClass) {
            AppWindowClass.Compact -> {
                val listState = rememberLazyListState()
                // The header (Daily Puzzle and mode pills) leaves composition once scrolled past: the tour scrolls back.
                TourScroller { id -> scrollToHeader(id, listState.firstVisibleItemIndex) { listState.animateScrollToItem(0) } }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "header") { DocketHeader(uiState, onUiEvent, onCase, windowClass, race) }
                    listBody(uiState, onUiEvent, onCase, race)
                }
            }

            AppWindowClass.Medium -> DocketGrid(uiState, onUiEvent, onCase, windowClass, Modifier.fillMaxSize(), race)

            AppWindowClass.Expanded -> Row(Modifier.fillMaxSize()) {
                DocketGrid(uiState, onUiEvent, onCase, windowClass, Modifier.weight(0.62f).fillMaxHeight(), race = null)
                ColumnDivider()
                PreviewPane(
                    uiState.preview,
                    onOpen = { onUiEvent(DocketUiEvent.CaseOpened(it)) },
                    onStartBotRace = onStartBotRace,
                    modifier = Modifier.weight(0.38f).fillMaxHeight().tourAnchor(TourAnchorId.DocketPreview),
                )
            }
        }
    }
}

/** The anchors the Docket header item carries (a lazy item, so the tour scrolls back to it). */
private val HEADER_ANCHORS = setOf(TourAnchorId.DocketDaily, TourAnchorId.DocketModes)

/** The lazy lists' tour scroller: a header anchor while the header item is scrolled past goes back to the top. */
private suspend fun scrollToHeader(id: TourAnchorId, firstVisibleItem: Int, scrollToTop: suspend () -> Unit): Boolean {
    if (id !in HEADER_ANCHORS || firstVisibleItem == 0) return false
    scrollToTop()
    return true
}

/**
 * The phone and tablet way into a bot match: [openFor] is the case whose picker is unfolded (one at a time),
 * [onToggle] opens or folds a card's picker, and [onStart] starts the match (and folds it).
 */
private class BotRaceEntry(
    val openFor: String?,
    val onToggle: (caseId: String) -> Unit,
    val onStart: (caseId: String, proberId: String) -> Unit,
)

@Composable
private fun DocketGrid(
    uiState: DocketUiState,
    onUiEvent: (DocketUiEvent) -> Unit,
    onCase: (String) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier,
    race: BotRaceEntry?,
) {
    val gridState = rememberLazyGridState()
    TourScroller { id -> scrollToHeader(id, gridState.firstVisibleItemIndex) { gridState.animateScrollToItem(0) } }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        state = gridState,
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) { DocketHeader(uiState, onUiEvent, onCase, windowClass, race) }
        gridBody(uiState, onUiEvent, onCase, highlightSelection = windowClass == AppWindowClass.Expanded, race = race)
    }
}

private fun LazyListScope.listBody(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, onCase: (String) -> Unit, race: BotRaceEntry?) {
    if (uiState.loading || uiState.isEmpty) {
        item(key = "empty") { EmptyNote(uiState, onUiEvent) }
        return
    }
    items(uiState.cases, key = { it.id }) { case ->
        PuzzleCardWithRace(case, selected = false, onClick = { onCase(case.id) }, race = race)
    }
}

private fun LazyGridScope.gridBody(
    uiState: DocketUiState,
    onUiEvent: (DocketUiEvent) -> Unit,
    onCase: (String) -> Unit,
    highlightSelection: Boolean,
    race: BotRaceEntry?,
) {
    if (uiState.loading || uiState.isEmpty) {
        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyNote(uiState, onUiEvent) }
        return
    }
    items(uiState.cases, key = { it.id }) { case ->
        PuzzleCardWithRace(case, selected = highlightSelection && case.id == uiState.selectedCaseId, onClick = { onCase(case.id) }, race = race)
    }
}

/**
 * A puzzle card with, when [race] is offered and the puzzle supports a bot match, its `vs Bot` pill and (while open)
 * the one-column bot picker under it (one column fits a 360 dp phone card and a two-column tablet grid cell alike).
 */
@Composable
private fun PuzzleCardWithRace(case: DocketCaseUi, selected: Boolean, onClick: () -> Unit, race: BotRaceEntry?) {
    val entry = race?.takeIf { case.supportsBotMatch }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PuzzleCard(case, selected, onClick, vsBot = entry?.let { { VsBotPill(case, open = it.openFor == case.id, onClick = { it.onToggle(case.id) }) } })
        if (entry != null && entry.openFor == case.id) BotMatchPicker(case.id, columns = 1, onStartBotRace = entry.onStart)
    }
}

/** Title and solved counter, the Daily Puzzle spotlight and the compact filter bar. */
@Composable
private fun DocketHeader(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, onCase: (String) -> Unit, windowClass: AppWindowClass, race: BotRaceEntry?) {
    val compact = windowClass == AppWindowClass.Compact
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.title_screen_docket),
                style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop.copy(fontSize = 28.sp, lineHeight = 32.sp),
                color = CounterproofColors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            if (!uiState.loading && uiState.totalCount > 0) {
                Text(
                    stringResource(Res.string.docket_solved_count, uiState.solvedCount, uiState.totalCount),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textMuted,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            PageGuideButton(GuidePage.Puzzles)
        }
        uiState.daily?.let { daily ->
            val par = uiState.preview?.takeIf { it.case.id == daily.id }?.parProbes
            val entry = race?.takeIf { daily.supportsBotMatch }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DailyCard(
                    daily,
                    par,
                    selected = !compact && windowClass == AppWindowClass.Expanded && uiState.selectedCaseId == daily.id,
                    onClick = { onCase(daily.id) },
                    vsBot = entry?.let { { VsBotPill(daily, open = it.openFor == daily.id, onClick = { it.onToggle(daily.id) }) } },
                )
                if (entry != null && entry.openFor == daily.id) BotMatchPicker(daily.id, columns = if (compact) 1 else 2, onStartBotRace = entry.onStart)
            }
        }
        FilterBar(uiState, onUiEvent, compact)
    }
}

@Composable
private fun DailyCard(case: DocketCaseUi, par: Int?, selected: Boolean, onClick: () -> Unit, vsBot: (@Composable () -> Unit)? = null) {
    val description = stringResource(Res.string.docket_daily_case)
    val subtitle = listOfNotNull(stringResource(Res.string.docket_difficulty, case.resilience), par?.let { stringResource(Res.string.docket_par, it) }).joinToString(" · ")
    AccentCard(
        modifier = Modifier
            .tourAnchor(TourAnchorId.DocketDaily)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = case.title
                this.selected = selected
            },
        accent = ModeAccents.Amber,
        fill = if (selected) CounterproofColors.bgSelected else CounterproofColors.bgSurface,
        contentPadding = PaddingValues(start = 14.dp, top = 14.dp, end = 18.dp, bottom = 16.dp),
        border = ModeAccents.tint(ModeAccents.Amber, 0.22f),
        wash = ModeAccents.tint(ModeAccents.Amber, 0.10f),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetaPill(stringResource(Res.string.docket_daily_badge), fill = CounterproofColors.warningTint, ink = CounterproofColors.warning, height = 22.dp)
            Text(modeAndFamily(case), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(statusWord(case), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
        }
        Text(case.title, style = CounterproofTypography.titlePhone, color = CounterproofColors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(subtitle, style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            vsBot?.invoke()
        }
    }
}

/** One borderless row of mode pills and, right-aligned (wrapping on phones), the Bug Type / Status / Sort dropdowns. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBar(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit, compact: Boolean) {
    // The tour spotlights the mode pills: the whole row on wide layouts, the visible scroller on phone.
    val modes: @Composable (Modifier) -> Unit = { rowModifier ->
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ClaimFilter.entries.forEach { claim ->
                FilterPill(claimFilterLabel(claim), uiState.filter.claim == claim, onClick = { onUiEvent(DocketUiEvent.ClaimFilterChanged(claim)) })
            }
        }
    }
    val dropdowns: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Dropdowns(uiState, onUiEvent)
        }
    }
    if (compact) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.DocketModes).horizontalScroll(rememberScrollState())) { modes(Modifier) }
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { dropdowns() }
        }
    } else {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            modes(Modifier.tourAnchor(TourAnchorId.DocketModes))
            dropdowns()
        }
    }
}

@Composable
private fun Dropdowns(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit) {
    val f = uiState.filter
    val familyLabel = f.family?.let { id -> uiState.families.firstOrNull { it.id == id }?.label ?: id }
    DropdownPill(
        label = familyLabel ?: stringResource(Res.string.docket_bug_type),
        active = familyLabel != null,
        options = listOf<Pair<String, () -> Unit>>(stringResource(Res.string.docket_filter_all_families) to { onUiEvent(DocketUiEvent.FamilyFilterChanged(null)) }) +
            uiState.families.map { option -> option.label to { onUiEvent(DocketUiEvent.FamilyFilterChanged(option.id)) } },
    )
    val statusLabel = when (f.status) {
        StatusFilter.All -> stringResource(Res.string.docket_status)
        StatusFilter.Open -> stringResource(Res.string.docket_filter_open)
        StatusFilter.Solved -> stringResource(Res.string.docket_filter_solved)
    }
    DropdownPill(
        label = statusLabel,
        active = f.status != StatusFilter.All,
        options = StatusFilter.entries.map { status ->
            stringResource(
                when (status) {
                    StatusFilter.All -> Res.string.docket_status_all
                    StatusFilter.Open -> Res.string.docket_filter_open
                    StatusFilter.Solved -> Res.string.docket_filter_solved
                },
            ) to { onUiEvent(DocketUiEvent.StatusFilterChanged(status)) }
        },
    )
    DropdownPill(
        label = stringResource(
            when (f.sort) {
                DocketSort.Corpus -> Res.string.docket_sort_corpus
                DocketSort.ResilienceAsc -> Res.string.docket_sort_resilience_asc
                DocketSort.ResilienceDesc -> Res.string.docket_sort_resilience_desc
            },
        ),
        active = f.sort != DocketSort.Corpus,
        options = DocketSort.entries.map { sort ->
            stringResource(
                when (sort) {
                    DocketSort.Corpus -> Res.string.docket_sort_menu_default
                    DocketSort.ResilienceAsc -> Res.string.docket_sort_menu_asc
                    DocketSort.ResilienceDesc -> Res.string.docket_sort_menu_desc
                },
            ) to { onUiEvent(DocketUiEvent.SortChanged(sort)) }
        },
    )
    if (f.isFiltering) {
        DropdownLikePill(stringResource(Res.string.docket_clear), onClick = { onUiEvent(DocketUiEvent.ClearFilters) })
    }
}

/** A borderless `#25252C` pill: label in `textSecondary` (primary when a value is active) and a quiet `▾`. */
@Composable
private fun DropdownPill(label: String, active: Boolean, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .height(CounterproofTokens.PillHeightCompact)
                .clip(CircleShape)
                .background(CounterproofColors.bgElevated)
                .clickable(role = Role.DropdownList) { open = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = CounterproofTypography.uiBody, color = if (active) CounterproofColors.textPrimary else CounterproofColors.textSecondary, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text("▾", style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = CounterproofColors.bgElevated,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            options.forEach { (text, action) ->
                DropdownMenuItem(
                    text = { Text(text, style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

@Composable
private fun DropdownLikePill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(CircleShape)
            .background(CounterproofColors.bgHover)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary, maxLines = 1)
    }
}

@Composable
private fun PuzzleCard(case: DocketCaseUi, selected: Boolean, onClick: () -> Unit, vsBot: (@Composable () -> Unit)? = null) {
    val description = stringResource(Res.string.docket_puzzle_cd, case.title)
    val solvedWord = stringResource(Res.string.docket_status_solved)
    val unsolvedWord = stringResource(Res.string.docket_status_open)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CounterproofTokens.CardRadius))
            .background(if (selected) CounterproofColors.bgSelected else CounterproofColors.bgSurface)
            .border(1.dp, CounterproofColors.borderSubtle, RoundedCornerShape(CounterproofTokens.CardRadius))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = if (case.closed) solvedWord else unsolvedWord
                this.selected = selected
            }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(case.title, style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeBadge(case.claim)
            Text(case.familyLabel, style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            vsBot?.invoke()
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            DifficultyBadge(case.resilience)
            Spacer(Modifier.weight(1f))
            if (case.closed) {
                val text = case.bestEfficiency?.let { stringResource(Res.string.docket_solved_badge, it) } ?: stringResource(Res.string.docket_solved_plain)
                MetaPill(text, fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved, height = 24.dp)
            } else {
                Text(unsolvedWord, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EmptyNote(uiState: DocketUiState, onUiEvent: (DocketUiEvent) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val text = when {
            uiState.loading -> stringResource(Res.string.docket_loading)
            uiState.totalCount == 0 -> stringResource(Res.string.docket_installing)
            else -> stringResource(Res.string.docket_empty)
        }
        Text(text, style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
        if (!uiState.loading && uiState.totalCount > 0 && uiState.filter.isFiltering) {
            TonalPillButton(stringResource(Res.string.docket_clear_filters), onClick = { onUiEvent(DocketUiEvent.ClearFilters) }, height = 40.dp)
        }
    }
}

/** The Expanded preview pane: mode, title, stat pills, spec, included code, `Start Puzzle` and the Match vs Bot picker. */
@Composable
private fun PreviewPane(
    preview: DocketPreviewUi?,
    onOpen: (String) -> Unit,
    onStartBotRace: (caseId: String, proberId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(Res.string.docket_preview_description)
    Column(
        modifier
            .semantics { contentDescription = description }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (preview == null) {
            Text(stringResource(Res.string.docket_preview_none), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
            return@Column
        }
        val case = preview.case
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (case.isDaily) MetaPill(stringResource(Res.string.docket_daily_badge), fill = CounterproofColors.warningTint, ink = CounterproofColors.warning, height = 22.dp)
            Text(modeAndFamily(case), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
        }
        Text(case.title, style = CounterproofTypography.titleDesktop.copy(fontSize = 28.sp, lineHeight = 32.sp), color = CounterproofColors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DifficultyBadge(case.resilience, height = 30.dp)
            preview.parProbes?.let { MetaPill(stringResource(Res.string.docket_par, it), ink = CounterproofColors.textPrimary, height = 30.dp) }
            MetaPill(statusWord(case), ink = if (case.closed) CounterproofColors.solved else CounterproofColors.textSecondary, height = 30.dp)
        }
        if (preview.loading) {
            Text(stringResource(Res.string.docket_preview_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        } else {
            if (preview.statement.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Overline(stringResource(Res.string.docket_what_it_should_do))
                Text(preview.statement, style = CounterproofTypography.bodySpecDesktop, color = CounterproofColors.textPrimary)
            }
            if (preview.lanes.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Overline(stringResource(Res.string.docket_code_included))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    preview.lanes.forEachIndexed { i, lane -> CodeRow(i, lane, case.claim, solved = case.closed) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        PrimaryPillButton(
            stringResource(Res.string.docket_start_puzzle),
            onClick = { onOpen(case.id) },
            modifier = Modifier.fillMaxWidth(),
            height = 46.dp,
        )
        if (case.supportsBotMatch) {
            RaceSection(case.id, onStartBotRace, Modifier.padding(top = 8.dp).dividerTop().padding(top = 20.dp))
        }
    }
}

/**
 * One included piece of code: a coloured dot, its name, and whether it is visible, hidden until solved or ruled out.
 * A [solved] puzzle has unlocked its hidden code (Expected), so it reads Visible with no lock.
 */
@Composable
private fun CodeRow(index: Int, lane: DocketLaneUi, claim: ClaimKind, solved: Boolean) {
    val name = codeName(index, lane, claim)
    val locked = lane.sealed && !solved
    val shown = if (locked) stringResource(Res.string.solve_option_hidden, name) else name
    val state = when {
        lane.struck -> stringResource(Res.string.docket_lane_struck)
        locked -> stringResource(Res.string.docket_code_state_hidden)
        else -> stringResource(Res.string.docket_code_state_visible)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgElevated)
            .semantics(mergeDescendants = true) {
                contentDescription = "Code $name"
                stateDescription = state
            }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val dot = when {
            lane.struck -> CounterproofColors.textSecondary
            lane.sealed || lane.role == LaneRole.REFERENCE -> CounterproofColors.expectedAccent
            else -> CounterproofColors.buggyAccent
        }
        StatusDot(dot)
        Text(
            shown,
            style = CounterproofTypography.uiBody.copy(textDecoration = if (lane.struck) TextDecoration.LineThrough else null),
            color = if (lane.struck) CounterproofColors.textSecondary else CounterproofColors.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(state, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
    }
}

/**
 * `Match vs Bot`: the four local bots as a grid of pills ([columns] per row: two in the preview pane, one on a phone
 * card) and a tonal `Play <bot>` (turn-based).
 */
@Composable
private fun RaceSection(caseId: String, onStartBotRace: (caseId: String, proberId: String) -> Unit, modifier: Modifier = Modifier, columns: Int = 2) {
    var selectedId by rememberSaveable { mutableStateOf(DEFAULT_RACE_PROBER) }
    val selected = RaceBots.all.firstOrNull { it.id == selectedId } ?: RaceBots.all[1]
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.menu_race), style = CounterproofTypography.uiLabel.copy(fontSize = 14.sp), color = CounterproofColors.textPrimary)
            Text(stringResource(Res.string.docket_race_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        }
        RaceBots.all.chunked(columns.coerceAtLeast(1)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { bot -> BotPill(bot, bot.id == selected.id, Modifier.weight(1f)) { selectedId = bot.id } }
            }
        }
        TonalPillButton(
            stringResource(Res.string.docket_race_bot, selected.name),
            onClick = { onStartBotRace(caseId, selected.id) },
            modifier = Modifier.fillMaxWidth(),
            height = 44.dp,
        )
    }
}

/**
 * The phone and tablet bot picker unfolded under a card by its `vs Bot` pill: the same four bots and `Play <bot>` as the
 * Desktop preview pane, on a quiet surface card.
 */
@Composable
private fun BotMatchPicker(caseId: String, columns: Int, onStartBotRace: (caseId: String, proberId: String) -> Unit) {
    val shape = RoundedCornerShape(CounterproofTokens.CardRadius)
    RaceSection(
        caseId,
        onStartBotRace,
        Modifier
            .clip(shape)
            .background(CounterproofColors.bgSurface)
            .border(1.dp, CounterproofColors.borderSubtle, shape)
            .testTag(DocketTags.BOT_PICKER)
            .padding(14.dp),
        columns = columns,
    )
}

/** A compact tonal `vs Bot` pill on a card: unfolds (or folds, while [open]) the bot picker under it. */
@Composable
private fun VsBotPill(case: DocketCaseUi, open: Boolean, onClick: () -> Unit) {
    val description = stringResource(Res.string.docket_vs_bot_cd, case.title)
    val openState = stringResource(if (open) Res.string.docket_vs_bot_open else Res.string.docket_vs_bot_closed)
    Box(
        Modifier
            .heightIn(min = 28.dp)
            .clip(CircleShape)
            .background(if (open) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .then(if (open) Modifier.border(CounterproofTokens.SelectionRing, CounterproofColors.buggyAccent, CircleShape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                stateDescription = openState
            }
            .testTag(DocketTags.vsBot(case.id))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(Res.string.docket_vs_bot), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
    }
}

@Composable
private fun BotPill(bot: RaceBotUi, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(42.dp)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .then(if (selected) Modifier.border(CounterproofTokens.SelectionRing, CounterproofColors.buggyAccent, CircleShape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(Res.string.bot_with_rating, bot.name, bot.rating), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary, maxLines = 1)
    }
}

@Composable
private fun codeName(index: Int, lane: DocketLaneUi, claim: ClaimKind): String = when {
    lane.role == LaneRole.SUSPECT -> stringResource(Res.string.solve_buggy_code)
    lane.role == LaneRole.REFERENCE -> stringResource(Res.string.solve_expected)
    lane.role == LaneRole.REVISION || claim == ClaimKind.LINEAGE -> versionLabel(index)
    else -> stringResource(Res.string.option_letter, ('A' + index).toString())
}

@Composable
private fun claimFilterLabel(claim: ClaimFilter): String = stringResource(
    when (claim) {
        ClaimFilter.All -> Res.string.docket_mode_all
        ClaimFilter.Refute -> Res.string.mode_find_bug
        ClaimFilter.Arbitrate -> Res.string.mode_compare_pill
        ClaimFilter.Stress -> Res.string.mode_stress
        ClaimFilter.Lineage -> Res.string.mode_versions_pill
    },
)

/** The mode's locked accent: Find the Bug amber, Compare sky, Stress Test coral, Versions violet. */
private fun modeAccent(claim: ClaimKind): Color = when (claim) {
    ClaimKind.ARBITRATE -> ModeAccents.Sky
    ClaimKind.STRESS -> ModeAccents.Coral
    ClaimKind.LINEAGE -> ModeAccents.Violet
    else -> ModeAccents.Amber
}

/** A tier-1 mode badge (`Find the Bug`, `Compare`, …) on a 14% tint of its mode accent. */
@Composable
private fun ModeBadge(claim: ClaimKind) {
    val accent = modeAccent(claim)
    MetaPill(stringResource(modeName(claim)), fill = ModeAccents.tint(accent), ink = accent, height = 22.dp)
}

/** The difficulty badge, banded: `< 950` mint, `950–1199` amber, `1200+` coral. */
@Composable
private fun DifficultyBadge(resilience: Int, height: Dp = 24.dp) {
    val accent = ModeAccents.forDifficulty(resilience)
    MetaPill(stringResource(Res.string.docket_difficulty, resilience), fill = ModeAccents.tint(accent, 0.12f), ink = accent, height = height)
}

/** `Find the Bug · Greedy`. */
@Composable
private fun modeAndFamily(case: DocketCaseUi): String = stringResource(modeName(case.claim)) + " · " + case.familyLabel

@Composable
private fun statusWord(case: DocketCaseUi): String = stringResource(if (case.closed) Res.string.docket_status_solved else Res.string.docket_status_open)

@Preview
@Composable
private fun DocketScreenCompactPreview() {
    CounterproofPreviewTheme {
        DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun DocketScreenExpandedPreview() {
    CounterproofPreviewTheme {
        DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "11-docket")
@Composable
private fun DocketStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
