package dev.counterproof.app.presentation.components.capsule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import kotlin.math.min

/**
 * A capsule's seal (blueprint Section 7.2): [SealGlyphBits.rings] concentric strokes around a rounded square holding a
 * 5 by 5 grid mirrored left to right (cell `(r, c)` is on when `bits.filled(min(c, 4 - c), r)`), all in
 * `LaneColors.of(bits.hue)`.
 *
 * [status] adds the verification ring: [CapsuleVerifyStatus.Verified] draws a crisp outer ring and a tick badge,
 * [CapsuleVerifyStatus.Mismatch] a dashed `Signal` ring; Idle, Running and Incompatible draw none.
 *
 * Everything (radii, cell positions, strokes, the tick path) is built in the `drawWithCache` block, keyed on size and
 * the inputs; the draw lambda allocates nothing. Semantics: "Seal glyph" with the status as state description.
 */
@Composable
fun SealGlyph(
    bits: SealGlyphBits,
    status: CapsuleVerifyStatus,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
) {
    val hue = LaneColors.of(bits.hue)
    val state = glyphStateDescription(status, bits)
    Spacer(
        modifier
            .size(size)
            .semantics {
                contentDescription = "Seal glyph"
                stateDescription = state
            }
            .drawWithCache {
                val s = min(this.size.width, this.size.height)
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val stroke = s * 0.022f
                val ringStroke = Stroke(width = stroke)

                // Concentric rings between the square and the verification ring, brighter outwards.
                val rings = bits.rings.coerceIn(1, 4)
                val ringInner = s * 0.31f
                val ringOuter = s * 0.415f
                val radii = FloatArray(rings) { i -> if (rings == 1) ringOuter else ringInner + (ringOuter - ringInner) * i / (rings - 1) }
                val ringColors = Array(rings) { i -> hue.copy(alpha = 0.35f + 0.55f * (i + 1) / rings) }

                // The rounded square and its 5 by 5 mirrored grid.
                val side = s * 0.40f
                val squareTopLeft = Offset(center.x - side / 2f, center.y - side / 2f)
                val squareSize = Size(side, side)
                val corner = CornerRadius(side * 0.16f)
                val pad = side * 0.1f
                val pitch = (side - 2f * pad) / GRID
                val cell = pitch * 0.84f
                val cellSize = Size(cell, cell)
                val xs = FloatArray(GRID * GRID)
                val ys = FloatArray(GRID * GRID)
                var count = 0
                for (r in 0 until GRID) {
                    for (c in 0 until GRID) {
                        if (bits.filled(min(c, GRID - 1 - c), r)) {
                            xs[count] = squareTopLeft.x + pad + c * pitch + (pitch - cell) / 2f
                            ys[count] = squareTopLeft.y + pad + r * pitch + (pitch - cell) / 2f
                            count++
                        }
                    }
                }
                val filled = count
                val squareFill = BenchTokens.SurfaceRaised
                val squareBorder = hue.copy(alpha = 0.6f)

                // Verification ring and tick badge.
                val verifyRadius = s / 2f - stroke * 1.6f
                val solid = Stroke(width = stroke * 1.3f)
                val dashed = Stroke(width = stroke * 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.05f, s * 0.035f)))
                val badgeR = s * 0.12f
                val badgeCenter = Offset(center.x + verifyRadius * 0.7071f, center.y + verifyRadius * 0.7071f)
                val tick = Path().apply {
                    moveTo(badgeCenter.x - badgeR * 0.45f, badgeCenter.y + badgeR * 0.02f)
                    lineTo(badgeCenter.x - badgeR * 0.1f, badgeCenter.y + badgeR * 0.38f)
                    lineTo(badgeCenter.x + badgeR * 0.5f, badgeCenter.y - badgeR * 0.36f)
                }
                val tickStroke = Stroke(width = stroke * 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val crisp = BenchTokens.TextPrimary
                val signal = BenchTokens.Signal
                val badgeFill = BenchTokens.Surface

                onDrawBehind {
                    for (i in 0 until rings) drawCircle(ringColors[i], radii[i], center, style = ringStroke)
                    drawRoundRect(squareFill, squareTopLeft, squareSize, corner)
                    drawRoundRect(squareBorder, squareTopLeft, squareSize, corner, style = ringStroke)
                    for (k in 0 until filled) drawRect(hue, Offset(xs[k], ys[k]), cellSize)
                    when (status) {
                        CapsuleVerifyStatus.Verified -> {
                            drawCircle(crisp, verifyRadius, center, style = solid)
                            drawCircle(badgeFill, badgeR, badgeCenter)
                            drawCircle(crisp, badgeR, badgeCenter, style = solid)
                            drawPath(tick, crisp, style = tickStroke)
                        }

                        CapsuleVerifyStatus.Mismatch -> drawCircle(signal, verifyRadius, center, style = dashed)

                        CapsuleVerifyStatus.Idle, CapsuleVerifyStatus.Running, CapsuleVerifyStatus.Incompatible -> Unit
                    }
                }
            },
    )
}

private const val GRID = 5

/** "Verified · 3 rings" — the glyph's state description for tests and screen readers. */
internal fun glyphStateDescription(status: CapsuleVerifyStatus, bits: SealGlyphBits): String {
    val verify = when (status) {
        CapsuleVerifyStatus.Idle -> "Not verified"
        CapsuleVerifyStatus.Running -> "Verifying"
        CapsuleVerifyStatus.Verified -> "Verified"
        CapsuleVerifyStatus.Mismatch -> "Mismatch"
        CapsuleVerifyStatus.Incompatible -> "Incompatible"
    }
    return "$verify · ${bits.rings} rings"
}

@Preview
@Composable
private fun SealGlyphPreview() {
    AppTheme(isDarkMode = true) {
        Row(Modifier.background(BenchTokens.Surface).padding(8.dp)) {
            SealGlyph(SealGlyphBits.of(0x1A2B3C4D5E6F7788L), CapsuleVerifyStatus.Verified)
            SealGlyph(SealGlyphBits.of(0x7F00FF00AA55L), CapsuleVerifyStatus.Mismatch)
            SealGlyph(SealGlyphBits.of(-0x1234567890ABCDEFL), CapsuleVerifyStatus.Idle)
        }
    }
}
