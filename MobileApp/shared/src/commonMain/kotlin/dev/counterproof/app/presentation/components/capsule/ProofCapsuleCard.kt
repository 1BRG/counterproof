package dev.counterproof.app.presentation.components.capsule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.capsule_code_hidden
import dev.counterproof.app.generated.resources.capsule_hash_line
import dev.counterproof.app.generated.resources.capsule_hide_source
import dev.counterproof.app.generated.resources.capsule_import_another_short
import dev.counterproof.app.generated.resources.capsule_import_verifying
import dev.counterproof.app.generated.resources.capsule_incompatible_badge
import dev.counterproof.app.generated.resources.capsule_lane_steps
import dev.counterproof.app.generated.resources.capsule_lanes
import dev.counterproof.app.generated.resources.capsule_matches_other
import dev.counterproof.app.generated.resources.capsule_mismatch_badge
import dev.counterproof.app.generated.resources.capsule_mismatch_fallback
import dev.counterproof.app.generated.resources.capsule_no_other
import dev.counterproof.app.generated.resources.capsule_open_puzzle
import dev.counterproof.app.generated.resources.capsule_origin_bundled
import dev.counterproof.app.generated.resources.capsule_origin_imported
import dev.counterproof.app.generated.resources.capsule_origin_sealed
import dev.counterproof.app.generated.resources.capsule_row_origin
import dev.counterproof.app.generated.resources.capsule_row_other
import dev.counterproof.app.generated.resources.capsule_row_steps
import dev.counterproof.app.generated.resources.capsule_row_this_device
import dev.counterproof.app.generated.resources.capsule_save_file
import dev.counterproof.app.generated.resources.capsule_share_token
import dev.counterproof.app.generated.resources.capsule_show_source
import dev.counterproof.app.generated.resources.capsule_steps_value
import dev.counterproof.app.generated.resources.capsule_unverified
import dev.counterproof.app.generated.resources.capsule_verified_here
import dev.counterproof.app.generated.resources.capsule_verified_offline
import dev.counterproof.app.generated.resources.capsule_verify
import dev.counterproof.app.generated.resources.capsule_verifying
import dev.counterproof.app.generated.resources.code_source_description
import dev.counterproof.app.generated.resources.solve_buggy_code
import dev.counterproof.app.generated.resources.solve_expected
import dev.counterproof.app.presentation.components.replay.groupDigits
import dev.counterproof.app.presentation.components.studio.CodeLineUi
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.SyntaxCodeCard
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Proof Card. */
object ProofCardTags {
    /** The `Show code` / `Hide code` pill of code version [index]. */
    fun codeToggle(index: Int): String = "proof_card_code_toggle_$index"
}

/**
 * The Proof Card (blueprint Section 7.2, North Star Frame 10): a centred 112 dp [SealGlyph] plate (92 dp with tighter
 * vertical gaps on Compact, so the summary and the primary action stay in the first phone viewport), the mint
 * `✓ Verified Offline on This Device` badge (coral `Mismatch` when it did not reproduce), the serif title and the mono
 * `cproof · 9C41-F0AA-12BE-77D3` hash; an inset `bgRail` summary (origin, steps, this device, other platform); the
 * code versions with `Show code` / `Hide code`; one warm-white `Save .cproof File` and the tonal Share Token,
 * Open Puzzle, Verify and Import Another actions. Engine sentences pass through [ProofText.clean].
 */
@Composable
fun ProofCapsuleCard(
    card: CapsuleCardUi,
    onVerify: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenOnBench: () -> Unit,
    onToggleLane: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onImportAnother: (() -> Unit)? = null,
) {
    val compact = LocalAppWindowClass.current == AppWindowClass.Compact
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .padding(horizontal = 24.dp, vertical = if (compact) 22.dp else 28.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 11.dp else 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SealGlyph(card.glyph, card.verify, size = if (compact) 92.dp else 112.dp)
        VerifyBadge(card.verify)
        Text(
            card.title,
            style = CounterproofTypography.titleDesktop,
            color = CounterproofColors.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(Res.string.capsule_hash_line, card.hashText),
            style = CounterproofTypography.codeInline,
            color = CounterproofColors.textMuted,
            modifier = Modifier.semantics { contentDescription = "Proof hash" },
        )

        SummaryBlock(card)

        if (card.lanes.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Overline(stringResource(Res.string.capsule_lanes))
                card.lanes.forEach { lane -> CodeVersionRow(lane, onToggle = { onToggleLane(lane.index) }) }
            }
        }

        Spacer(Modifier.height(4.dp))
        PrimaryPillButton(
            text = stringResource(Res.string.capsule_save_file),
            onClick = onSave,
            enabled = card.token.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TonalPillButton(stringResource(Res.string.capsule_share_token), onShare, Modifier.weight(1f), enabled = card.token.isNotEmpty())
            TonalPillButton(stringResource(Res.string.capsule_open_puzzle), onOpenOnBench, Modifier.weight(1f), enabled = card.caseId != null)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TonalPillButton(
                stringResource(Res.string.capsule_verify),
                onVerify,
                Modifier.weight(1f),
                enabled = card.verify != CapsuleVerifyStatus.Running,
                height = 40.dp,
            )
            if (onImportAnother != null) {
                TonalPillButton(stringResource(Res.string.capsule_import_another_short), onImportAnother, Modifier.weight(1f), height = 40.dp)
            }
        }
    }
}

