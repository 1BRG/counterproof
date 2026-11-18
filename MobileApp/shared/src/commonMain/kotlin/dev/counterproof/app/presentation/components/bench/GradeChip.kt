package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.grade_advance
import dev.counterproof.app.generated.resources.grade_drift
import dev.counterproof.app.generated.resources.grade_echo
import dev.counterproof.app.generated.resources.grade_hold
import dev.counterproof.app.generated.resources.grade_minimal_witness
import dev.counterproof.app.generated.resources.grade_near_miss
import dev.counterproof.app.generated.resources.grade_out_of_contract
import dev.counterproof.app.generated.resources.grade_pending
import dev.counterproof.app.generated.resources.grade_witness
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/** The display name of [grade]; "Grading" while a probe has none yet. */
@Composable
fun gradeLabel(grade: AttemptGrade?): String = stringResource(
    when (grade) {
        AttemptGrade.MinimalWitness -> Res.string.grade_minimal_witness
        AttemptGrade.Witness -> Res.string.grade_witness
        AttemptGrade.NearMiss -> Res.string.grade_near_miss
        AttemptGrade.Advance -> Res.string.grade_advance
        AttemptGrade.Hold -> Res.string.grade_hold
        AttemptGrade.Echo -> Res.string.grade_echo
        AttemptGrade.Drift -> Res.string.grade_drift
        AttemptGrade.OutOfContract -> Res.string.grade_out_of_contract
        null -> Res.string.grade_pending
    },
)

/** Witness grades are splits ([BenchTokens.Signal]); Out of Contract uses [BenchTokens.Contract]. */
fun gradeColor(grade: AttemptGrade?): Color = when (grade) {
    AttemptGrade.MinimalWitness, AttemptGrade.Witness -> BenchTokens.Signal
    AttemptGrade.OutOfContract -> BenchTokens.Contract
    AttemptGrade.NearMiss, AttemptGrade.Advance -> BenchTokens.TextPrimary
    else -> BenchTokens.TextMuted
}

/**
 * The plain-geometry glyph of a grade (blueprint Section 1.1): solid diamond, hollow diamond, three-quarter ring, up
 * chevron, dash, triple bar, down chevron, slashed circle; a dot while ungraded. Colour is never the only signal.
 */
@Composable
fun GradeGlyph(grade: AttemptGrade?, modifier: Modifier = Modifier, size: Dp = 14.dp, color: Color = gradeColor(grade)) {
    Spacer(
        modifier.size(size).drawWithCache {
            val s = min(this.size.width, this.size.height)
            val w = (s * 0.12f).coerceAtLeast(1.5f)
            val stroke = Stroke(width = w, cap = StrokeCap.Round)
            val c = s / 2f
            val r = s / 2f - w
            val path = Path()
            when (grade) {
                AttemptGrade.MinimalWitness, AttemptGrade.Witness -> {
                    path.moveTo(c, w)
                    path.lineTo(s - w, c)
                    path.lineTo(c, s - w)
                    path.lineTo(w, c)
                    path.close()
                }

                AttemptGrade.Advance -> {
                    path.moveTo(w * 1.5f, s * 0.68f)
                    path.lineTo(c, s * 0.3f)
                    path.lineTo(s - w * 1.5f, s * 0.68f)
                }

                AttemptGrade.Drift -> {
                    path.moveTo(w * 1.5f, s * 0.32f)
                    path.lineTo(c, s * 0.7f)
                    path.lineTo(s - w * 1.5f, s * 0.32f)
                }

                AttemptGrade.Hold -> {
                    path.moveTo(w * 1.5f, c)
                    path.lineTo(s - w * 1.5f, c)
                }

                AttemptGrade.Echo -> for (y in floatArrayOf(0.25f, 0.5f, 0.75f)) {
                    path.moveTo(w * 1.5f, s * y)
                    path.lineTo(s - w * 1.5f, s * y)
                }

                AttemptGrade.OutOfContract -> {
                    path.moveTo(c - r * 0.7f, c + r * 0.7f)
                    path.lineTo(c + r * 0.7f, c - r * 0.7f)
                }

                AttemptGrade.NearMiss, null -> Unit
            }
            val style = if (grade == AttemptGrade.MinimalWitness) Fill else stroke
            onDrawBehind {
                when (grade) {
                    AttemptGrade.NearMiss -> drawArc(color, -90f, 270f, useCenter = false, topLeft = Offset(w, w), size = Size(s - 2 * w, s - 2 * w), style = stroke)

                    AttemptGrade.OutOfContract -> {
                        drawCircle(color, r, Offset(c, c), style = stroke)
                        drawPath(path, color, style = stroke)
                    }

                    null -> drawCircle(color, s * 0.15f, Offset(c, c))

                    else -> drawPath(path, color, style = style)
                }
            }
        },
    )
}

/** A grade as a glyph and its label; the chip reads as the label to screen readers and tests. */
@Composable
fun GradeChip(grade: AttemptGrade?, modifier: Modifier = Modifier) {
    val label = gradeLabel(grade)
    Row(
        modifier
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GradeGlyph(grade)
        MonoText(label, style = MonoType.caption, color = gradeColor(grade).takeIf { grade != null } ?: BenchTokens.TextMuted, maxLines = 1)
    }
}

@Preview
@Composable
private fun GradeChipPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (AttemptGrade.entries + listOf(null)).forEach { GradeChip(it) }
        }
    }
}
