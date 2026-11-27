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
 * The locked app mark, **Fault-Line C · Coral Edition**: a white upper C arc and an obsidian lower arc shifted along the
 * fault, on a vivid coral rounded square. Geometry and colours are copied from the Figma master (1024 px artboard), and
 * the Android adaptive-icon drawables use the same paths.
 *
 * Drawn with [drawWithCache]: the paths are parsed once per process and the draw lambda allocates nothing.
 */
@Composable
fun FaultLineCLogo(modifier: Modifier = Modifier, showBackground: Boolean = true) {
    Box(
        modifier = modifier.drawWithCache {
            val unit = size.minDimension / FaultLineCMark.ARTBOARD
            val left = (size.width - size.minDimension) / 2f
            val top = (size.height - size.minDimension) / 2f
            val corner = CornerRadius(FaultLineCMark.CORNER_RADIUS * unit)
            val background = Brush.linearGradient(
                colors = listOf(FaultLineCMark.CoralStart, FaultLineCMark.CoralEnd),
                start = Offset(left, top),
                end = Offset(left + size.minDimension, top + size.minDimension),
            )
            onDrawBehind {
                if (showBackground) {
                    drawRoundRect(brush = background, topLeft = Offset(left, top), size = Size(size.minDimension, size.minDimension), cornerRadius = corner)
                }
                translate(left, top) {
                    scale(unit, unit, pivot = Offset.Zero) {
                        translate(FaultLineCMark.UPPER_X, FaultLineCMark.UPPER_Y) { drawPath(FaultLineCMark.upper, FaultLineCMark.White) }
                        translate(FaultLineCMark.LOWER_X, FaultLineCMark.LOWER_Y) { drawPath(FaultLineCMark.lower, FaultLineCMark.Obsidian) }
                        translate(FaultLineCMark.BAR_X, FaultLineCMark.BAR_Y) { drawPath(FaultLineCMark.bar, FaultLineCMark.Obsidian) }
                    }
                }
            }
        },
    )
}

/** The Coral Edition master, in the Figma artboard's 1024 px space. */
internal object FaultLineCMark {
    const val ARTBOARD = 1024f
    const val CORNER_RADIUS = 224f

    val CoralStart = Color(0xFFFF6340)
    val CoralEnd = Color(0xFFD93818)
    val White = Color(0xFFFFFFFF)
    val Obsidian = Color(0xFF111318)

    const val UPPER_X = 192f
    const val UPPER_Y = 150f
    const val LOWER_X = 295.43f
    const val LOWER_Y = 643.47f
    const val BAR_X = 263.94f
    const val BAR_Y = 624.53f

    val upper: Path by lazy {
        parse(
            "M223.2861,23.1141C288.9916,-2.1082 360.8007,-6.8144 429.2363,9.615C497.672,26.0445 559.5183,62.8373 " +
                "606.6123,115.1395L490.6816,219.5301C464.6993,190.6725 430.5773,170.371 392.8193,161.3055C355.0615," +
                "152.2401 315.4423,154.8364 279.1904,168.7518C242.9386,182.6671 211.7579,207.2475 189.7637,239.2488" +
                "C167.7694,271.2503 155.9951,309.1689 155.9951,347.9998C155.9951,376.4118 162.2998,404.3348 174.2979," +
                "429.8094L38.9414,507.9568C13.4508,458.7057 0,403.8742 0,347.9998C0,277.6197 21.3396,208.8936 " +
                "61.2031,150.8914C101.0668,92.8891 157.5807,48.3364 223.2861,23.1141Z",
        )
    }

    val lower: Path by lazy {
        parse(
            "M520.1797,104.3896C473.0856,156.6918 411.2394,193.4856 342.8037,209.915C274.368,226.3445 202.559," +
                "221.6374 136.8535,196.415C83.9914,176.1229 37.0791,143.319 0,101.0654L140.0674,20.1982C155.8037," +
                "33.0582 173.5698,43.413 192.7578,50.7783C229.0096,64.6936 268.629,67.29 306.3867,58.2246C344.1446," +
                "49.1591 378.2667,28.8575 404.249,0L520.1797,104.3896Z",
        )
    }

    val bar: Path by lazy {
        parse(
            "M135.3584,0C145.6018,14.7483 157.8031,27.9029 171.5566,39.1426L31.4893,120.0098C22.4806,109.7439 " +
                "14.0518,98.9206 6.2598,87.583C4.1196,84.469 2.0329,81.3238 0,78.1494L135.3584,0Z",
        )
    }

    private fun parse(data: String): Path = PathParser().parsePathString(data).toPath()
}

@Preview
@Composable
private fun FaultLineCLogoPreview() {
    Row {
        FaultLineCLogo(Modifier.size(96.dp))
        Spacer(Modifier.width(16.dp))
        FaultLineCLogo(Modifier.size(36.dp))
        Spacer(Modifier.width(16.dp))
        FaultLineCLogo(Modifier.size(96.dp), showBackground = false)
    }
}
