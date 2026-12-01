package dev.counterproof.app.presentation.screens.bout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bout_bot_tries
import dev.counterproof.app.generated.resources.bout_done
import dev.counterproof.app.generated.resources.bout_forfeit
import dev.counterproof.app.generated.resources.bout_latest_move
import dev.counterproof.app.generated.resources.bout_loading
import dev.counterproof.app.generated.resources.bout_open_debrief
import dev.counterproof.app.generated.resources.bout_result_draw
import dev.counterproof.app.generated.resources.bout_result_probes
import dev.counterproof.app.generated.resources.bout_result_rigor
import dev.counterproof.app.generated.resources.bout_revealed
import dev.counterproof.app.generated.resources.bout_status_exhausted
import dev.counterproof.app.generated.resources.bout_status_probing
import dev.counterproof.app.generated.resources.bout_status_split
import dev.counterproof.app.generated.resources.bout_title
import dev.counterproof.app.generated.resources.bout_turn
import dev.counterproof.app.generated.resources.bout_won_bot
import dev.counterproof.app.generated.resources.bout_won_you
import dev.counterproof.app.generated.resources.bout_your_turn
import dev.counterproof.app.generated.resources.bout_your_turn_first
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.AccentCard
import dev.counterproof.app.presentation.components.studio.ClosenessBar
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** The pushed Bout route: Back and Done go to [onBack] (after a forfeit when needed); View Results to [onOpenDebrief]. */
@Composable
fun BoutScreen(
    viewModel: BoutViewModel,
    onBack: () -> Unit,
    onOpenDebrief: (sessionId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    val openDebrief by rememberUpdatedState(onOpenDebrief)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                BoutEffect.Close -> back()
                is BoutEffect.OpenDebrief -> openDebrief(effect.sessionId)
                is BoutEffect.Message -> AppGlobalUiState.showUiMessage(UiMessage.Message(effect.text))
            }
        }
    }
    BoutScreen(uiState = uiState, onUiEvent = viewModel::onUiEvent, windowClass = LocalAppWindowClass.current, modifier = modifier.fillMaxSize())
}

/**
 * Pure overload for `@Preview` and headless UI tests: the Solve workspace (`BenchScreen`) with the Match vs Bot HUD
 * ([OpponentStrip]) above the tries (blueprint Section 7.1).
 */
