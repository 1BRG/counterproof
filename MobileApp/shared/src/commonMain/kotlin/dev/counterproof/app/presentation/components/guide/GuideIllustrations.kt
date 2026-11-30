package dev.counterproof.app.presentation.components.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.docket_difficulty
import dev.counterproof.app.generated.resources.docket_par
import dev.counterproof.app.generated.resources.guide_ai_bug_hunter
import dev.counterproof.app.generated.resources.guide_ai_bug_hunter_body
import dev.counterproof.app.generated.resources.guide_ai_creator
import dev.counterproof.app.generated.resources.guide_ai_creator_body
import dev.counterproof.app.generated.resources.guide_ai_explainer
import dev.counterproof.app.generated.resources.guide_ai_explainer_body
import dev.counterproof.app.generated.resources.guide_ai_overline
import dev.counterproof.app.generated.resources.guide_anatomy_input
import dev.counterproof.app.generated.resources.guide_anatomy_overline
import dev.counterproof.app.generated.resources.guide_blowup_fit
import dev.counterproof.app.generated.resources.guide_blowup_over
import dev.counterproof.app.generated.resources.guide_blowup_overline
import dev.counterproof.app.generated.resources.guide_blowup_save
import dev.counterproof.app.generated.resources.guide_bot_edgewalker
import dev.counterproof.app.generated.resources.guide_bot_gradient
import dev.counterproof.app.generated.resources.guide_bot_saboteur
import dev.counterproof.app.generated.resources.guide_bot_scatter
import dev.counterproof.app.generated.resources.guide_bots_overline
import dev.counterproof.app.generated.resources.guide_bug_found
import dev.counterproof.app.generated.resources.guide_card_difficulty_key
import dev.counterproof.app.generated.resources.guide_card_family
import dev.counterproof.app.generated.resources.guide_card_overline
import dev.counterproof.app.generated.resources.guide_card_par_key
import dev.counterproof.app.generated.resources.guide_card_title
import dev.counterproof.app.generated.resources.guide_consensus_agreed
import dev.counterproof.app.generated.resources.guide_consensus_count
import dev.counterproof.app.generated.resources.guide_consensus_overline
import dev.counterproof.app.generated.resources.guide_creator_contract
import dev.counterproof.app.generated.resources.guide_creator_options
import dev.counterproof.app.generated.resources.guide_creator_overline
import dev.counterproof.app.generated.resources.guide_creator_save
import dev.counterproof.app.generated.resources.guide_cross_identical
import dev.counterproof.app.generated.resources.guide_cross_overline
import dev.counterproof.app.generated.resources.guide_cross_platforms
import dev.counterproof.app.generated.resources.guide_diag_import
import dev.counterproof.app.generated.resources.guide_diag_import_body
import dev.counterproof.app.generated.resources.guide_diag_overline
import dev.counterproof.app.generated.resources.guide_diag_telemetry
import dev.counterproof.app.generated.resources.guide_diag_telemetry_body
import dev.counterproof.app.generated.resources.guide_fork_flipped
import dev.counterproof.app.generated.resources.guide_fork_step
import dev.counterproof.app.generated.resources.guide_fork_title
import dev.counterproof.app.generated.resources.guide_ladder_caption
import dev.counterproof.app.generated.resources.guide_ladder_overline
import dev.counterproof.app.generated.resources.guide_loop_build
import dev.counterproof.app.generated.resources.guide_loop_build_body
import dev.counterproof.app.generated.resources.guide_loop_overline
import dev.counterproof.app.generated.resources.guide_loop_probe
import dev.counterproof.app.generated.resources.guide_loop_probe_body
import dev.counterproof.app.generated.resources.guide_loop_probe_chip
import dev.counterproof.app.generated.resources.guide_loop_prove
import dev.counterproof.app.generated.resources.guide_loop_prove_body
import dev.counterproof.app.generated.resources.guide_match_bot
import dev.counterproof.app.generated.resources.guide_match_overline
import dev.counterproof.app.generated.resources.guide_match_win
import dev.counterproof.app.generated.resources.guide_match_you
import dev.counterproof.app.generated.resources.guide_mode_bug
import dev.counterproof.app.generated.resources.guide_mode_bug_body
import dev.counterproof.app.generated.resources.guide_mode_compare
import dev.counterproof.app.generated.resources.guide_mode_compare_body
import dev.counterproof.app.generated.resources.guide_mode_history
import dev.counterproof.app.generated.resources.guide_mode_history_body
import dev.counterproof.app.generated.resources.guide_mode_stress
import dev.counterproof.app.generated.resources.guide_mode_stress_body
import dev.counterproof.app.generated.resources.guide_modes_overline
import dev.counterproof.app.generated.resources.guide_proof_caption
import dev.counterproof.app.generated.resources.guide_proof_overline
import dev.counterproof.app.generated.resources.guide_proof_title
import dev.counterproof.app.generated.resources.guide_proof_verified
import dev.counterproof.app.generated.resources.guide_provider_byo
import dev.counterproof.app.generated.resources.guide_provider_demo
import dev.counterproof.app.generated.resources.guide_provider_redacted
import dev.counterproof.app.generated.resources.guide_providers_caption
import dev.counterproof.app.generated.resources.guide_providers_overline
import dev.counterproof.app.generated.resources.guide_rating_caption
import dev.counterproof.app.generated.resources.guide_rating_established
import dev.counterproof.app.generated.resources.guide_rating_overline
import dev.counterproof.app.generated.resources.guide_replays_caption
import dev.counterproof.app.generated.resources.guide_replays_overline
import dev.counterproof.app.generated.resources.guide_replays_reproduced
import dev.counterproof.app.generated.resources.guide_results_efficiency
import dev.counterproof.app.generated.resources.guide_results_explain
import dev.counterproof.app.generated.resources.guide_results_overline
import dev.counterproof.app.generated.resources.guide_results_save
import dev.counterproof.app.generated.resources.guide_results_trace
import dev.counterproof.app.generated.resources.guide_shortcut_close
import dev.counterproof.app.generated.resources.guide_shortcut_fuzz
import dev.counterproof.app.generated.resources.guide_shortcut_import
import dev.counterproof.app.generated.resources.guide_shortcut_quick
import dev.counterproof.app.generated.resources.guide_shortcut_run
import dev.counterproof.app.generated.resources.guide_shortcut_seal
import dev.counterproof.app.generated.resources.guide_shortcut_shrink
import dev.counterproof.app.generated.resources.guide_shortcut_trace
import dev.counterproof.app.generated.resources.guide_shortcut_undo
import dev.counterproof.app.generated.resources.guide_shortcut_vote
import dev.counterproof.app.generated.resources.guide_shortcuts_overline
import dev.counterproof.app.generated.resources.guide_shrink_caption
import dev.counterproof.app.generated.resources.guide_shrink_close
import dev.counterproof.app.generated.resources.guide_shrink_minimal
import dev.counterproof.app.generated.resources.guide_shrink_overline
import dev.counterproof.app.generated.resources.guide_shrink_split
import dev.counterproof.app.generated.resources.guide_slice_caption
import dev.counterproof.app.generated.resources.guide_slice_overline
import dev.counterproof.app.generated.resources.guide_slice_title
import dev.counterproof.app.generated.resources.guide_strategy_ask
import dev.counterproof.app.generated.resources.guide_strategy_finish
import dev.counterproof.app.generated.resources.guide_strategy_offline
import dev.counterproof.app.generated.resources.guide_strategy_overline
import dev.counterproof.app.generated.resources.guide_strategy_results
import dev.counterproof.app.generated.resources.guide_strategy_tools
import dev.counterproof.app.generated.resources.guide_suites_caption
import dev.counterproof.app.generated.resources.guide_suites_matrix
import dev.counterproof.app.generated.resources.guide_suites_overline
import dev.counterproof.app.generated.resources.guide_test_overline
import dev.counterproof.app.generated.resources.guide_timeline_jump
import dev.counterproof.app.generated.resources.guide_timeline_mismatch
import dev.counterproof.app.generated.resources.guide_timeline_overline
import dev.counterproof.app.generated.resources.guide_timeline_step
import dev.counterproof.app.generated.resources.guide_vote_both
import dev.counterproof.app.generated.resources.guide_vote_neither
import dev.counterproof.app.generated.resources.guide_vote_overline
import dev.counterproof.app.generated.resources.guide_vote_pick
import dev.counterproof.app.generated.resources.guide_vote_side_a
import dev.counterproof.app.generated.resources.guide_vote_side_b
import dev.counterproof.app.generated.resources.output_buggy
import dev.counterproof.app.generated.resources.output_expected
import dev.counterproof.app.generated.resources.rating_provisional
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.capsule.SealGlyph
import dev.counterproof.app.presentation.components.common.DesktopShortcut
import dev.counterproof.app.presentation.components.common.DesktopShortcuts
import dev.counterproof.app.presentation.components.studio.AccentCard
import dev.counterproof.app.presentation.components.studio.ClosenessBar
import dev.counterproof.app.presentation.components.studio.KotlinSyntax
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.OutputPill
import dev.counterproof.app.presentation.components.studio.OutputSide
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The [page]'s mini-cards in the How It Works guide: small, scannable pictures built from the studio's own primitives
 * (the real [ClosenessBar], [OutputPill], [SealGlyph], [MetaPill] and [KotlinSyntax] colours), so the guide shows
 * exactly what the screens show. No bitmaps and no custom drawing beyond what those primitives already cache.
 *
 * [compact] stacks what sits side by side on wide layouts; the Desktop shortcuts (and the Trace timeline's `D` keycap)
 * show only when [isDesktop] and not [compact].
 */
@Composable
fun GuideIllustrations(page: GuidePage, compact: Boolean, isDesktop: Boolean, modifier: Modifier = Modifier) {
    val keys = isDesktop && !compact
    Column(
        modifier.fillMaxWidth().testTag(GuideTags.content(page)),
        verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 16.dp),
    ) {
        when (page) {
            GuidePage.Overview -> {
                CoreLoop(compact)
                Modes()
                if (keys) Shortcuts()
            }

            GuidePage.Solve -> {
                Anatomy()
                ShrinkStrip()
                SliceAndFork(compact)
            }

            GuidePage.Trace -> {
                TimelineAndMismatch(showKey = keys)
                SliceAndFork(compact)
            }

            GuidePage.CompareVote -> {
                VoteCard(compact)
                Consensus()
            }

            GuidePage.ExportTests -> {
                Suites()
                TestPreview()
            }

            GuidePage.StressTest -> Blowup()

            GuidePage.Versions -> Ladder()

            GuidePage.Puzzles -> {
                PuzzleCardKey()
                Bots(compact)
                MatchFlow()
            }

            GuidePage.MatchBot -> {
                Bots(compact)
                MatchFlow()
            }

            GuidePage.Progress -> {
                RatingAndMastery()
                ProofCard()
                Suites()
            }

            GuidePage.Results -> ResultsCallout()

            GuidePage.ProofCard -> {
                ProofCard()
                CrossPlatform()
            }

            GuidePage.AiLab -> {
                Agents()
                Replays()
                Providers()
            }

            GuidePage.AgentRun -> StrategyLoop()

            GuidePage.PuzzleCreator -> CreatorFlow()

            GuidePage.Diagnostics -> Diagnostics()
        }
    }
}

