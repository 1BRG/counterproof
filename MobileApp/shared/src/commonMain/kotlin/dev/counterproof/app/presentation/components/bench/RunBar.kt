package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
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
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(onClick = onUndo, enabled = idle && canUndo, modifier = touch) { Text(stringResource(Res.string.run_bar_undo), style = MonoType.caption) }
        TextButton(onClick = onRedo, enabled = idle && canRedo, modifier = touch) { Text(stringResource(Res.string.run_bar_redo), style = MonoType.caption) }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onReduce, enabled = idle && canReduce, modifier = touch) {
                Text(stringResource(if (busy == BenchBusy.Reducing) Res.string.run_bar_reducing else Res.string.run_bar_reduce), style = MonoType.value)
            }
            OutlinedButton(onClick = onSeal, enabled = idle && canSeal, modifier = touch) { Text(stringResource(Res.string.run_bar_seal), style = MonoType.value) }
            Button(
                onClick = onRun,
                enabled = idle && canRun,
                modifier = touch,
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(if (busy == BenchBusy.Running) Res.string.run_bar_running else Res.string.run_bar_run), style = MonoType.value, color = BenchTokens.Surface)
            }
        }
    }
}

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
