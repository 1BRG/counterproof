package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.hint_apply_preset
import dev.counterproof.app.generated.resources.hint_locked
import dev.counterproof.app.generated.resources.hint_no_reveals
import dev.counterproof.app.generated.resources.hint_reveal_checkpoint
import dev.counterproof.app.generated.resources.hint_revealed
import dev.counterproof.app.generated.resources.hint_step1_label
import dev.counterproof.app.generated.resources.hint_step2_label
import dev.counterproof.app.generated.resources.hint_steps
import dev.counterproof.app.generated.resources.hint_tip_duplicates
import dev.counterproof.app.generated.resources.hint_tip_empty_input
import dev.counterproof.app.generated.resources.hint_tip_generic
import dev.counterproof.app.generated.resources.hint_tip_graph_structure
import dev.counterproof.app.generated.resources.hint_tip_greedy
import dev.counterproof.app.generated.resources.hint_tip_hash_collision
import dev.counterproof.app.generated.resources.hint_tip_identity_seed
import dev.counterproof.app.generated.resources.hint_tip_off_by_one
import dev.counterproof.app.generated.resources.hint_tip_overflow
import dev.counterproof.app.generated.resources.hint_tip_partial_fix
import dev.counterproof.app.generated.resources.hint_tip_quadratic_blowup
import dev.counterproof.app.generated.resources.hint_tip_recursion_depth
import dev.counterproof.app.generated.resources.hint_tip_rounding
import dev.counterproof.app.generated.resources.hint_tip_spec_ambiguity
import dev.counterproof.app.generated.resources.hint_tip_weighted_path
import dev.counterproof.app.generated.resources.hint_title
import dev.counterproof.app.presentation.components.studio.StudioPreviewSurface
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The free Step 1 tip of the Hint popover, derived purely in presentation from the puzzle's bug family: one plain
 * sentence per canonical family (`FaultFamilies.canonical`), and a generic nudge for any other family.
 */
object HintTips {
    private val tips: Map<String, StringResource> = mapOf(
        "identity-seed" to Res.string.hint_tip_identity_seed,
        "empty-input" to Res.string.hint_tip_empty_input,
        "off-by-one" to Res.string.hint_tip_off_by_one,
        "overflow" to Res.string.hint_tip_overflow,
        "rounding" to Res.string.hint_tip_rounding,
        "duplicates" to Res.string.hint_tip_duplicates,
        "greedy" to Res.string.hint_tip_greedy,
        "graph-structure" to Res.string.hint_tip_graph_structure,
        "weighted-path" to Res.string.hint_tip_weighted_path,
        "hash-collision" to Res.string.hint_tip_hash_collision,
        "recursion-depth" to Res.string.hint_tip_recursion_depth,
        "quadratic-blowup" to Res.string.hint_tip_quadratic_blowup,
        "spec-ambiguity" to Res.string.hint_tip_spec_ambiguity,
        "partial-fix" to Res.string.hint_tip_partial_fix,
    )

    /** The families that have their own tip. */
    val families: Set<String> get() = tips.keys

    /** The tip for [family] (case- and separator-insensitive), else the generic one. */
    fun tipFor(family: String): StringResource = tips[normalise(family)] ?: Res.string.hint_tip_generic

    private fun normalise(family: String): String = family.trim().lowercase().replace('_', '-').replace(' ', '-')
}

/** What Step 2 of the popover offers. */
sealed interface HintCheckpoint {
    /** The checkpoint is already in view: its [expression] (in mono) at [line]. */
    data class Revealed(val expression: String, val line: Int?) : HintCheckpoint

    /** A reveal can be spent ([enabled] when the checkpoint has a place to reveal). */
    data class Available(val left: Int, val enabled: Boolean) : HintCheckpoint

    data object Exhausted : HintCheckpoint
}

/**
 * The 2-step Hint popover: a borderless `bgElevated` card. Step 1 is free: [tip] in plain English and, when the input
 * has a preset, a one-tap `Apply "<preset>"` ([onApplyPreset]). Step 2 is optional: an inset row that spends a
 * checkpoint reveal ([onReveal]), shows the revealed checkpoint, or says none are left.
 */
@Composable
fun HintPopover(
    tip: StringResource,
    presetLabel: String?,
    checkpoint: HintCheckpoint,
    onApplyPreset: () -> Unit,
    onReveal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(Res.string.hint_title)
    Column(
        modifier
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgElevated)
            .semantics { contentDescription = title }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("? $title", style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, modifier = Modifier.weight(1f))
            Text(stringResource(Res.string.hint_steps, 2), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(Res.string.hint_step1_label), style = CounterproofTypography.microOverline, color = CounterproofColors.solved)
            Text(stringResource(tip), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary)
            if (presetLabel != null) {
                TonalPillButton(
                    text = stringResource(Res.string.hint_apply_preset, presetLabel),
                    onClick = onApplyPreset,
                    selected = true,
                    height = CounterproofTokens.PillHeightCompact,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        CheckpointRow(checkpoint, onReveal)
    }
}

@Composable
private fun CheckpointRow(checkpoint: HintCheckpoint, onReveal: () -> Unit) {
    val available = checkpoint as? HintCheckpoint.Available
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CounterproofTokens.MinTouch)
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgSurface)
            .then(
                if (available != null) {
                    Modifier.clickable(enabled = available.enabled, role = Role.Button, onClick = onReveal)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checkpoint !is HintCheckpoint.Revealed) {
            Text(stringResource(Res.string.hint_locked), style = CounterproofTypography.uiBody)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.hint_step2_label), style = CounterproofTypography.microOverline, color = CounterproofColors.textMuted)
            when (checkpoint) {
                is HintCheckpoint.Revealed -> {
                    Text(checkpoint.expression, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary)
                    checkpoint.line?.let {
                        Text(stringResource(Res.string.hint_revealed, it), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
                    }
                }

                is HintCheckpoint.Available -> Text(
                    stringResource(Res.string.hint_reveal_checkpoint, checkpoint.left),
                    style = CounterproofTypography.uiBody,
                    color = if (checkpoint.enabled) CounterproofColors.textPrimary else CounterproofColors.textMuted,
                )

                HintCheckpoint.Exhausted -> Text(
                    stringResource(Res.string.hint_no_reveals),
                    style = CounterproofTypography.uiBody,
                    color = CounterproofColors.textMuted,
                )
            }
        }
        if (available != null) Text("›", style = CounterproofTypography.titleCard, color = CounterproofColors.textSecondary)
    }
}

@Preview
@Composable
private fun HintPopoverPreview() {
    StudioPreviewSurface {
        HintPopover(HintTips.tipFor("graph-structure"), "Cycle", HintCheckpoint.Available(1, enabled = true), onApplyPreset = {}, onReveal = {})
        HintPopover(HintTips.tipFor("duplicates"), null, HintCheckpoint.Revealed("a[i] == a[i - 1]", 5), onApplyPreset = {}, onReveal = {})
        HintPopover(HintTips.tipFor("custom"), "All equal", HintCheckpoint.Exhausted, onApplyPreset = {}, onReveal = {})
    }
}