// ── Overview ────────────────────────────────────────────────────────────────────────────────────────────────────

private class LoopStepEntry(val title: StringResource, val body: StringResource, val chip: @Composable () -> String)

/** `1. Build → 2. Probe → 3. Prove`, each with the mono chip of what it produces. A row on wide layouts, a stack on phones. */
@Composable
private fun CoreLoop(compact: Boolean) {
    val steps = listOf(
        LoopStepEntry(Res.string.guide_loop_build, Res.string.guide_loop_build_body) { "[3, 9, 4]" },
        LoopStepEntry(Res.string.guide_loop_probe, Res.string.guide_loop_probe_body) { stringResource(Res.string.guide_loop_probe_chip) },
        LoopStepEntry(Res.string.guide_loop_prove, Res.string.guide_loop_prove_body) { "[0, 0] · .cproof" },
    )
    Panel(Res.string.guide_loop_overline, GuideTags.LOOP) {
        if (compact) {
            steps.forEachIndexed { i, step ->
                if (i > 0) Text("↓", style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, modifier = Modifier.padding(start = 12.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(step.title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                        Text(stringResource(step.body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
                    }
                    Spacer(Modifier.width(10.dp))
                    MonoChip(step.chip(), ink = if (i == steps.lastIndex) ModeAccents.Mint else CounterproofColors.textPrimary)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                steps.forEachIndexed { i, step ->
                    if (i > 0) Arrow()
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(CounterproofColors.bgSurface).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(stringResource(step.title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                        MonoChip(step.chip(), ink = if (i == steps.lastIndex) ModeAccents.Mint else CounterproofColors.textPrimary)
                        Text(stringResource(step.body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
                    }
                }
            }
        }
    }
}

private class ModeEntry(val title: StringResource, val body: StringResource, val accent: Color)

/** The four verification modes in their locked [ModeAccents] hues, a 2 × 2 grid at every width. */
@Composable
private fun Modes() {
    val modes = listOf(
        ModeEntry(Res.string.guide_mode_bug, Res.string.guide_mode_bug_body, ModeAccents.Amber),
        ModeEntry(Res.string.guide_mode_compare, Res.string.guide_mode_compare_body, ModeAccents.Sky),
        ModeEntry(Res.string.guide_mode_stress, Res.string.guide_mode_stress_body, ModeAccents.Coral),
        ModeEntry(Res.string.guide_mode_history, Res.string.guide_mode_history_body, ModeAccents.Violet),
    )
    Section(Res.string.guide_modes_overline, GuideTags.MODES) {
        modes.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { mode ->
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(shape)
                            .background(ModeAccents.tint(mode.accent, 0.08f))
                            .border(1.dp, ModeAccents.tint(mode.accent, ModeAccents.BORDER_ALPHA), shape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(mode.title), style = CounterproofTypography.uiLabel, color = mode.accent, maxLines = 1)
                        Text(stringResource(mode.body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
                    }
                }
            }
        }
    }
}

/** The Desktop keys, two columns of `key · what it does`; modified keys read `⌘K` on a Mac and `Ctrl+K` elsewhere. */
private val SHORTCUTS: List<Pair<String, StringResource>> = listOf(
    DesktopShortcuts.label(DesktopShortcut.Run) to Res.string.guide_shortcut_run,
    DesktopShortcuts.label(DesktopShortcut.QuickActions) to Res.string.guide_shortcut_quick,
    DesktopShortcuts.label(DesktopShortcut.ToggleTrace) to Res.string.guide_shortcut_trace,
    "${DesktopShortcuts.label(DesktopShortcut.Undo)}  ${DesktopShortcuts.label(DesktopShortcut.Redo)}" to Res.string.guide_shortcut_undo,
    DesktopShortcuts.label(DesktopShortcut.ImportProof) to Res.string.guide_shortcut_import,
    "R" to Res.string.guide_shortcut_shrink,
    "S" to Res.string.guide_shortcut_seal,
    "F" to Res.string.guide_shortcut_fuzz,
    "A  D  W  S" to Res.string.guide_shortcut_vote,
    "Esc" to Res.string.guide_shortcut_close,
)

@Composable
private fun Shortcuts() {
    Section(Res.string.guide_shortcuts_overline, GuideTags.SHORTCUTS) {
        SHORTCUTS.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEach { (key, label) ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        MonoChip(key, modifier = Modifier.widthIn(min = 84.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(label), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ── Solve & Trace ───────────────────────────────────────────────────────────────────────────────────────────────

private const val SPEC_LINE = "// Spec: longest strictly increasing run"
private const val BUG_LINE = "if (a[i] >= a[i - 1]) run++ // bug: >= counts ties"

/** Spec + buggy line, the input, the two real output pills and the verdict: a whole counterproof in one card. */
@Composable
private fun Anatomy() {
    Panel(Res.string.guide_anatomy_overline, GuideTags.ANATOMY) {
        CodeLines(listOf(SPEC_LINE, BUG_LINE))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MonoChip(stringResource(Res.string.guide_anatomy_input, "[0, 0]"))
            OutputPill(OutputSide.Buggy, stringResource(Res.string.output_buggy), "2")
            OutputPill(OutputSide.Expected, stringResource(Res.string.output_expected), "1")
            Check(stringResource(Res.string.guide_bug_found))
        }
    }
}

/** The real closeness bar warming to 72%, full at the split, and the shrink to the smallest input that still splits. */
@Composable
private fun ShrinkStrip() {
    Panel(Res.string.guide_shrink_overline, GuideTags.SHRINK) {
        val close = stringResource(Res.string.guide_shrink_close)
        val split = stringResource(Res.string.guide_shrink_split)
        BarRow(0.72f, close, CounterproofColors.textSecondary)
        BarRow(1f, split, ModeAccents.Mint)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MonoChip("[7, 3, 5, 5, 4]")
            Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted)
            MonoChip("[0, 0]", ink = ModeAccents.Mint)
            Check(stringResource(Res.string.guide_shrink_minimal))
        }
        Caption(Res.string.guide_shrink_caption)
    }
}

@Composable
private fun BarRow(fraction: Float, label: String, ink: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ClosenessBar(fraction = fraction, contentDescription = label, modifier = Modifier.weight(1f), animate = false)
        Spacer(Modifier.width(12.dp))
        Text(label, style = CounterproofTypography.uiCaption, color = ink, maxLines = 1, modifier = Modifier.widthIn(min = 64.dp))
    }
}

/** One dimmed line and the two the slice keeps (violet), beside a What-If fork that flips the output. */
@Composable
private fun SliceAndFork(compact: Boolean) {
    Panel(Res.string.guide_slice_overline, GuideTags.TRACE) {
        val slice: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.guide_slice_title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CounterproofColors.bgRail).padding(vertical = 4.dp)) {
                    SliceLine(5, "val n = a.size", lit = false)
                    SliceLine(6, "if (a[i] >= a[i - 1])", lit = true)
                    SliceLine(7, "  run++", lit = true)
                }
                Caption(Res.string.guide_slice_caption)
            }
        }
        val fork: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.guide_fork_title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                MonoChip(stringResource(Res.string.guide_fork_step))
                Text("↓", style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, modifier = Modifier.padding(start = 12.dp))
                MonoChip(stringResource(Res.string.guide_fork_flipped), ink = ModeAccents.Mint, fill = CounterproofColors.solvedTint)
            }
        }
        if (compact) {
            slice(Modifier.fillMaxWidth())
            fork(Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                slice(Modifier.weight(1f))
                fork(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SliceLine(number: Int, code: String, lit: Boolean) {
    val highlighted = remember(code) { KotlinSyntax.highlight(code) }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(if (lit) CounterproofColors.codeRootCauseLineBg else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (lit) ModeAccents.Violet else Color.Transparent))
        Text(
            number.toString(),
            style = CounterproofTypography.codeInline,
            color = CounterproofColors.textMuted,
            modifier = Modifier.width(28.dp).padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
        )
        if (lit) {
            Text(highlighted, style = CounterproofTypography.codeInline, maxLines = 1, softWrap = false)
        } else {
            Text(code, style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted.copy(alpha = 0.6f), maxLines = 1, softWrap = false)
        }
    }
}

// ── Puzzles & Bots ──────────────────────────────────────────────────────────────────────────────────────────────

/** A sample puzzle card with its badges, and what Difficulty and Par mean. */
@Composable
private fun PuzzleCardKey() {
    Section(Res.string.guide_card_overline, GuideTags.PUZZLE_CARD) {
        AccentCard(
            accent = ModeAccents.Amber,
            fill = CounterproofColors.bgCanvas,
            radius = 14.dp,
            border = ModeAccents.tint(ModeAccents.Amber, 0.22f),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetaPill(stringResource(Res.string.guide_mode_bug), fill = ModeAccents.tint(ModeAccents.Amber), ink = ModeAccents.Amber, height = 22.dp)
                MetaPill(stringResource(Res.string.guide_card_family), height = 22.dp)
            }
            Text(stringResource(Res.string.guide_card_title), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetaPill(stringResource(Res.string.docket_difficulty, 938), dot = ModeAccents.forDifficulty(938), height = 22.dp)
                MetaPill(stringResource(Res.string.docket_par, 5), height = 22.dp)
            }
        }
        KeyLine(Res.string.guide_card_difficulty_key, ModeAccents.forDifficulty(938))
        KeyLine(Res.string.guide_card_par_key, CounterproofColors.textMuted)
    }
}

private class BotEntry(val name: String, val rating: Int, val behavior: StringResource)

/** The four bots of `BotRoster.default()`, with their starting ratings and how each one searches. */
private val BOTS: List<BotEntry> = listOf(
    BotEntry("Scatter", 800, Res.string.guide_bot_scatter),
    BotEntry("Edgewalker", 1150, Res.string.guide_bot_edgewalker),
    BotEntry("Saboteur", 1300, Res.string.guide_bot_saboteur),
    BotEntry("Gradient", 1500, Res.string.guide_bot_gradient),
)

@Composable
private fun Bots(compact: Boolean) {
    Panel(Res.string.guide_bots_overline, GuideTags.BOTS) {
        BOTS.forEach { bot ->
            val name = "${bot.name} · ${bot.rating}"
            val behavior = stringResource(bot.behavior)
            if (compact) {
                Row(verticalAlignment = Alignment.Top) {
                    StatusDot(ModeAccents.forDifficulty(bot.rating), modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
                        Text(behavior, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(ModeAccents.forDifficulty(bot.rating))
                    Spacer(Modifier.width(10.dp))
                    Text(name, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1, modifier = Modifier.width(150.dp))
                    Text(behavior, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** `You press Run ↔ Bot answers → First to split wins`. */
@Composable
private fun MatchFlow() {
    Panel(Res.string.guide_match_overline, GuideTags.MATCH) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FlowChip(stringResource(Res.string.guide_match_you), ModeAccents.Sky)
            Text("↔", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted)
            FlowChip(stringResource(Res.string.guide_match_bot), ModeAccents.Coral)
            Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted)
            FlowChip(stringResource(Res.string.guide_match_win), ModeAccents.Mint)
        }
    }
}

@Composable
private fun FlowChip(text: String, accent: Color) {
    Text(
        text,
        style = CounterproofTypography.uiCaption,
        color = CounterproofColors.textPrimary,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(ModeAccents.tint(accent))
            .border(1.dp, ModeAccents.tint(accent, ModeAccents.BORDER_ALPHA), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// ── Progress & Proofs ───────────────────────────────────────────────────────────────────────────────────────────

/** `1702? Provisional → 1740 Established` over two mastery rows. */
@Composable
private fun RatingAndMastery() {
    Panel(Res.string.guide_rating_overline, GuideTags.RATING) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text("1702?", style = CounterproofTypography.titlePhone, color = CounterproofColors.textSecondary)
            MetaPill(stringResource(Res.string.rating_provisional), fill = CounterproofColors.warningTint, ink = CounterproofColors.warning, height = 22.dp)
            Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted)
            Text("1740", style = CounterproofTypography.titlePhone, color = CounterproofColors.textPrimary)
            MetaPill(stringResource(Res.string.guide_rating_established), fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved, height = 22.dp)
        }
        MasteryRow(Res.string.guide_mode_bug, 7, 12, ModeAccents.Amber)
        MasteryRow(Res.string.guide_mode_compare, 3, 10, ModeAccents.Sky)
        Caption(Res.string.guide_rating_caption)
    }
}

@Composable
private fun MasteryRow(mode: StringResource, solved: Int, total: Int, accent: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(mode), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1, modifier = Modifier.width(112.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(CounterproofColors.closenessTrack)) {
            Box(Modifier.fillMaxWidth(solved.toFloat() / total).fillMaxHeight().clip(CircleShape).background(accent))
        }
        Spacer(Modifier.width(10.dp))
        Text("$solved / $total", style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1)
    }
}

/** A sample hash for the illustrated proof card's glyph. */
private const val SAMPLE_HASH_HI = 0x0F2A_91C4_D3E7_B605L

/** A `.cproof` card: the real seal glyph, a mono token preview and the offline verdict. */
@Composable
private fun ProofCard() {
    Panel(Res.string.guide_proof_overline, GuideTags.PROOF_CARD) {
        val bits = remember { SealGlyphBits.of(SAMPLE_HASH_HI) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SealGlyph(bits, CapsuleVerifyStatus.Verified, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.guide_proof_title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
                MonoChip("cp1.Ks9vQ2xR…8f2a", ink = CounterproofColors.textSecondary)
            }
        }
        Check(stringResource(Res.string.guide_proof_verified))
        Caption(Res.string.guide_proof_caption)
    }
}

/** Which implementation each distilled test catches: 3 tests (rows) × 4 options (columns). */
private val COVERAGE: List<List<Boolean>> = listOf(
    listOf(false, true, false, true),
    listOf(false, false, true, false),
    listOf(false, true, true, false),
)

@Composable
private fun Suites() {
    Panel(Res.string.guide_suites_overline, GuideTags.SUITES) {
        val matrix = stringResource(Res.string.guide_suites_matrix)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.semantics { contentDescription = matrix }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                COVERAGE.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { caught ->
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (caught) ModeAccents.Coral else CounterproofColors.bgElevated),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            MonoChip("MergeIntervalsTest.kt", ink = ModeAccents.Mint)
        }
        Caption(Res.string.guide_suites_caption)
    }
}

// ── AI Lab ──────────────────────────────────────────────────────────────────────────────────────────────────────

private class AgentEntry(val name: StringResource, val body: StringResource, val tools: String)

/** Each agent's tool loop, using the tool names it really calls. */
private val AGENTS: List<AgentEntry> = listOf(
    AgentEntry(Res.string.guide_ai_bug_hunter, Res.string.guide_ai_bug_hunter_body, "run_probe → reduce_witness"),
    AgentEntry(Res.string.guide_ai_explainer, Res.string.guide_ai_explainer_body, "first_divergence → slice → fork"),
    AgentEntry(Res.string.guide_ai_creator, Res.string.guide_ai_creator_body, "compile_kite → run_probe"),
)

@Composable
private fun Agents() {
    Panel(Res.string.guide_ai_overline, GuideTags.AI) {
        AGENTS.forEach { agent ->
            Row(verticalAlignment = Alignment.Top) {
                StatusDot(ModeAccents.Violet, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.width(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(agent.name), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
                    Text(stringResource(agent.body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
                    MonoChip(agent.tools, ink = ModeAccents.Violet)
                }
            }
        }
    }
}

@Composable
private fun Replays() {
    Panel(Res.string.guide_replays_overline, GuideTags.REPLAYS) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MonoChip("run_probe([0, 0]) · hash 8f2a…")
            Check(stringResource(Res.string.guide_replays_reproduced))
        }
        Caption(Res.string.guide_replays_caption)
    }
}

@Composable
private fun Providers() {
    Panel(Res.string.guide_providers_overline, GuideTags.PROVIDERS) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MetaPill(stringResource(Res.string.guide_provider_demo), dot = ModeAccents.Mint)
            MetaPill(stringResource(Res.string.guide_provider_byo), dot = ModeAccents.Sky)
            MetaPill(stringResource(Res.string.guide_provider_redacted), dot = ModeAccents.Violet)
        }
        Caption(Res.string.guide_providers_caption)
    }
}

// ── Solve & Trace sub-pages ─────────────────────────────────────────────────────────────────────────────────────

/** Where the walk stands (step 9 of 32), the two outputs that first part ways there, and Desktop's `D` to jump to it. */
@Composable
private fun TimelineAndMismatch(showKey: Boolean) {
    Panel(Res.string.guide_timeline_overline, GuideTags.TIMELINE) {
        val step = stringResource(Res.string.guide_timeline_step)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(CounterproofColors.closenessTrack)) {
                Box(Modifier.fillMaxWidth(9f / 32f).fillMaxHeight().clip(CircleShape).background(ModeAccents.Violet))
            }
            Spacer(Modifier.width(10.dp))
            Text(step, style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            OutputPill(OutputSide.Buggy, stringResource(Res.string.output_buggy), "2")
            OutputPill(OutputSide.Expected, stringResource(Res.string.output_expected), "1")
            Text(stringResource(Res.string.guide_timeline_mismatch), style = CounterproofTypography.uiLabel, color = ModeAccents.Coral, maxLines = 1)
        }
        if (showKey) {
            Row(Modifier.testTag(GuideTags.TIMELINE_KEY), verticalAlignment = Alignment.CenterVertically) {
                Keycap("D")
                Spacer(Modifier.width(10.dp))
                Text(stringResource(Res.string.guide_timeline_jump), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
            }
        }
    }
}

/** One Compare & Vote card: the input, the two sides with what each returns, and the three answers. */
@Composable
private fun VoteCard(compact: Boolean) {
    Panel(Res.string.guide_vote_overline, GuideTags.VOTE_CARD) {
        MonoChip(stringResource(Res.string.guide_anatomy_input, "[[0,1],[1,2]]"))
        val sideA: @Composable (Modifier) -> Unit = { m -> VoteSide(Res.string.guide_vote_side_a, "[[0, 2]]", ModeAccents.Sky, m) }
        val sideB: @Composable (Modifier) -> Unit = { m -> VoteSide(Res.string.guide_vote_side_b, "[[0, 1], [1, 2]]", ModeAccents.Amber, m) }
        if (compact) {
            sideA(Modifier.fillMaxWidth())
            sideB(Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sideA(Modifier.weight(1f).fillMaxHeight())
                sideB(Modifier.weight(1f).fillMaxHeight())
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MetaPill(stringResource(Res.string.guide_vote_pick), dot = ModeAccents.Sky)
            MetaPill(stringResource(Res.string.guide_vote_both), dot = ModeAccents.Mint)
            MetaPill(stringResource(Res.string.guide_vote_neither), dot = ModeAccents.Coral)
        }
    }
}

@Composable
private fun VoteSide(label: StringResource, output: String, accent: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(ModeAccents.tint(accent, 0.08f))
            .border(1.dp, ModeAccents.tint(accent, ModeAccents.BORDER_ALPHA), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(label), style = CounterproofTypography.uiLabel, color = accent, maxLines = 1)
        MonoChip(output)
    }
}

/** The mint state Compare & Vote settles into when the search finds no disagreement. */
@Composable
private fun Consensus() {
    Section(Res.string.guide_consensus_overline, GuideTags.CONSENSUS) {
        val shape = RoundedCornerShape(12.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(CounterproofColors.solvedTint)
                .border(1.dp, ModeAccents.tint(ModeAccents.Mint, ModeAccents.BORDER_ALPHA), shape)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.guide_consensus_count), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Check(stringResource(Res.string.guide_consensus_agreed))
        }
    }
}

/** The opening of a distilled suite, syntax-coloured exactly as Export Tests shows it. */
@Composable
private fun TestPreview() {
    Panel(Res.string.guide_test_overline, GuideTags.TEST_PREVIEW) {
        CodeLines(TEST_LINES)
    }
}

private val TEST_LINES: List<String> = listOf(
    "@Test fun touchingIntervalsMerge() {",
    "    assertEquals(listOf(0..2), merge(listOf(0..1, 1..2)))",
    "}",
)

/** Steps growing with n until one option leaves its budget, the fitted curve, and the recipe it saves. */
@Composable
private fun Blowup() {
    Panel(Res.string.guide_blowup_overline, GuideTags.BLOWUP) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MonoChip("n = 16 → 64 → 256")
            MonoChip("1.4k → 35.3k", ink = ModeAccents.Coral)
            Text("(${stringResource(Res.string.guide_blowup_over)})", style = CounterproofTypography.uiCaption, color = ModeAccents.Coral, maxLines = 1)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.guide_blowup_fit), style = CounterproofTypography.uiLabel, color = ModeAccents.Coral, maxLines = 1)
            MetaPill(stringResource(Res.string.guide_blowup_save), dot = ModeAccents.Mint, height = 22.dp)
        }
    }
}

