package dev.counterproof.app.presentation.components.brand

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * The app mark, **Obsidian & Gold · Mismatch Slice**: a round-capped C ribbon cut at 7:30, its upper arc in obsidian,
 * its lower arc in brushed gold shifted along the cut, and a crimson slice capping the gold across the gap — expected in
 * gold, the mismatch in red. On a warm ivory rounded tile. Geometry and colours come from the Figma master
 * ("Icon / Ribbon D", 1024 px artboard) via [CounterproofMarkGeometry], which centres the mark on the tile; the Android
 * adaptive-icon layers and the Desktop `.png` / `.ico` / `.icns` are rendered from the same paths.
 *
 * Drawn with [drawWithCache]: the paths are parsed once per process and the draw lambda allocates nothing.
 */
@Composable
fun CounterproofLogo(modifier: Modifier = Modifier, showBackground: Boolean = true) {
    Box(
        modifier = modifier.drawWithCache {
            val unit = size.minDimension / CounterproofMarkGeometry.ARTBOARD
            val left = (size.width - size.minDimension) / 2f
            val top = (size.height - size.minDimension) / 2f
            val tile = Size(size.minDimension, size.minDimension)
            val edge = CounterproofMarkGeometry.EDGE_WIDTH * unit
            val corner = CornerRadius(CounterproofMarkGeometry.CORNER_RADIUS * unit)
            val innerCorner = CornerRadius((CounterproofMarkGeometry.CORNER_RADIUS - CounterproofMarkGeometry.EDGE_WIDTH) * unit)
            val paper = Brush.verticalGradient(listOf(CounterproofMarkColors.PaperTop, CounterproofMarkColors.PaperBottom), startY = top, endY = top + tile.height)
            val gold = CounterproofMarkGeometry.gold
            val band = CounterproofMarkGeometry.band
            val obsidian = CounterproofMarkGeometry.obsidian
            val goldBrush = Brush.horizontalGradient(listOf(CounterproofMarkColors.GoldStart, CounterproofMarkColors.GoldEnd), startX = 0f, endX = gold.width)
            val obsidianBrush = Brush.verticalGradient(listOf(CounterproofMarkColors.ObsidianTop, CounterproofMarkColors.ObsidianBottom), startY = 0f, endY = obsidian.height)
            val goldPath = CounterproofMarkPaths.gold
            val bandPath = CounterproofMarkPaths.band
            val obsidianPath = CounterproofMarkPaths.obsidian
            onDrawBehind {
                if (showBackground) {
                    drawRoundRect(color = CounterproofMarkColors.Edge, topLeft = Offset(left, top), size = tile, cornerRadius = corner)
                    drawRoundRect(
                        brush = paper,
                        topLeft = Offset(left + edge, top + edge),
                        size = Size(tile.width - 2 * edge, tile.height - 2 * edge),
                        cornerRadius = innerCorner,
                    )
                }
                translate(left, top) {
                    scale(unit, unit, pivot = Offset.Zero) {
                        translate(gold.x, gold.y) { drawPath(goldPath, goldBrush) }
                        translate(band.x, band.y) { drawPath(bandPath, CounterproofMarkColors.Crimson) }
                        translate(obsidian.x, obsidian.y) { drawPath(obsidianPath, obsidianBrush) }
                    }
                }
            }
        },
    )
}

/** The mark's palette, from the Figma master. */
internal object CounterproofMarkColors {
    val PaperTop = Color(0xFFF6F4EE)
    val PaperBottom = Color(0xFFEFECE4)
    val Edge = Color(0xFFE2DDD2)
    val ObsidianTop = Color(0xFF1F2430)
    val ObsidianBottom = Color(0xFF111318)
    val GoldStart = Color(0xFFD89A1C)
    val GoldEnd = Color(0xFFB5780C)
    val Crimson = Color(0xFFD63638)
}

/** [CounterproofMarkGeometry]'s path data parsed once per process. */
private object CounterproofMarkPaths {
    val gold: Path by lazy { parse(CounterproofMarkGeometry.gold.pathData) }
    val band: Path by lazy { parse(CounterproofMarkGeometry.band.pathData) }
    val obsidian: Path by lazy { parse(CounterproofMarkGeometry.obsidian.pathData) }

    private fun parse(data: String): Path = PathParser().parsePathString(data).toPath()
}

@Preview
@Composable
private fun CounterproofLogoPreview() {
    Row {
        CounterproofLogo(Modifier.size(96.dp))
        Spacer(Modifier.width(16.dp))
        CounterproofLogo(Modifier.size(36.dp))
        Spacer(Modifier.width(16.dp))
        CounterproofLogo(Modifier.size(96.dp), showBackground = false)
    }
}
