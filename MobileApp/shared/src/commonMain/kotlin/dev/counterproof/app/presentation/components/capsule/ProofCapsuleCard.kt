package dev.counterproof.app.presentation.components.capsule

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.capsule_hide_source
import dev.counterproof.app.generated.resources.capsule_lane_steps
import dev.counterproof.app.generated.resources.capsule_lanes
import dev.counterproof.app.generated.resources.capsule_matches_other
import dev.counterproof.app.generated.resources.capsule_mismatch_fallback
import dev.counterproof.app.generated.resources.capsule_no_other
import dev.counterproof.app.generated.resources.capsule_open_on_bench
import dev.counterproof.app.generated.resources.capsule_origin_bundled
import dev.counterproof.app.generated.resources.capsule_origin_imported
import dev.counterproof.app.generated.resources.capsule_origin_sealed
import dev.counterproof.app.generated.resources.capsule_reseal
import dev.counterproof.app.generated.resources.capsule_save
import dev.counterproof.app.generated.resources.capsule_sealed_badge
import dev.counterproof.app.generated.resources.capsule_share
import dev.counterproof.app.generated.resources.capsule_show_source
import dev.counterproof.app.generated.resources.capsule_unseal
import dev.counterproof.app.generated.resources.capsule_unverified
import dev.counterproof.app.generated.resources.capsule_verified_here
import dev.counterproof.app.generated.resources.capsule_verify
import dev.counterproof.app.generated.resources.capsule_verifying
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.replay.groupDigits
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * The capsule card (blueprint Section 7.2): a 72 dp [SealGlyph] beside the title, the hash as `9C41-F0AA-12BE-77D3`,
 * the origin line, two result rows (this device; the other platform), the embedded lanes (a sealed lane's source stays
 * collapsed until **Unseal** is tapped) and the actions Verify, Share, Save .cproof and Open on Bench.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProofCapsuleCard(
    card: CapsuleCardUi,
    onVerify: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenOnBench: () -> Unit,
    onToggleLane: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SealGlyph(card.glyph, card.verify, size = 72.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(card.title, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
                MonoText(card.hashText, style = MonoType.value.copy(color = LaneColors.of(card.glyph.hue)), modifier = Modifier.semantics { contentDescription = "Capsule hash" })
                MonoText(originText(card), style = MonoType.caption, maxLines = 1)
            }
        }

        StatusRow(
            ok = card.verify == CapsuleVerifyStatus.Verified,
            failed = card.verify == CapsuleVerifyStatus.Mismatch || card.verify == CapsuleVerifyStatus.Incompatible,
            text = localCheckText(card),
            description = "Local verification",
        )
        StatusRow(
            ok = card.matchesOtherPlatform,
            failed = false,
            text = stringResource(if (card.matchesOtherPlatform) Res.string.capsule_matches_other else Res.string.capsule_no_other),
            description = "Cross-platform verification",
        )
        card.note?.let { MonoText(it, style = MonoType.caption, maxLines = 3) }

        if (card.lanes.isNotEmpty()) {
            MonoText(stringResource(Res.string.capsule_lanes), style = MonoType.caption)
            card.lanes.forEach { lane -> CapsuleLaneRow(lane, onToggle = { onToggleLane(lane.index) }) }
        }

        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val touch = Modifier.heightIn(min = BenchTokens.MinTouch)
            OutlinedButton(onClick = onVerify, enabled = card.verify != CapsuleVerifyStatus.Running, modifier = touch) {
                ActionLabel(stringResource(Res.string.capsule_verify))
            }
            OutlinedButton(onClick = onShare, enabled = card.token.isNotEmpty(), modifier = touch) {
                ActionLabel(stringResource(Res.string.capsule_share))
            }
            OutlinedButton(onClick = onSave, enabled = card.token.isNotEmpty(), modifier = touch) {
                ActionLabel(stringResource(Res.string.capsule_save))
            }
            OutlinedButton(onClick = onOpenOnBench, enabled = card.caseId != null, modifier = touch) {
                ActionLabel(stringResource(Res.string.capsule_open_on_bench))
            }
        }
    }
}

@Composable
private fun ActionLabel(text: String) {
    Text(text, style = MonoType.value, color = BenchTokens.TextPrimary, maxLines = 1, softWrap = false)
}