/** Each version pair as one rung: separated, in progress, not yet. */
@Composable
private fun Ladder() {
    Panel(Res.string.guide_ladder_overline, GuideTags.LADDER) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MonoChip("v1→v2 ✓", ink = ModeAccents.Mint, fill = CounterproofColors.solvedTint)
            MonoChip("v2→v3 ●", ink = ModeAccents.Violet)
            MonoChip("v3→v4 ○", ink = CounterproofColors.textMuted)
        }
        Caption(Res.string.guide_ladder_caption)
    }
}

// ── Progress & Proofs sub-pages ─────────────────────────────────────────────────────────────────────────────────

/** What one finished puzzle earned, and the three ways on from Results. */
@Composable
private fun ResultsCallout() {
    Panel(Res.string.guide_results_overline, GuideTags.RESULTS) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text("1500 → 1562", style = CounterproofTypography.titlePhone, color = CounterproofColors.textPrimary, maxLines = 1)
            MetaPill("+62", fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved, height = 22.dp)
            MetaPill(stringResource(Res.string.guide_results_efficiency), dot = ModeAccents.Mint, height = 22.dp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MetaPill(stringResource(Res.string.guide_results_explain), dot = ModeAccents.Violet)
            MetaPill(stringResource(Res.string.guide_results_trace))
            MetaPill(stringResource(Res.string.guide_results_save))
        }
    }
}

