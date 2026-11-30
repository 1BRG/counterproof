package dev.counterproof.app.presentation.components.rulings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.rulings_complete_title
import dev.counterproof.app.generated.resources.rulings_consensus_body
import dev.counterproof.app.generated.resources.rulings_consensus_note
import dev.counterproof.app.generated.resources.rulings_consensus_resume
import dev.counterproof.app.generated.resources.rulings_consensus_title
import dev.counterproof.app.generated.resources.rulings_disagreement_position
import dev.counterproof.app.generated.resources.rulings_fuzz_pause
import dev.counterproof.app.generated.resources.rulings_fuzz_start
import dev.counterproof.app.generated.resources.rulings_paused
import dev.counterproof.app.generated.resources.rulings_reset
import dev.counterproof.app.generated.resources.rulings_survivors
import dev.counterproof.app.generated.resources.rulings_truth
import dev.counterproof.app.generated.resources.rulings_truth_matched
import dev.counterproof.app.generated.resources.rulings_waiting
import dev.counterproof.app.presentation.components.studio.AccentCard
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import org.jetbrains.compose.resources.stringResource

/** Test tag of the focusable deck (keys A, D, W, S). */
const val RULING_DECK_TAG = "ruling_deck"

/** Test tag of the "All options agreed" consensus card. */
const val RULING_CONSENSUS_TAG = "ruling_consensus"

/**
 * A search that ran and found nothing to vote on: [inputs] (already formatted, `12,480`) tried across
 * [implementations] options with no disagreement and no guard violation. [canResume] offers to keep searching (the
 * search was paused, not finished).
 */
data class RulingConsensusUi(val inputs: String, val implementations: Int, val canResume: Boolean)

/** The key a ruling deck maps to a decision for a card with [blocks] blocks, or null (blueprint Section 1.3). */
fun rulingDecisionForKey(key: Key, blocks: Int): ArbitrateDecision? = when (key) {
    Key.A -> if (blocks >= 1) ArbitrateDecision.Block(0) else null
    Key.D -> if (blocks >= 2) ArbitrateDecision.Block(1) else null
    Key.W -> ArbitrateDecision.BothAcceptable
    Key.S -> ArbitrateDecision.Neither(null)
    else -> null
}

/**
 * The vote deck (blueprint Sections 1.3 and 7.2): the front [RulingCard] over a `bgSelected` peek strip (92% wide,
 * 6 dp below) while more disagreements wait. Keys on the focused deck: A left block, D right block, W both valid,
 * S neither (ignored while the expected-output field has focus). With no card it shows the search state and a tonal
 * Start / Pause; once voting is complete ([summary]) a summary card with an inset mint bar, the options still in, the
 * revealed answer key (closed bundled puzzles only) and Reset. Exporting the tests is the screen footer's single
 * primary action, so [onDistill] is kept only for callers of the earlier deck.
 *
 * [rejections] counts decisions the ViewModel refused: a new value brings a sent-off card back. With no card and a
 * [consensus] (the search ran and every option agreed), an editorial "All options agreed" card replaces both the
 * waiting state and the bare voting summary.
 */
@Composable
fun RulingDeck(
    cards: List<RulingCardUi>,
    lanes: List<RulingLaneUi>,
    onDecide: (classId: Int, decision: ArbitrateDecision) -> Unit,
    modifier: Modifier = Modifier,
    fuzzing: Boolean = false,
    summary: ArbitrationSummaryUi? = null,
    onToggleFuzz: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onDistill: () -> Unit = {},
    onReset: () -> Unit = {},
    reduceMotion: Boolean = false,
    enabled: Boolean = true,
    rejections: Int = 0,
    autoFocus: Boolean = true,
    idleNote: String? = null,
    consensus: RulingConsensusUi? = null,
) {
    val front = cards.firstOrNull()
    val decide by rememberUpdatedState(onDecide)
    val focus = remember { FocusRequester() }
    var typing by remember { mutableStateOf(false) }
    val swipe = rememberRulingSwipeState(front?.classId to rejections, reduceMotion)
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        modifier
            .testTag(RULING_DECK_TAG)
            .semantics {
                contentDescription = "Vote deck"
                stateDescription = when {
                    front == null && consensus != null -> "All options agreed"
                    summary != null -> "Voting complete"
                    front == null -> if (fuzzing) "Fuzzing" else "Paused"
                    else -> "${cards.size} open " + if (cards.size == 1) "class" else "classes"
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || typing || !enabled) return@onPreviewKeyEvent false
                if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return@onPreviewKeyEvent false
                val card = front ?: return@onPreviewKeyEvent false
                if (summary != null) return@onPreviewKeyEvent false
                val decision = rulingDecisionForKey(event.key, card.blocks.size) ?: return@onPreviewKeyEvent false
                swipe.commit(decision) { decide(card.classId, it) }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        when {
            front == null && consensus != null -> ConsensusCard(consensus, onToggleFuzz, onReset = if (summary != null) onReset else null)

            summary != null -> CompleteCard(summary, lanes, onReset)

            front == null -> Waiting(fuzzing, onToggleFuzz, idleNote)

            else -> Box(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                // The stacked deck: one bgSelected peek strip, 92% wide, 6 dp below the front card.
                if (cards.size > 1) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .padding(horizontal = 14.dp)
                            .offset(y = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CounterproofColors.bgSelected),
                    )
                }
                key(front.classId, rejections) {
                    RulingCard(
                        card = front,
                        lanes = lanes,
                        onDecide = { decide(front.classId, it) },
                        swipe = swipe,
                        enabled = enabled,
                        onTypingChanged = { typing = it },
                        position = stringResource(Res.string.rulings_disagreement_position, 1, cards.size),
                    )
                }
            }
        }
    }
}