@Composable
private fun originText(card: CapsuleCardUi): String {
    val platform = CapsuleCardUi.platformLabel(card.originPlatform)
    return when (card.origin) {
        CapsuleOriginKind.LOCAL -> stringResource(Res.string.capsule_origin_sealed, platform)
        CapsuleOriginKind.IMPORTED -> stringResource(Res.string.capsule_origin_imported)
        CapsuleOriginKind.BUNDLED -> stringResource(Res.string.capsule_origin_bundled, platform)
    }
}

@Composable
private fun localCheckText(card: CapsuleCardUi): String = when (card.verify) {
    CapsuleVerifyStatus.Verified -> stringResource(Res.string.capsule_verified_here, groupDigits(card.stepsTotal ?: 0L), card.laneCount)
    CapsuleVerifyStatus.Running -> stringResource(Res.string.capsule_verifying)
    CapsuleVerifyStatus.Idle -> card.verifyDetail ?: stringResource(Res.string.capsule_unverified)
    CapsuleVerifyStatus.Mismatch, CapsuleVerifyStatus.Incompatible -> card.verifyDetail ?: stringResource(Res.string.capsule_mismatch_fallback)
}

/** One result row: a tick, a cross or a dash, then the sentence. Semantics carry the sentence as state. */
@Composable
private fun StatusRow(ok: Boolean, failed: Boolean, text: String, description: String) {
    val (mark, color) = when {
        ok -> "✓" to BenchTokens.TextPrimary
        failed -> "✕" to BenchTokens.Signal
        else -> "–" to BenchTokens.TextMuted
    }
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = description
            stateDescription = text
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        MonoText(mark, style = MonoType.value, color = color)
        Text(text, style = MonoType.caption.copy(color = if (ok) BenchTokens.TextPrimary else BenchTokens.TextMuted), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CapsuleLaneRow(lane: CapsuleLaneUi, onToggle: () -> Unit) {
    val color = LaneColors.of(lane.index)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoText(lane.label, style = MonoType.value, color = color, maxLines = 1)
            if (lane.sealed) MonoText(stringResource(Res.string.capsule_sealed_badge), style = MonoType.caption)
            lane.steps?.let { MonoText(stringResource(Res.string.capsule_lane_steps, groupDigits(it)), style = MonoType.caption, maxLines = 1) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                if (lane.lines.isNotEmpty()) {
                    val label = when {
                        lane.sealed && lane.expanded -> Res.string.capsule_reseal
                        lane.sealed -> Res.string.capsule_unseal
                        lane.expanded -> Res.string.capsule_hide_source
                        else -> Res.string.capsule_show_source
                    }
                    TextButton(onClick = onToggle, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                        Text(stringResource(label), style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
                    }
                }
            }
        }
        if (lane.expanded && lane.lines.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(BenchTokens.Surface, RoundedCornerShape(6.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp)
                    .semantics { contentDescription = "Lane ${lane.label} source" },
            ) {
                lane.lines.forEach { MonoText(it, style = MonoType.code, color = BenchTokens.TextPrimary, maxLines = 1) }
            }
        }
    }
}

/** A verified two-lane capsule for previews. */
internal val PreviewCapsuleCard = CapsuleCardUi(
    id = "cap-1",
    title = "Longest increasing run",
    hashHi = -0x63BE0F55ED418829L,
    origin = CapsuleOriginKind.LOCAL,
    originPlatform = "android",
    verify = CapsuleVerifyStatus.Verified,
    stepsTotal = 37,
    laneCount = 2,
    matchesOtherPlatform = true,
    lanes = listOf(
        CapsuleLaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = listOf("fun solve(a: IntArray): Int {", "    var best = 1", "}"), steps = 18),
        CapsuleLaneUi(1, "Reference", LaneRole.REFERENCE, sealed = true, lines = listOf("fun solve(a: IntArray): Int {", "}"), steps = 19),
    ),
    token = "cp1.preview.00000000",
    caseId = "longest-run",
)

@Preview
@Composable
private fun ProofCapsuleCardPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(12.dp)) {
            ProofCapsuleCard(PreviewCapsuleCard, {}, {}, {}, {}, {})
        }
    }
}

@Preview
@Composable
private fun ProofCapsuleCardMismatchPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(12.dp)) {
            ProofCapsuleCard(
                PreviewCapsuleCard.copy(
                    verify = CapsuleVerifyStatus.Mismatch,
                    verifyDetail = "Mismatch: lane 1 steps expected 19, got 21",
                    matchesOtherPlatform = false,
                    origin = CapsuleOriginKind.IMPORTED,
                ),
                {},
                {},
                {},
                {},
                {},
            )
        }
    }
}