/** The same proof re-run on both platforms lands on the same step count. */
@Composable
private fun CrossPlatform() {
    Panel(Res.string.guide_cross_overline, GuideTags.CROSS_PLATFORM) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            MonoChip(stringResource(Res.string.guide_cross_platforms))
            Text("·", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted)
            Check(stringResource(Res.string.guide_cross_identical))
        }
    }
}

// ── AI Lab sub-pages ────────────────────────────────────────────────────────────────────────────────────────────

/** The loop every Koog agent run follows, and the offline replay badge bundled runs carry. */
@Composable
private fun StrategyLoop() {
    Panel(Res.string.guide_strategy_overline, GuideTags.STRATEGY) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FlowChip(stringResource(Res.string.guide_strategy_ask), ModeAccents.Violet)
            FlowArrow()
            FlowChip(stringResource(Res.string.guide_strategy_tools), ModeAccents.Sky)
            FlowArrow()
            FlowChip(stringResource(Res.string.guide_strategy_results), ModeAccents.Sky)
            FlowArrow()
            FlowChip(stringResource(Res.string.guide_strategy_finish), ModeAccents.Mint)
        }
        MetaPill(stringResource(Res.string.guide_strategy_offline), dot = ModeAccents.Mint)
    }
}

/** Puzzle Creator: a contract, the tools that check it, distinct options, a saved puzzle. */
@Composable
private fun CreatorFlow() {
    Panel(Res.string.guide_creator_overline, GuideTags.CREATOR_FLOW) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FlowChip(stringResource(Res.string.guide_creator_contract), ModeAccents.Sky)
            FlowArrow()
            MonoChip("compile_kite + run_probe", ink = ModeAccents.Violet)
            FlowArrow()
            FlowChip(stringResource(Res.string.guide_creator_options), ModeAccents.Amber)
            FlowArrow()
            FlowChip(stringResource(Res.string.guide_creator_save), ModeAccents.Mint)
        }
    }
}