@Composable
fun BoutScreen(
    uiState: BoutUiState,
    onUiEvent: (BoutUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val opponent = uiState.opponent
    val case = uiState.bench.case
    if (uiState.loading || uiState.error != null || opponent == null || case == null) {
        StudioPushedScaffold(
            title = opponent?.displayName?.let { stringResource(Res.string.bout_title, it) } ?: "",
            onBack = { onUiEvent(BoutUiEvent.Back) },
            backLabel = stringResource(Res.string.solve_back),
            windowClass = windowClass,
            modifier = modifier,
        ) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                Text(uiState.error ?: stringResource(Res.string.bout_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
            }
        }
        return
    }
    BenchScreen(
        uiState = uiState.bench,
        onUiEvent = { onUiEvent(BoutUiEvent.Bench(it)) },
        windowClass = windowClass,
        modifier = modifier,
        title = stringResource(Res.string.bout_title, opponent.displayName) + " · " + case.title,
        onBack = { onUiEvent(BoutUiEvent.Back) },
        dockHeader = { OpponentStrip(uiState, opponent, onUiEvent, compact = windowClass == AppWindowClass.Compact) },
        // Settled: the result card's Done is the one warm-white CTA.
        demotePrimaryCta = uiState.result != null,
    )
}

/**
 * The Match vs Bot HUD (turn-based): the bot's name and rating, `Turn N · M tries` and a tonal Forfeit; a bounded
 * [ClosenessBar] of its best revealed try; `Latest move: …` after each bot turn (`Your turn · …` before its first).
 * Once settled, the result card with an inset bar (mint when you win, coral when the bot wins, amber on a draw), the
 * serif headline, tries and the rating change, `View Results` and `Done`.
 *
 * [compact] (phone) folds the HUD into one 44 dp bar ([CompactOpponentBar]) so the input stage keeps its room.
 */
@Composable
fun OpponentStrip(uiState: BoutUiState, opponent: BoutOpponentUi, onUiEvent: (BoutUiEvent) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val status = stringResource(
        when {
            opponent.split -> Res.string.bout_status_split
            opponent.done -> Res.string.bout_status_exhausted
            else -> Res.string.bout_status_probing
        },
    )
    val percent = "${(opponent.bestProximity * 100).roundToInt()}%"
    val revealed = stringResource(Res.string.bout_revealed, opponent.revealedProbes, percent)
    val turn = stringResource(Res.string.bout_turn, uiState.turn)
    val caption = listOfNotNull(
        opponent.lastNote?.let { stringResource(Res.string.bout_latest_move, it) },
        status.takeIf { opponent.split || opponent.done },
        stringResource(if (opponent.lastNote == null) Res.string.bout_your_turn_first else Res.string.bout_your_turn).takeIf { uiState.yourTurn },
    ).joinToString(" · ")
    if (compact) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactOpponentBar(uiState, opponent, onUiEvent, summary = "${opponent.displayName} $status · $turn · $revealed", caption = caption, percent = percent, turn = turn)
            uiState.result?.let { ResultCard(it, opponent, uiState.canOpenDebrief, onUiEvent) }
        }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .tourAnchor(TourAnchorId.BoutOpponent)
                .clip(RoundedCornerShape(14.dp))
                .background(CounterproofColors.bgSurface)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Opponent"
                            stateDescription = "${opponent.displayName} $status · $turn · $revealed"
                            liveRegion = LiveRegionMode.Polite
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(opponent.displayName, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    Text(opponent.rigor.toString(), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "$turn · " + stringResource(Res.string.bout_bot_tries, opponent.revealedProbes),
                        style = CounterproofTypography.uiCaption,
                        color = CounterproofColors.textSecondary,
                        maxLines = 1,
                    )
                }
                if (uiState.canForfeit) {
                    Spacer(Modifier.width(10.dp))
                    TonalPillButton(stringResource(Res.string.bout_forfeit), onClick = { onUiEvent(BoutUiEvent.Forfeit) }, height = 32.dp)
                }
            }
            ClosenessBar(
                fraction = opponent.bestProximity.coerceIn(0f, 1f),
                contentDescription = "Opponent proximity",
                stateDescription = percent,
            )
            if (caption.isNotEmpty()) {
                Text(caption, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        uiState.result?.let { ResultCard(it, opponent, uiState.canOpenDebrief, onUiEvent) }
    }
}

/**
 * Phone: the whole Match vs Bot HUD on one 44 dp bar: the bot's name and rating, a short inline [ClosenessBar] of its
 * best try, `Turn N · M tries` (warm while it is your turn) and a compact Forfeit. The latest-move caption is not drawn
 * here (it would cost the input stage a row) but stays in the strip's spoken state.
 */
@Composable
private fun CompactOpponentBar(
    uiState: BoutUiState,
    opponent: BoutOpponentUi,
    onUiEvent: (BoutUiEvent) -> Unit,
    summary: String,
    caption: String,
    percent: String,
    turn: String,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(COMPACT_BAR_HEIGHT)
            .tourAnchor(TourAnchorId.BoutOpponent)
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgSurface)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Opponent"
                    stateDescription = if (caption.isEmpty()) summary else "$summary · $caption"
                    liveRegion = LiveRegionMode.Polite
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                opponent.displayName,
                style = CounterproofTypography.uiLabel,
                color = CounterproofColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(6.dp))
            Text(opponent.rigor.toString(), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ClosenessBar(
                fraction = opponent.bestProximity.coerceIn(0f, 1f),
                contentDescription = "Opponent proximity",
                stateDescription = percent,
                modifier = Modifier.width(COMPACT_BAR_GAUGE_WIDTH),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "$turn · " + stringResource(Res.string.bout_bot_tries, opponent.revealedProbes),
                style = CounterproofTypography.uiCaption,
                color = if (uiState.yourTurn) CounterproofColors.closenessWarm else CounterproofColors.textSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (uiState.canForfeit) {
            Spacer(Modifier.width(8.dp))
            TonalPillButton(stringResource(Res.string.bout_forfeit), onClick = { onUiEvent(BoutUiEvent.Forfeit) }, height = 32.dp, horizontalPadding = 12.dp)
        }
    }
}

