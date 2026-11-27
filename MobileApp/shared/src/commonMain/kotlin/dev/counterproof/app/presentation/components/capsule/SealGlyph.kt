package dev.counterproof.app.presentation.components.capsule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.proof_glyph_cd
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/**
 * A proof card's glyph (blueprint Section 7.2, restyled for the North Star): a 7 by 7 matrix of rounded dots on a
 * `bgRail` rounded plate, mirrored left to right and top to bottom so it always reads balanced. The 15 free cells of
 * one quadrant (the centre is always on) come from [SealGlyphBits.cells]; each concentric ring of the matrix takes one
 * of `expectedAccent`, `buggyAccent` and `solved`, rotated by [SealGlyphBits.hue]. Same hash, same picture, everywhere.
 *
 * No glow and no outline: [status] only dims the dots while verifying and is reported through semantics (the Verified
 * / Mismatch badge sits next to the glyph). Everything is built in the `drawWithCache` block, keyed on size and the
 * inputs; the draw lambda allocates nothing. Semantics: "Proof glyph" with the status as state description.
 */
@Composable
fun SealGlyph(
    bits: SealGlyphBits,
    status: CapsuleVerifyStatus,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
) {
    val state = glyphStateDescription(status)
    val description = stringResource(Res.string.proof_glyph_cd)
    Spacer(
        modifier
            .size(size)
            .semantics {
                contentDescription = description
                stateDescription = state
            }
            .drawWithCache {
                val s = min(this.size.width, this.size.height)
                val plateTopLeft = Offset((this.size.width - s) / 2f, (this.size.height - s) / 2f)
                val plateSize = Size(s, s)
                val plateCorner = CornerRadius(s * 0.22f)
                val pad = s * 0.16f
                val pitch = (s - 2f * pad) / GRID
                val dot = pitch * 0.72f
                val dotSize = Size(dot, dot)
                val dotCorner = CornerRadius(dot * 0.32f)
                val alpha = if (status == CapsuleVerifyStatus.Running) 0.45f else 1f
                val palette = glyphPalette(bits.hue, alpha)

                val xs = FloatArray(GRID * GRID)
                val ys = FloatArray(GRID * GRID)
                val colors = arrayOfNulls<Color>(GRID * GRID)
                var count = 0
                for (r in 0 until GRID) {
                    for (c in 0 until GRID) {
                        if (glyphCellOn(bits, r, c)) {
                            xs[count] = plateTopLeft.x + pad + c * pitch + (pitch - dot) / 2f
                            ys[count] = plateTopLeft.y + pad + r * pitch + (pitch - dot) / 2f
                            colors[count] = palette[ringOf(r, c)]
                            count++
                        }
                    }
                }
                val filled = count
                val plateFill = CounterproofColors.bgRail

                onDrawBehind {
                    drawRoundRect(plateFill, plateTopLeft, plateSize, plateCorner)
                    for (k in 0 until filled) drawRoundRect(colors[k]!!, Offset(xs[k], ys[k]), dotSize, dotCorner)
                }
            },
    )
}

private const val GRID = 7
private const val HALF = 3

/** The concentric ring of cell ([r], [c]): 0 on the outer edge … 3 at the centre. */
private fun ringOf(r: Int, c: Int): Int = min(min(r, GRID - 1 - r), min(c, GRID - 1 - c))

/** Outer → inner: three accents rotated by [hue]; the centre ring shares the innermost colour. */
private fun glyphPalette(hue: Int, alpha: Float): Array<Color> {
    val accents = arrayOf(CounterproofColors.expectedAccent, CounterproofColors.buggyAccent, CounterproofColors.solved)
    val shift = ((hue % 3) + 3) % 3
    return Array(HALF + 1) { ring -> accents[(min(ring, 2) + shift) % 3].copy(alpha = alpha) }
}

/**
 * Whether cell ([r], [c]) of the 7 by 7 matrix is on: the matrix is mirrored both ways, so only the 4 by 4 quadrant
 * matters; its 15 cells other than the centre map one-to-one onto the 15 bits of [SealGlyphBits.cells].
 */
internal fun glyphCellOn(bits: SealGlyphBits, r: Int, c: Int): Boolean {
    val fr = min(r, GRID - 1 - r)
    val fc = min(c, GRID - 1 - c)
    if (fr == HALF && fc == HALF) return true
    val k = fr * (HALF + 1) + fc
    return bits.filled(k / SealGlyphBits.ROWS, k % SealGlyphBits.ROWS)
}

/** "Verified": the glyph's state description for tests and screen readers. */
internal fun glyphStateDescription(status: CapsuleVerifyStatus): String = when (status) {
    CapsuleVerifyStatus.Idle -> "Not verified"
    CapsuleVerifyStatus.Running -> "Verifying"
    CapsuleVerifyStatus.Verified -> "Verified"
    CapsuleVerifyStatus.Mismatch -> "Mismatch"
    CapsuleVerifyStatus.Incompatible -> "Incompatible"
}

@Preview
@Composable
private fun SealGlyphPreview() {
    CounterproofPreviewTheme {
        Row(Modifier.background(CounterproofColors.bgSurface).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SealGlyph(SealGlyphBits.of(0x1A2B3C4D5E6F7788L), CapsuleVerifyStatus.Verified, size = 112.dp)
            SealGlyph(SealGlyphBits.of(0x7F00FF00AA55L), CapsuleVerifyStatus.Mismatch)
            SealGlyph(SealGlyphBits.of(-0x1234567890ABCDEFL), CapsuleVerifyStatus.Idle, size = 40.dp)
        }
    }
}