/** Telemetry and Import & Thesis Export, one row each. */
@Composable
private fun Diagnostics() {
    Panel(Res.string.guide_diag_overline, GuideTags.DIAGNOSTICS) {
        DiagnosticsRow(Res.string.guide_diag_telemetry, Res.string.guide_diag_telemetry_body, ModeAccents.Violet)
        DiagnosticsRow(Res.string.guide_diag_import, Res.string.guide_diag_import_body, ModeAccents.Sky)
    }
}

@Composable
private fun DiagnosticsRow(title: StringResource, body: StringResource, dot: Color) {
    Row(verticalAlignment = Alignment.Top) {
        StatusDot(dot, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
            Caption(body)
        }
    }
}

// ── Shared pieces ───────────────────────────────────────────────────────────────────────────────────────────────

/** An overline heading over bare content (for content that brings its own card). */
@Composable
private fun Section(title: StringResource, tag: String, content: @Composable ColumnScope.() -> Unit) {
    val text = stringResource(title)
    Column(
        Modifier.fillMaxWidth().semantics { contentDescription = text }.testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Overline(text, modifier = Modifier.semantics { heading() })
        content()
    }
}

/** A mini-card: an inset `bgCanvas` well with a hairline, its overline inside. */
@Composable
private fun Panel(title: StringResource, tag: String, content: @Composable ColumnScope.() -> Unit) {
    val text = stringResource(title)
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CounterproofColors.bgCanvas)
            .border(1.dp, CounterproofColors.borderSubtle, shape)
            .padding(14.dp)
            .semantics { contentDescription = text }
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Overline(text, modifier = Modifier.semantics { heading() })
        content()
    }
}