@Composable
private fun Waiting(fuzzing: Boolean, onToggleFuzz: () -> Unit, note: String?) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Text(
            note ?: stringResource(if (fuzzing) Res.string.rulings_waiting else Res.string.rulings_paused),
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textSecondary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        TonalPillButton(stringResource(if (fuzzing) Res.string.rulings_fuzz_pause else Res.string.rulings_fuzz_start), onClick = onToggleFuzz, height = 40.dp)
    }
}

/** "All options agreed": N inputs across K implementations, 0 disagreements, 0 guard violations, and what that means. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsensusCard(consensus: RulingConsensusUi, onToggleFuzz: () -> Unit, onReset: (() -> Unit)?) {
    AccentCard(
        modifier = Modifier.testTag(RULING_CONSENSUS_TAG).semantics(mergeDescendants = true) { contentDescription = "All options agreed" },
        accent = ModeAccents.Mint,
        border = ModeAccents.tint(ModeAccents.Mint, ModeAccents.BORDER_ALPHA),
        contentPadding = PaddingValues(start = 14.dp, top = 16.dp, end = 18.dp, bottom = 18.dp),
    ) {
        Text(stringResource(Res.string.rulings_consensus_title), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        Text(
            stringResource(Res.string.rulings_consensus_body, consensus.inputs, consensus.implementations),
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textPrimary,
        )
        Text(stringResource(Res.string.rulings_consensus_note), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
        if (consensus.canResume || onReset != null) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (consensus.canResume) TonalPillButton(stringResource(Res.string.rulings_consensus_resume), onClick = onToggleFuzz, height = 40.dp)
                if (onReset != null) TonalPillButton(stringResource(Res.string.rulings_reset), onClick = onReset, height = 40.dp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompleteCard(summary: ArbitrationSummaryUi, lanes: List<RulingLaneUi>, onReset: () -> Unit) {
    AccentCard(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "Voting complete" },
        accent = CounterproofColors.solved,
        contentPadding = PaddingValues(start = 14.dp, top = 16.dp, end = 18.dp, bottom = 18.dp),
    ) {
        Text(stringResource(Res.string.rulings_complete_title), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        Text(stringResource(Res.string.rulings_survivors, summary.rulings, summary.openClauses), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            summary.survivors.forEach { LaneChip(it, lanes.firstOrNull { l -> l.index == it }) }
        }
        summary.truthLanes?.let { truth ->
            Text(
                stringResource(Res.string.rulings_truth, truth.map { optionName(it) }.joinToString(", ")),
                style = CounterproofTypography.uiBody,
                color = CounterproofColors.textPrimary,
            )
            if (summary.judged > 0) {
                Text(stringResource(Res.string.rulings_truth_matched, summary.matched, summary.judged), style = CounterproofTypography.uiCaption, color = CounterproofColors.solved)
            }
        }
        TonalPillButton(stringResource(Res.string.rulings_reset), onClick = onReset, height = 40.dp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Preview
@Composable
private fun RulingDeckPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.fillMaxSize().background(CounterproofColors.bgRail).padding(16.dp)) {
            RulingDeck(
                cards = listOf(RulingsPreviewCards.touching, RulingsPreviewCards.majorityWrong, RulingsPreviewCards.threeBlocks),
                lanes = RulingsPreviewCards.lanes,
                onDecide = { _, _ -> },
                autoFocus = false,
            )
        }
    }
}

@Preview
@Composable
private fun RulingDeckCompletePreview() {
    CounterproofPreviewTheme {
        Box(Modifier.fillMaxSize().background(CounterproofColors.bgRail).padding(16.dp)) {
            RulingDeck(
                cards = emptyList(),
                lanes = RulingsPreviewCards.lanes.map { it.copy(struck = it.index >= 2, truthCorrect = it.index < 2) },
                onDecide = { _, _ -> },
                summary = ArbitrationSummaryUi(survivors = listOf(0, 1), rulings = 3, openClauses = 1, truthLanes = listOf(0, 1), matched = 2, judged = 2),
                autoFocus = false,
            )
        }
    }
}
