package dev.counterproof.app.presentation.components.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.family_tile_stat
import dev.counterproof.app.generated.resources.family_tile_stat_plain
import dev.counterproof.app.generated.resources.ledger_not_started
import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * Progress's `BUG TYPE MASTERY` grid (blueprint F5): one solid `bgSurface` tile with a 1 dp `borderSubtle` hairline
 * per explored bug type, with its label, `2/2 · 92% efficiency` and a slim 3 dp mastery bar (mint from 80%, blue from
 * 50%, coral below) on an 18% tint of the same colour. Bug types never played sit quieter on `bgRail` behind a dashed
 * 1 dp `borderSubtle` outline, read `Not started` and draw no bar, so real progress pops.
 *
 * It lays tiles out in [columns] plain rows (not a lazy grid), so it can sit inside a scrolling column. Semantics: the
 * grid is "Bug type mastery"; each tile has its label as description and [FamilyTileUi.stateText] as state.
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
            .semantics { contentDescription = "Bug type mastery" },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        families.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile -> FamilyTile(tile, Modifier.weight(1f).fillMaxHeight()) }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The mastery bar's colour for a fraction in `0..1`: mint from 80%, blue from 50%, coral below. */
internal fun masteryColor(fraction: Float): Color = when {
    fraction >= 0.8f -> CounterproofColors.solved
    fraction >= 0.5f -> CounterproofColors.buggyAccent
    else -> CounterproofColors.closenessHot
}

@Composable
private fun FamilyTile(tile: FamilyTileUi, modifier: Modifier = Modifier) {
    val fraction = tile.masteryFraction
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .heightIn(min = 76.dp)
            .clip(shape)
            .then(
                if (tile.probed) {
                    Modifier.background(CounterproofColors.bgSurface).border(1.dp, CounterproofColors.borderSubtle, shape)
                } else {
                    Modifier.background(CounterproofColors.bgRail).dashedOutline(14.dp)
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = tile.label
                stateDescription = tile.stateText
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(tile.label, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (tile.probed) {
            val stat = tile.meanEfficiency?.let { stringResource(Res.string.family_tile_stat, tile.won, tile.played, it) }
                ?: stringResource(Res.string.family_tile_stat_plain, tile.won, tile.played)
            Text(stat, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .drawWithCache {
                        val radius = CornerRadius(size.height / 2f)
                        val fill = masteryColor(fraction)
                        val track = fill.copy(alpha = 0.18f)
                        // A short sliver keeps a 0% bar visible as a coral tick.
                        val fillSize = Size(maxOf(size.width * fraction, size.height * 2f), size.height)
                        onDrawBehind {
                            drawRoundRect(track, cornerRadius = radius)
                            drawRoundRect(fill, Offset.Zero, fillSize, radius)
                        }
                    },
            )
        } else {
            Text(stringResource(Res.string.ledger_not_started), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
        }
    }
}

/** A dashed 1 dp `borderSubtle` outline inset by half a stroke: the quiet edge of a `Not started` tile. */
private fun Modifier.dashedOutline(radius: Dp): Modifier = drawWithCache {
    val strokeWidth = 1.dp.toPx()
    val stroke = Stroke(width = strokeWidth, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
    val half = strokeWidth / 2f
    val topLeft = Offset(half, half)
    val outline = Size(size.width - strokeWidth, size.height - strokeWidth)
    val corner = CornerRadius(radius.toPx() - half)
    onDrawBehind { drawRoundRect(CounterproofColors.borderSubtle, topLeft = topLeft, size = outline, cornerRadius = corner, style = stroke) }
}

@Preview
@Composable
private fun FamilyGridPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgCanvas).padding(16.dp)) {
            FamilyGrid(
                FaultFamilies.canonical.mapIndexed { i, id ->
                    if (i % 3 == 0) FamilyTileUi(id, FaultFamilies.label(id), played = 3, won = i % 4, meanEfficiency = 40 + i * 4) else FamilyTileUi(id, FaultFamilies.label(id))
                },
                columns = 3,
            )
        }
    }
}
