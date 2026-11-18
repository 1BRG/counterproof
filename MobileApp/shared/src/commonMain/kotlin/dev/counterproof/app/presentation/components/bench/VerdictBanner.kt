package dev.counterproof.app.presentation.components.bench

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_witness_minimal_probe
import dev.counterproof.app.generated.resources.verdict_contract
import dev.counterproof.app.generated.resources.verdict_reducing
import dev.counterproof.app.generated.resources.verdict_split
import dev.counterproof.app.generated.resources.verdict_witness
import dev.counterproof.app.generated.resources.verdict_witness_minimal
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.GhostUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import dev.counterproof.app.presentation.screens.bench.SplitUi
import dev.counterproof.app.presentation.screens.bench.WitnessUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * The one-line verdict above the Gauge, most important first: the ghost replay, a reduction in progress, the stored
 * witness, a fresh split, or the Out-of-Contract rule. Hidden when there is nothing to say. [grade] is the grade of the
 * probe the verdict is about.
 */
@Composable
fun VerdictBanner(
    grade: AttemptGrade?,
    split: SplitUi?,
    reduction: ReductionUi?,
    witness: WitnessUi?,
    contractMessage: String?,
    ghost: GhostUi?,
    reducing: Boolean,
    modifier: Modifier = Modifier,
) {
    val content: Triple<String, String?, Color>? = when {
        ghost != null -> Triple(ghost.text, null, BenchTokens.TextPrimary)

        reducing && reduction != null -> Triple(
            stringResource(Res.string.verdict_reducing, reduction.pass.ifEmpty { "…" }, reduction.fromElements, reduction.toElements),
            null,
            BenchTokens.Signal,
        )

        witness != null && split != null -> Triple(
            stringResource(
                if (witness.minimal) Res.string.verdict_witness_minimal else Res.string.verdict_witness,
                witness.foundElements,
                witness.minimalElements,
            ),
            stringResource(Res.string.bench_witness_minimal_probe, witness.minimalText),
            BenchTokens.Signal,
        )

        split != null -> Triple(stringResource(Res.string.verdict_split, split.text), null, BenchTokens.Signal)

        contractMessage != null -> Triple(stringResource(Res.string.verdict_contract, contractMessage), null, BenchTokens.Contract)

        else -> null
    }
    AnimatedVisibility(visible = content != null, modifier = modifier) {
        if (content == null) return@AnimatedVisibility
        Row(
            Modifier
                .fillMaxWidth()
                .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
                .border(1.dp, content.third.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ghost == null && (split != null || contractMessage != null)) GradeChip(grade)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MonoText(content.first, color = content.third, maxLines = 2)
                content.second?.let { MonoText(it, style = MonoType.caption, maxLines = 2) }
            }
        }
    }
}

@Preview
@Composable
private fun VerdictBannerPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VerdictBanner(AttemptGrade.Witness, SplitUi(SplitKind.OUTPUT, "Suspect 3 · Reference 2"), null, null, null, null, reducing = false)
            VerdictBanner(
                AttemptGrade.Witness,
                SplitUi(SplitKind.OUTPUT, "Suspect 3 · Reference 2"),
                null,
                WitnessUi("w", 9, 2, minimal = true, minimalText = "[0, 0]"),
                null,
                null,
                reducing = false,
            )
            VerdictBanner(AttemptGrade.OutOfContract, null, null, null, "values must be within -1000..1000", null, reducing = false)
        }
    }
}
