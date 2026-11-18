package dev.counterproof.app.presentation.components.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType

/**
 * The Ledger's per-family breakdown (blueprint F5): one tile per fault family with its label, `won / played`, mean
 * Efficiency when there is one and a slim win-rate bar. Families never played are muted and read "Not yet probed", so
 * coverage gaps show at a glance.
 *
 * It lays tiles out in [columns] plain rows (not a lazy grid), so it can sit inside a scrolling column. Semantics: the
 * grid is "Fault family breakdown"; each tile has its label as description and [FamilyTileUi.stateText] as state.
 */
@Composable
fun FamilyGrid(
    families: List<FamilyTileUi>,
    modifier: Modifier = Modifier,
    columns: Int = 2,
) {
    val perRow = columns.coerceAtLeast(1)
    Column(
        modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Fault family breakdown" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        families.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { tile -> FamilyTile(tile, Modifier.weight(1f)) }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FamilyTile(tile: FamilyTileUi, modifier: Modifier = Modifier) {
    val fraction = tile.winRate
    Column(
        modifier
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = tile.label
                stateDescription = tile.stateText
            }
            .alpha(if (tile.probed) 1f else MUTED_ALPHA)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MonoText(tile.label, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1)
        if (tile.probed) {
            val efficiency = tile.meanEfficiency?.let { " · Eff $it" } ?: ""
            MonoText("${tile.won} / ${tile.played} won$efficiency", style = MonoType.caption, maxLines = 1)
        } else {
            MonoText(FamilyTileUi.NOT_PROBED, style = MonoType.caption, maxLines = 1)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .drawWithCache {
                    val radius = CornerRadius(size.height / 2f)
                    val track = BenchTokens.GaugeTrack
                    val fill = BenchTokens.GaugeFill
                    val fillSize = Size(size.width * fraction, size.height)
                    onDrawBehind {
                        drawRoundRect(track, cornerRadius = radius)
                        if (fraction > 0f) drawRoundRect(fill, Offset.Zero, fillSize, radius)
                    }
                },
        )
    }
}

private const val MUTED_ALPHA = 0.5f

@Preview
@Composable
private fun FamilyGridPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(8.dp)) {
            FamilyGrid(
                FaultFamilies.canonical.mapIndexed { i, id ->
                    if (i % 3 == 0) FamilyTileUi(id, FaultFamilies.label(id), played = 3, won = i % 4, meanEfficiency = 60 + i) else FamilyTileUi(id, FaultFamilies.label(id))
                },
            )
        }
    }
}
