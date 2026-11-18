package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.run_bar_redo
import dev.counterproof.app.generated.resources.run_bar_reduce
import dev.counterproof.app.generated.resources.run_bar_reducing
import dev.counterproof.app.generated.resources.run_bar_run
import dev.counterproof.app.generated.resources.run_bar_running
import dev.counterproof.app.generated.resources.run_bar_seal
import dev.counterproof.app.generated.resources.run_bar_undo
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Undo and Redo, then Reduce, Seal and Run, pinned in the thumb zone. Seal stays disabled until [canSeal] (capsules
 * arrive in Epic 7). Every button is at least [BenchTokens.MinTouch] high.
 *
 * Run is measured first and never shrinks: the other four share what is left and scroll sideways when a very narrow
 * phone cannot fit them. Labels are single-line and never wrap, and below [NarrowWidth] the buttons use compact
 * padding, so a squeezed bar can never break `Run` into one letter per line.
 */
@Composable
fun RunBar(
    busy: BenchBusy,
    canRun: Boolean,
    canReduce: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onRun: () -> Unit,
    onReduce: () -> Unit,
    onSeal: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier,
    canSeal: Boolean = false,
) {
    val idle = busy == BenchBusy.Idle
    val touch = Modifier.heightIn(min = BenchTokens.MinTouch)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = maxWidth < NarrowWidth
        val gap = if (narrow) 2.dp else 6.dp
        val textPadding = if (narrow) PaddingValues(horizontal = 6.dp, vertical = 8.dp) else ButtonDefaults.TextButtonContentPadding
        val buttonPadding = if (narrow) PaddingValues(horizontal = 10.dp, vertical = 8.dp) else ButtonDefaults.ContentPadding
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Run is the only unweighted child, so the Row measures it first and gives the rest what remains.
            BoxWithConstraints(Modifier.weight(1f)) {
                val viewport: Dp = maxWidth
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).widthIn(min = viewport),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onUndo, enabled = idle && canUndo, modifier = touch, contentPadding = textPadding) {
                            BarLabel(stringResource(Res.string.run_bar_undo), MonoType.caption)
                        }
                        TextButton(onClick = onRedo, enabled = idle && canRedo, modifier = touch, contentPadding = textPadding) {
                            BarLabel(stringResource(Res.string.run_bar_redo), MonoType.caption)
                        }
                    }
                    Row(
                        Modifier.padding(start = gap),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = onReduce, enabled = idle && canReduce, modifier = touch, contentPadding = buttonPadding) {
                            BarLabel(stringResource(if (busy == BenchBusy.Reducing) Res.string.run_bar_reducing else Res.string.run_bar_reduce), MonoType.value)
                        }
                        OutlinedButton(onClick = onSeal, enabled = idle && canSeal, modifier = touch, contentPadding = buttonPadding) {
                            BarLabel(stringResource(Res.string.run_bar_seal), MonoType.value)
                        }
                    }
                }
            }
            Spacer(Modifier.width(gap))
            Button(
                onClick = onRun,
                enabled = idle && canRun,
                modifier = touch.widthIn(min = RunMinWidth),
                contentPadding = buttonPadding,
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                BarLabel(stringResource(if (busy == BenchBusy.Running) Res.string.run_bar_running else Res.string.run_bar_run), MonoType.value, BenchTokens.Surface)
            }
        }
    }
}

/** A Run-bar label: one line, never wrapped (a squeezed button clips rather than stacking letters). */
@Composable
private fun BarLabel(text: String, style: TextStyle, color: Color = Color.Unspecified) {
    Text(text, style = style, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
}

/** Below this bar width the buttons switch to compact padding (phones in portrait). */
private val NarrowWidth = 420.dp

/** Run keeps its width between "Run" and "Running…", so the bar does not jump when a run starts. */
private val RunMinWidth = 72.dp

@Preview
@Composable
private fun RunBarPreview() {
    AppTheme(isDarkMode = true) {
        RunBar(
            busy = BenchBusy.Idle,
            canRun = true,
            canReduce = true,
            canUndo = true,
            canRedo = false,
            onRun = {},
            onReduce = {},
            onSeal = {},
            onUndo = {},
            onRedo = {},
            modifier = Modifier.background(BenchTokens.Surface).padding(8.dp),
        )
    }
}

@Preview(widthDp = 300)
@Composable
private fun RunBarNarrowPreview() {
    AppTheme(isDarkMode = true) {
        RunBar(
            busy = BenchBusy.Running,
            canRun = true,
            canReduce = true,
            canUndo = true,
            canRedo = true,
            onRun = {},
            onReduce = {},
            onSeal = {},
            onUndo = {},
            onRedo = {},
            modifier = Modifier.background(BenchTokens.Surface).padding(horizontal = 12.dp),
        )
    }
}