/** Mint `✓ Verified Offline on This Device`, coral `Mismatch` / `Incompatible`, or a quiet neutral pill. */
@Composable
private fun VerifyBadge(status: CapsuleVerifyStatus) {
    when (status) {
        CapsuleVerifyStatus.Verified -> MetaPill(
            "✓ " + stringResource(Res.string.capsule_verified_offline),
            fill = CounterproofColors.solvedTint,
            ink = CounterproofColors.solved,
        )

        CapsuleVerifyStatus.Mismatch -> MetaPill(stringResource(Res.string.capsule_mismatch_badge), fill = CounterproofColors.errorTint, ink = CounterproofColors.error)

        CapsuleVerifyStatus.Incompatible -> MetaPill(stringResource(Res.string.capsule_incompatible_badge), fill = CounterproofColors.errorTint, ink = CounterproofColors.error)

        CapsuleVerifyStatus.Running -> MetaPill(stringResource(Res.string.capsule_import_verifying))

        CapsuleVerifyStatus.Idle -> MetaPill(stringResource(Res.string.capsule_unverified))
    }
}

/** The inset `bgRail` block: origin, steps, this device's check and the other platform's. */
@Composable
private fun SummaryBlock(card: CapsuleCardUi) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgRail)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SummaryRow(stringResource(Res.string.capsule_row_origin), originText(card))
        card.stepsTotal?.let { steps ->
            SummaryRow(stringResource(Res.string.capsule_row_steps), stringResource(Res.string.capsule_steps_value, groupDigits(steps), card.laneCount), mono = true)
        }
        val local = localCheckText(card)
        SummaryRow(
            stringResource(Res.string.capsule_row_this_device),
            local,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = "Local verification"
                stateDescription = local
            },
            ink = when (card.verify) {
                CapsuleVerifyStatus.Verified -> CounterproofColors.solved
                CapsuleVerifyStatus.Mismatch, CapsuleVerifyStatus.Incompatible -> CounterproofColors.error
                else -> CounterproofColors.textPrimary
            },
        )
        val other = stringResource(if (card.matchesOtherPlatform) Res.string.capsule_matches_other else Res.string.capsule_no_other)
        SummaryRow(
            stringResource(Res.string.capsule_row_other),
            other,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = "Cross-platform verification"
                stateDescription = other
            },
        )
        card.note?.let { note ->
            Text(ProofText.clean(note), style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 3)
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    ink: androidx.compose.ui.graphics.Color = CounterproofColors.textPrimary,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, modifier = Modifier.width(104.dp), maxLines = 1)
        Text(
            value,
            style = if (mono) CounterproofTypography.codeInline else CounterproofTypography.uiCaption,
            color = ink,
            modifier = Modifier.weight(1f),
        )
    }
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

    CapsuleVerifyStatus.Idle -> card.verifyDetail?.let(ProofText::clean) ?: stringResource(Res.string.capsule_unverified)

    CapsuleVerifyStatus.Mismatch, CapsuleVerifyStatus.Incompatible ->
        card.verifyDetail?.let(ProofText::clean) ?: stringResource(Res.string.capsule_mismatch_fallback)
}

/** `Buggy Code` / `Expected` / the version's own label. */
@Composable
internal fun codeVersionName(lane: CapsuleLaneUi): String = when (lane.role) {
    LaneRole.SUSPECT -> stringResource(Res.string.solve_buggy_code)
    LaneRole.REFERENCE -> stringResource(Res.string.solve_expected)
    else -> ProofText.clean(lane.label)
}

@Composable
private fun CodeVersionRow(lane: CapsuleLaneUi, onToggle: () -> Unit) {
    val name = codeVersionName(lane)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CounterproofColors.bgRail)
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(name, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
            lane.steps?.let {
                Text(stringResource(Res.string.capsule_lane_steps, groupDigits(it)), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
            }
            if (lane.sealed && !lane.expanded) {
                Text(stringResource(Res.string.capsule_code_hidden), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
            }
            Box(Modifier.weight(1f))
            if (lane.lines.isNotEmpty()) {
                TonalPillButton(
                    text = stringResource(if (lane.expanded) Res.string.capsule_hide_source else Res.string.capsule_show_source),
                    onClick = onToggle,
                    modifier = Modifier.testTag(ProofCardTags.codeToggle(lane.index)),
                    height = 36.dp,
                )
            }
        }
        if (lane.expanded && lane.lines.isNotEmpty()) {
            SyntaxCodeCard(
                lines = lane.lines.mapIndexed { i, text -> CodeLineUi(i + 1, text) },
                contentDescription = stringResource(Res.string.code_source_description, name),
                modifier = Modifier.widthIn(max = 880.dp),
            )
        }
    }
}

/** A verified two-version proof for previews. */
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

@Preview(widthDp = 480, heightDp = 960)
@Composable
private fun ProofCapsuleCardPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgCanvas).padding(16.dp)) {
            ProofCapsuleCard(PreviewCapsuleCard, {}, {}, {}, {}, {}, onImportAnother = {})
        }
    }
}

@Preview(widthDp = 480, heightDp = 960)
@Composable
private fun ProofCapsuleCardMismatchPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgCanvas).padding(16.dp)) {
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
