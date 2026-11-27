package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography

/** The translucent line highlights of the North Star code surface (12%–16% fills, never opaque). */
enum class CodeLineHighlight { None, Active, HeatLow, HeatHigh, Mismatch, RootCause }

/** One source line: its 1-based [number], raw [text], [highlight] and an optional right-aligned label (`1×`, `heat`). */
@Immutable
data class CodeLineUi(
    val number: Int,
    val text: String,
    val highlight: CodeLineHighlight = CodeLineHighlight.None,
    val trailingLabel: String? = null,
)

/** The translucent fill of a highlighted line. */
fun CodeLineHighlight.background(): Color = when (this) {
    CodeLineHighlight.None -> Color.Transparent
    CodeLineHighlight.Active -> CounterproofColors.codeActiveLineBg
    CodeLineHighlight.HeatLow -> CounterproofColors.codeHeatLowBg
    CodeLineHighlight.HeatHigh -> CounterproofColors.codeHeatHighBg
    CodeLineHighlight.Mismatch -> CounterproofColors.codeMismatchLineBg
    CodeLineHighlight.RootCause -> CounterproofColors.codeRootCauseLineBg
}

/** The solid 2 dp gutter bar colour of a highlighted line. */
fun CodeLineHighlight.gutter(): Color = when (this) {
    CodeLineHighlight.None -> Color.Transparent
    CodeLineHighlight.Active -> CounterproofColors.buggyAccent
    CodeLineHighlight.HeatLow -> CounterproofColors.closenessWarm
    CodeLineHighlight.HeatHigh -> CounterproofColors.closenessHot
    CodeLineHighlight.Mismatch -> CounterproofColors.closenessHit
    CodeLineHighlight.RootCause -> CounterproofColors.rootCause
}

/**
 * A pure-presentation Kotlin code card on `bgSurface`: JetBrains Mono with ligatures off, the eight syntax colours,
 * translucent line highlights with a 2 dp gutter bar, and line numbers / trailing labels that switch from `textMuted`
 * to `textSecondary` on highlighted lines so they stay WCAG AA on the tint. Lines do not wrap; overflow is clipped
 * (the screen offers Expand). [header] sits above the code (the `Buggy Code` / `Expected` toggle, `Expand`).
 */
@Composable
fun SyntaxCodeCard(
    lines: List<CodeLineUi>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    compact: Boolean = LocalAppWindowClass.current == AppWindowClass.Compact,
    header: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val codeStyle = if (compact) CounterproofTypography.codeBodyPhone else CounterproofTypography.codeBodyDesktop
    val numberWidth = remember(lines) { lines.maxOfOrNull { it.number.toString().length } ?: 1 }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CounterproofTokens.CardRadius))
            .background(CounterproofColors.bgSurface)
            .padding(vertical = 10.dp),
    ) {
        if (header != null) {
            Column(Modifier.padding(horizontal = 10.dp).padding(bottom = 8.dp), content = header)
        }
        Column(Modifier.semantics { this.contentDescription = contentDescription }) {
            for (line in lines) {
                val highlighted = line.highlight != CodeLineHighlight.None
                val annotated = remember(line.text) { KotlinSyntax.highlight(line.text) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .background(line.highlight.background()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .width(CounterproofTokens.CodeGutterBar)
                            .fillMaxHeight()
                            .background(line.highlight.gutter()),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = line.number.toString(),
                        style = codeStyle,
                        color = if (highlighted) CounterproofColors.textSecondary else CounterproofColors.textMuted,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(min = (numberWidth * 8).dp),
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = annotated,
                        style = codeStyle,
                        softWrap = false,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.weight(1f),
                    )
                    if (line.trailingLabel != null) {
                        Text(
                            text = line.trailingLabel,
                            style = CounterproofTypography.codeInline,
                            color = if (highlighted) CounterproofColors.textSecondary else CounterproofColors.textMuted,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                }
            }
        }
    }
}

@Preview
@Composable
private fun SyntaxCodeCardPreview() {
    StudioPreviewSurface {
        SyntaxCodeCard(
            contentDescription = "Buggy Code",
            compact = true,
            lines = listOf(
                CodeLineUi(10, ""),
                CodeLineUi(11, "fun solve(g: Graph): Boolean {"),
                CodeLineUi(12, "  return g.m == g.n - 1", CodeLineHighlight.Active, "1×"),
                CodeLineUi(13, "}"),
            ),
        )
        SyntaxCodeCard(
            contentDescription = "Highlights",
            compact = false,
            lines = listOf(
                CodeLineUi(3, "count += 1", CodeLineHighlight.HeatHigh, "heat"),
                CodeLineUi(4, "val seen = \"tree\" // note", CodeLineHighlight.HeatLow),
                CodeLineUi(5, "return count", CodeLineHighlight.Mismatch),
                CodeLineUi(6, "fun solve(g: Graph)", CodeLineHighlight.RootCause),
                CodeLineUi(7, "a != b && x >= 0"),
            ),
        )
    }
}
