package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** The plain-English name of [grade] (Minimal Bug, Bug Found, So Close, …); "Not graded" while a move has none yet. */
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

/** One hue per grade (`DESIGN.md`, Move grades); colour is never the only signal, the symbol and label carry it too. */
fun gradeColor(grade: AttemptGrade?): Color = when (grade) {
    AttemptGrade.MinimalWitness -> BenchTokens.GradeMinimal
    AttemptGrade.Witness -> BenchTokens.GradeBugFound
    AttemptGrade.NearMiss -> BenchTokens.GradeSoClose
    AttemptGrade.Advance -> BenchTokens.GradeWarmer
    AttemptGrade.Hold, AttemptGrade.Echo -> BenchTokens.GradeSame
    AttemptGrade.Drift -> BenchTokens.GradeColder
    AttemptGrade.OutOfContract -> BenchTokens.GradeInvalid
    null -> BenchTokens.TextMuted
}

/** The badge's monospace symbol: `!!` `★` `!` `↗` `=` `?` `×`, and `·` while ungraded. */
fun gradeSymbol(grade: AttemptGrade?): String = when (grade) {
    AttemptGrade.MinimalWitness -> "!!"
    AttemptGrade.Witness -> "★"
    AttemptGrade.NearMiss -> "!"
    AttemptGrade.Advance -> "↗"
    AttemptGrade.Hold, AttemptGrade.Echo -> "="
    AttemptGrade.Drift -> "?"
    AttemptGrade.OutOfContract -> "×"
    null -> "·"
}

/**
 * A circular move-grade badge: the grade's symbol on a 16% tint of its hue inside a 1 dp ring of that hue (22 dp in move
 * lists, 26 dp in Run Review). No solid fill sits behind the symbol, so it stays legible at every size.
 */
@Composable
fun GradeGlyph(grade: AttemptGrade?, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = gradeColor(grade)) {
    val symbol = gradeSymbol(grade)
    val fontSize = with(LocalDensity.current) { (size * if (symbol.length > 1) 0.42f else 0.52f).toSp() }
    Box(
        modifier
            .size(size)
            .background(color.copy(alpha = 0.16f), CircleShape)
            .border(1.dp, color.copy(alpha = 0.7f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol,
            style = MonoType.value.copy(fontSize = fontSize, lineHeight = fontSize, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
            color = color,
            maxLines = 1,
        )
    }
}

/** A grade as its badge and label; the chip reads as the label to screen readers and tests. */
@Composable
fun GradeChip(grade: AttemptGrade?, modifier: Modifier = Modifier, badgeSize: Dp = 22.dp) {
    val label = gradeLabel(grade)
    Row(
        modifier
            .background(BenchTokens.SurfaceElevated, RoundedCornerShape(BenchTokens.RadiusTight))
            .padding(start = 4.dp, end = 10.dp, top = 3.dp, bottom = 3.dp)
            .clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GradeGlyph(grade, size = badgeSize)
        MonoText(label, style = MonoType.caption, color = if (grade != null) gradeColor(grade) else BenchTokens.TextMuted, maxLines = 1)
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
