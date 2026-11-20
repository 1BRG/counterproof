package dev.counterproof.app.presentation.screens.bout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bout_forfeit
import dev.counterproof.app.generated.resources.bout_leave
import dev.counterproof.app.generated.resources.bout_loading
import dev.counterproof.app.generated.resources.bout_open_debrief
import dev.counterproof.app.generated.resources.bout_opponent
import dev.counterproof.app.generated.resources.bout_result_draw
import dev.counterproof.app.generated.resources.bout_result_human
import dev.counterproof.app.generated.resources.bout_result_prober
import dev.counterproof.app.generated.resources.bout_result_probes
import dev.counterproof.app.generated.resources.bout_result_rigor
import dev.counterproof.app.generated.resources.bout_revealed
import dev.counterproof.app.generated.resources.bout_status_exhausted
import dev.counterproof.app.generated.resources.bout_status_probing
import dev.counterproof.app.generated.resources.bout_status_split
import dev.counterproof.app.generated.resources.bout_title
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** The pushed Bout route: Back and Leave go to [onBack] (after a forfeit when needed); Debrief to [onOpenDebrief]. */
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
 * Pure overload for `@Preview` and headless UI tests: `BenchScreen`'s content with the opponent strip above the
 * probe history (blueprint Section 7.1).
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
        ScreenWithToolbar(
            modifier = modifier,
            title = opponent?.displayName?.let { stringResource(Res.string.bout_title, it) } ?: "",
            navigationIcon = UiRes.drawable.ic_back,
            onNavigationIconClick = { onUiEvent(BoutUiEvent.Back) },
        ) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                MonoText(uiState.error ?: stringResource(Res.string.bout_loading), style = MonoType.caption)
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
        dockHeader = { OpponentStrip(uiState, opponent, onUiEvent) },
    )
}

/**
 * The opponent above the history: name and rigor, a proximity bar of its best revealed probe, how many probes it has
 * shown and why it tried the last one, Forfeit while the race is on, and the result once it is settled.
 */
@Composable
fun OpponentStrip(uiState: BoutUiState, opponent: BoutOpponentUi, onUiEvent: (BoutUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val status = stringResource(
        when {
            opponent.split -> Res.string.bout_status_split
            opponent.done -> Res.string.bout_status_exhausted
            else -> Res.string.bout_status_probing
        },
    )
    val revealed = stringResource(Res.string.bout_revealed, opponent.revealedProbes, "${(opponent.bestProximity * 100).roundToInt()}%")
    Column(
        modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = "Opponent"
                    stateDescription = "${opponent.displayName} $status · $revealed"
                    liveRegion = LiveRegionMode.Polite
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MonoText(
                stringResource(Res.string.bout_opponent, opponent.displayName, opponent.rigor),
                modifier = Modifier.weight(1f),
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                maxLines = 1,
            )
            MonoText(status, style = MonoType.caption, color = if (opponent.split) BenchTokens.Signal else BenchTokens.TextMuted, maxLines = 1)
        }
        ProximityBar(opponent.bestProximity, opponent.split)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoText(
                listOfNotNull(revealed, opponent.lastNote).joinToString(" · "),
                modifier = Modifier.weight(1f),
                style = MonoType.caption,
                maxLines = 1,
            )
            if (uiState.canForfeit) {
                TextButton(onClick = { onUiEvent(BoutUiEvent.Forfeit) }, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                    Text(stringResource(Res.string.bout_forfeit), style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
                }
            }
        }
        uiState.result?.let { ResultBlock(it, opponent, uiState.canOpenDebrief, onUiEvent) }
    }
}

/** The best revealed proximity as a plain filled bar (Signal once the prober split). */
@Composable
private fun ProximityBar(value: Float, split: Boolean) {
    val fraction = value.coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(BenchTokens.GaugeTrack)
            .semantics {
                contentDescription = "Opponent proximity"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            },
    ) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(if (split) BenchTokens.Signal else BenchTokens.GaugeFill))
        }
    }
}

@Composable
private fun ResultBlock(result: BoutResultUi, opponent: BoutOpponentUi, canOpenDebrief: Boolean, onUiEvent: (BoutUiEvent) -> Unit) {
    val headline = when (result.winner) {
        BoutWinner.Human -> stringResource(Res.string.bout_result_human)
        BoutWinner.Prober -> stringResource(Res.string.bout_result_prober, opponent.displayName)
        BoutWinner.Draw -> stringResource(Res.string.bout_result_draw)
    }
    val probes = stringResource(Res.string.bout_result_probes, result.humanProbes, opponent.displayName, result.proberProbes)
    val rigor = if (result.ratingBefore != null && result.ratingAfter != null) stringResource(Res.string.bout_result_rigor, result.ratingBefore, result.ratingAfter) else null
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "Bout result"
                stateDescription = listOfNotNull(headline, probes, rigor).joinToString(" · ")
                liveRegion = LiveRegionMode.Polite
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MonoText(headline, style = MonoType.value, color = if (result.winner == BoutWinner.Human) BenchTokens.Signal else BenchTokens.TextPrimary)
        MonoText(listOfNotNull(probes, rigor).joinToString(" · "), style = MonoType.caption, maxLines = 2)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { onUiEvent(BoutUiEvent.OpenDebrief) }, enabled = canOpenDebrief, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
            Text(stringResource(Res.string.bout_open_debrief), style = MonoType.caption, color = if (canOpenDebrief) BenchTokens.TextPrimary else BenchTokens.TextMuted)
        }
        OutlinedButton(onClick = { onUiEvent(BoutUiEvent.Back) }, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
            Text(stringResource(Res.string.bout_leave), style = MonoType.caption, color = BenchTokens.TextPrimary)
        }
    }
}

@Preview
@Composable
private fun BoutScreenLivePreview() {
    AppTheme(isDarkMode = true) {
        BoutScreen(uiState = BoutPreviewData.live, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun BoutScreenWonPreview() {
    AppTheme(isDarkMode = true) {
        BoutScreen(uiState = BoutPreviewData.won, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun BoutScreenExpandedPreview() {
    AppTheme(isDarkMode = true) {
        BoutScreen(uiState = BoutPreviewData.lost, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
