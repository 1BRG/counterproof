package dev.counterproof.app.presentation.components.rulings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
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
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.rulings_complete_title
import dev.counterproof.app.generated.resources.rulings_distill
import dev.counterproof.app.generated.resources.rulings_fuzz_pause
import dev.counterproof.app.generated.resources.rulings_fuzz_start
import dev.counterproof.app.generated.resources.rulings_paused
import dev.counterproof.app.generated.resources.rulings_reset
import dev.counterproof.app.generated.resources.rulings_survivors
import dev.counterproof.app.generated.resources.rulings_truth
import dev.counterproof.app.generated.resources.rulings_truth_matched
import dev.counterproof.app.generated.resources.rulings_waiting
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/** Test tag of the focusable deck (keys A, D, W, S). */
const val RULING_DECK_TAG = "ruling_deck"

/** The key a ruling deck maps to a decision for a card with [blocks] blocks, or null (blueprint Section 1.3). */
fun rulingDecisionForKey(key: Key, blocks: Int): ArbitrateDecision? = when (key) {
    Key.A -> if (blocks >= 1) ArbitrateDecision.Block(0) else null
    Key.D -> if (blocks >= 2) ArbitrateDecision.Block(1) else null
    Key.W -> ArbitrateDecision.BothAcceptable
    Key.S -> ArbitrateDecision.Neither(null)
    else -> null
}

/**
 * The ruling deck (blueprint Sections 1.3 and 7.2): the front [RulingCard] over up to two stacked edges when more open
 * classes wait. Keys on the focused deck: A left block, D right block, W both acceptable, S neither (ignored while the
 * expected-output field has focus). With no card it shows the fuzzer's state and a Start / Pause action; once the
 * arbitration is complete ([summary]) the Arbitration Complete card with the survivors, the revealed truth (closed
 * bundled cases only), Distill and Reset.
 *
 * [rejections] counts decisions the ViewModel refused: a new value brings a sent-off card back.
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
    onDistill: () -> Unit = {},
    onReset: () -> Unit = {},
    reduceMotion: Boolean = false,
    enabled: Boolean = true,
    rejections: Int = 0,
    autoFocus: Boolean = true,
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
                contentDescription = "Ruling deck"
                stateDescription = when {
                    summary != null -> "Arbitration complete"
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
            summary != null -> CompleteCard(summary, lanes, onDistill, onReset)

            front == null -> Waiting(fuzzing, onToggleFuzz)

            else -> Box(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                // Two cards show behind as stacked edges.
                val behind = (cards.size - 1).coerceAtMost(2)
                for (i in behind downTo 1) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .padding(horizontal = (10 * i).dp)
                            .offset(y = (7 * i).dp)
                            .background(if (i == 1) BenchTokens.Grid else BenchTokens.SurfaceRaised, RoundedCornerShape(14.dp))
                            .border(1.dp, BenchTokens.Grid, RoundedCornerShape(14.dp)),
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
                    )
                }
            }
        }
    }
}

@Composable
private fun Waiting(fuzzing: Boolean, onToggleFuzz: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        MonoText(
            stringResource(if (fuzzing) Res.string.rulings_waiting else Res.string.rulings_paused),
            style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Button(
            onClick = onToggleFuzz,
            modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
            colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
        ) {
            Text(stringResource(if (fuzzing) Res.string.rulings_fuzz_pause else Res.string.rulings_fuzz_start), style = MonoType.value, color = BenchTokens.Surface)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompleteCard(summary: ArbitrationSummaryUi, lanes: List<RulingLaneUi>, onDistill: () -> Unit, onReset: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Arbitration complete" },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(Res.string.rulings_complete_title), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.rulings_survivors, summary.rulings, summary.openClauses), style = MonoType.caption)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            summary.survivors.forEach { LaneChip(it, lanes.firstOrNull { l -> l.index == it }) }
        }
        summary.truthLanes?.let { truth ->
            MonoText(stringResource(Res.string.rulings_truth, truth.joinToString(", ") { "L$it" }), style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
            if (summary.judged > 0) MonoText(stringResource(Res.string.rulings_truth_matched, summary.matched, summary.judged), style = MonoType.caption)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = onDistill,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) { Text(stringResource(Res.string.rulings_distill), style = MonoType.value, color = BenchTokens.Surface) }
            OutlinedButton(onClick = onReset, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                Text(stringResource(Res.string.rulings_reset), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        }
    }
}

@Preview
@Composable
private fun RulingDeckPreview() {
    AppTheme(isDarkMode = true) {
        Box(Modifier.fillMaxSize().background(BenchTokens.Surface).padding(12.dp)) {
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
    AppTheme(isDarkMode = true) {
        Box(Modifier.fillMaxSize().background(BenchTokens.Surface).padding(12.dp)) {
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