private val COMPACT_BAR_HEIGHT = 44.dp
private val COMPACT_BAR_GAUGE_WIDTH = 28.dp

@Composable
private fun ResultCard(result: BoutResultUi, opponent: BoutOpponentUi, canOpenDebrief: Boolean, onUiEvent: (BoutUiEvent) -> Unit) {
    val headline = when (result.winner) {
        BoutWinner.Human -> stringResource(Res.string.bout_won_you, result.humanProbes)
        BoutWinner.Prober -> stringResource(Res.string.bout_won_bot, opponent.displayName, result.proberProbes)
        BoutWinner.Draw -> stringResource(Res.string.bout_result_draw)
    }
    val accent: Color = when (result.winner) {
        BoutWinner.Human -> CounterproofColors.solved
        BoutWinner.Prober -> CounterproofColors.closenessHot
        BoutWinner.Draw -> CounterproofColors.warning
    }
    val probes = stringResource(Res.string.bout_result_probes, result.humanProbes, opponent.displayName, result.proberProbes)
    val before = result.ratingBefore
    val after = result.ratingAfter
    val rating = if (before != null && after != null) stringResource(Res.string.bout_result_rigor, before, after) else null
    val delta = if (before != null && after != null) after - before else null
    AccentCard(
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Match result"
            stateDescription = listOfNotNull(headline, probes, rating).joinToString(" · ")
            liveRegion = LiveRegionMode.Polite
        },
        accent = accent,
        contentPadding = PaddingValues(start = 14.dp, top = 14.dp, end = 16.dp, bottom = 16.dp),
    ) {
        Text(headline, style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        Text(
            buildAnnotatedString {
                append(probes)
                if (rating != null) {
                    append(" · ")
                    append(rating)
                }
                if (delta != null && delta != 0) {
                    append(" ")
                    withStyle(SpanStyle(color = if (delta > 0) CounterproofColors.solved else CounterproofColors.closenessHot, fontWeight = FontWeight.SemiBold)) {
                        append(if (delta > 0) "+$delta" else "$delta")
                    }
                }
            },
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.textSecondary,
            maxLines = 2,
        )
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalPillButton(stringResource(Res.string.bout_open_debrief), onClick = { onUiEvent(BoutUiEvent.OpenDebrief) }, enabled = canOpenDebrief, height = 40.dp)
            PrimaryPillButton(stringResource(Res.string.bout_done), onClick = { onUiEvent(BoutUiEvent.Back) }, height = 40.dp)
        }
    }
}

@Preview
@Composable
private fun BoutScreenLivePreview() {
    CounterproofPreviewTheme {
        BoutScreen(uiState = BoutPreviewData.live, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun BoutScreenWonPreview() {
    CounterproofPreviewTheme {
        BoutScreen(uiState = BoutPreviewData.won, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun BoutScreenExpandedPreview() {
    CounterproofPreviewTheme {
        BoutScreen(uiState = BoutPreviewData.lost, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@Composable
private fun OpponentStripPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.background(CounterproofColors.bgRail).padding(16.dp)) {
            OpponentStrip(BoutPreviewData.won, BoutPreviewData.won.opponent!!, onUiEvent = {})
        }
    }
}