/** A literal in JetBrains Mono on a small `bgElevated` plate: inputs, hashes, tool names, file names. */
@Composable
private fun MonoChip(text: String, modifier: Modifier = Modifier, ink: Color = CounterproofColors.textPrimary, fill: Color = CounterproofColors.bgElevated) {
    Text(
        text,
        style = CounterproofTypography.codeInline,
        color = ink,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(fill).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** Syntax-coloured source lines on a `bgRail` plate; long lines scroll sideways instead of wrapping. */
@Composable
private fun CodeLines(lines: List<String>) {
    val highlighted = remember(lines) { lines.map(KotlinSyntax::highlight) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(CounterproofColors.bgRail)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        highlighted.forEach { Text(it, style = CounterproofTypography.codeInline, maxLines = 1, softWrap = false) }
    }
}

/** A Desktop key on a raised plate with a hairline. */
@Composable
private fun Keycap(key: String) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        key,
        style = CounterproofTypography.codeInline,
        color = CounterproofColors.textPrimary,
        modifier = Modifier
            .clip(shape)
            .background(CounterproofColors.bgElevated)
            .border(1.dp, CounterproofColors.borderSubtle, shape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun FlowArrow() {
    Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted)
}

/** A mint `✓ …` verdict. */
@Composable
private fun Check(text: String) {
    Text(text, style = CounterproofTypography.uiLabel, color = CounterproofColors.solved, maxLines = 1)
}

@Composable
private fun Caption(text: StringResource) {
    Text(stringResource(text), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
}

@Composable
private fun KeyLine(text: StringResource, dot: Color) {
    Row(verticalAlignment = Alignment.Top) {
        StatusDot(dot, modifier = Modifier.padding(top = 5.dp), size = 6.dp)
        Spacer(Modifier.width(10.dp))
        Caption(text)
    }
}

@Composable
private fun RowScope.Arrow() {
    Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted, modifier = Modifier.padding(horizontal = 6.dp).align(Alignment.CenterVertically))
}

@Preview(widthDp = 360, heightDp = 1400)
@Composable
private fun GuideIllustrationsCompactPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            GuidePage.entries.forEach { GuideIllustrations(it, compact = true, isDesktop = false) }
        }
    }
}

@Preview(widthDp = 720, heightDp = 1400)
@Composable
private fun GuideIllustrationsWidePreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(28.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            GuidePage.entries.forEach { GuideIllustrations(it, compact = false, isDesktop = true) }
        }
    }
}
