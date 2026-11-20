package dev.counterproof.app.presentation.screens.rulings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.rulings_classes
import dev.counterproof.app.generated.resources.rulings_distill
import dev.counterproof.app.generated.resources.rulings_distilling
import dev.counterproof.app.generated.resources.rulings_fuzz_pause
import dev.counterproof.app.generated.resources.rulings_fuzz_start
import dev.counterproof.app.generated.resources.rulings_loading
import dev.counterproof.app.generated.resources.rulings_struck_lanes
import dev.counterproof.app.generated.resources.rulings_surviving_lanes
import dev.counterproof.app.generated.resources.rulings_title
import dev.counterproof.app.generated.resources.rulings_view_deck
import dev.counterproof.app.presentation.components.common.LocalTextEntryGate
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.TextEntryGate
import dev.counterproof.app.presentation.components.rulings.ClassList
import dev.counterproof.app.presentation.components.rulings.LaneChip
import dev.counterproof.app.presentation.components.rulings.RulingDeck
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.distill.DistillContent
import dev.counterproof.app.presentation.screens.distill.DistillUiEvent
import dev.counterproof.app.presentation.screens.distill.rememberSuiteSaver
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource

/** The pushed Rulings route (Compact and Medium): toolbar with Back over [RulingsContent]; key F starts or pauses. */
@Composable
fun RulingsScreen(
    viewModel: RulingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberRulingsShell(viewModel, onBack)
    RulingsScreen(uiState = uiState, onUiEvent = onUiEvent, windowClass = LocalAppWindowClass.current, modifier = modifier.fillMaxSize())
}

/**
 * The Rulings inside the Expanded Bench Inspector: the same content without a toolbar, laid out as one column for the
 * narrow pane. The Bench's own key map sends F through [BenchSessionHolder][dev.counterproof.app.data.repository.BenchSessionHolder];
 * leaving the screen pauses the fuzzer, so no arbitration runs unseen.
 */
@Composable
fun RulingsPanel(
    viewModel: RulingsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberRulingsShell(viewModel, onBack = {})
    DisposableEffect(viewModel) { onDispose { viewModel.pause() } }
    RulingsContent(uiState, onUiEvent, AppWindowClass.Compact, modifier.fillMaxSize(), fuzzKey = false)
}

/** Back and FileKit's saver for the inline suite around a [RulingsViewModel]. */
@Composable
internal fun rememberRulingsShell(viewModel: RulingsViewModel, onBack: () -> Unit): (RulingsUiEvent) -> Unit {
    val back by rememberUpdatedState(onBack)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(state)
    val save = rememberSuiteSaver { name, error -> viewModel.onUiEvent(RulingsUiEvent.SuiteSaved(name, error)) }
    return { event ->
        when (event) {
            RulingsUiEvent.Back -> back()
            RulingsUiEvent.SaveSuite -> latest.distill?.takeIf { it.hasSource }?.let { save(it.fileName, it.source) }
            else -> viewModel.onUiEvent(event)
        }
    }
}

/** Pure overload for `@Preview`, store screenshots and headless UI tests. */
@Composable
fun RulingsScreen(
    uiState: RulingsUiState,
    onUiEvent: (RulingsUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.rulings_title) },
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(RulingsUiEvent.Back) },
    ) {
        RulingsContent(uiState, onUiEvent, windowClass, Modifier.fillMaxSize().padding(horizontal = 12.dp))
    }
}

/**
 * The Rulings body (blueprint Section 1.3). Compact: the fuzz strip, then the full-height deck, the class list or the
 * inline Distill, picked by chips. Medium and Expanded: the deck (or the inline Distill) with the surviving / struck
 * lanes and guard alerts beside the class list. [fuzzKey] installs F (start / pause) on the root.
 */
@Composable
fun RulingsContent(
    uiState: RulingsUiState,
    onUiEvent: (RulingsUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    fuzzKey: Boolean = true,
) {
    // Inside the Bench Inspector the Bench's gate is used; the pushed route installs its own for its F key.
    val own = remember { TextEntryGate() }
    val textEntry = LocalTextEntryGate.current ?: own
    if (uiState.loading || uiState.error != null) {
        Box(modifier.padding(vertical = 12.dp)) {
            MonoText(uiState.error ?: stringResource(Res.string.rulings_loading), style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
        }
        return
    }
    val keys = if (fuzzKey) {
        Modifier.onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.F && !e.isCtrlPressed && !e.isMetaPressed && !textEntry.active) {
                onUiEvent(RulingsUiEvent.ToggleFuzz)
                true
            } else {
                false
            }
        }
    } else {
        Modifier
    }
    CompositionLocalProvider(LocalTextEntryGate provides textEntry) {
        RulingsBody(uiState, onUiEvent, windowClass, modifier.then(keys))
    }
}

@Composable
private fun RulingsBody(uiState: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, windowClass: AppWindowClass, modifier: Modifier) {
    when (windowClass) {
        AppWindowClass.Compact -> Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FuzzStrip(uiState, onUiEvent)
            uiState.message?.let { Message(it) }
            ViewChips(uiState, onUiEvent)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val distill = uiState.distill
                when {
                    uiState.view == RulingsView.Distill && distill != null -> DistillPane(uiState, onUiEvent, AppWindowClass.Compact)

                    uiState.view == RulingsView.Classes -> ClassList(uiState.classes, onOpenClass = { onUiEvent(RulingsUiEvent.OpenClass(it)) }, Modifier.fillMaxSize(), front = uiState.frontClassId)

                    else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GuardAlerts(uiState)
                        Deck(uiState, onUiEvent, Modifier.fillMaxWidth())
                    }
                }
            }
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(0.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FuzzStrip(uiState, onUiEvent)
                uiState.message?.let { Message(it) }
                LaneSummary(uiState)
                GuardAlerts(uiState)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (uiState.view == RulingsView.Distill && uiState.distill != null) {
                        DistillPane(uiState, onUiEvent, AppWindowClass.Compact)
                    } else {
                        Deck(uiState, onUiEvent, Modifier.fillMaxWidth())
                    }
                }
            }
            Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MonoText(stringResource(Res.string.rulings_classes, uiState.classes.size), style = MonoType.caption)
                ClassList(uiState.classes, onOpenClass = { onUiEvent(RulingsUiEvent.OpenClass(it)) }, Modifier.weight(1f).fillMaxWidth(), front = uiState.frontClassId)
            }
        }
    }
}

@Composable
private fun Deck(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, modifier: Modifier) {
    RulingDeck(
        cards = state.cards,
        lanes = state.lanes,
        onDecide = { id, d -> onUiEvent(RulingsUiEvent.Decide(id, d)) },
        modifier = modifier,
        fuzzing = state.fuzz.running,
        summary = state.summary,
        onToggleFuzz = { onUiEvent(RulingsUiEvent.ToggleFuzz) },
        onDistill = { onUiEvent(RulingsUiEvent.Distill) },
        onReset = { onUiEvent(RulingsUiEvent.ResetArbitration) },
        reduceMotion = state.reduceMotion,
        enabled = !state.deciding,
        rejections = state.rejections,
    )
}

@Composable
private fun DistillPane(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, windowClass: AppWindowClass) {
    val distill = state.distill ?: return
    DistillContent(
        uiState = distill,
        onUiEvent = { e ->
            when (e) {
                DistillUiEvent.Copy -> onUiEvent(RulingsUiEvent.CopySuite)
                DistillUiEvent.SaveFile -> onUiEvent(RulingsUiEvent.SaveSuite)
                DistillUiEvent.Back -> onUiEvent(RulingsUiEvent.CloseDistill)
                else -> Unit
            }
        },
        windowClass = windowClass,
        modifier = Modifier.fillMaxSize(),
        onClose = { onUiEvent(RulingsUiEvent.CloseDistill) },
    )
}

/** "Fuzzing · 12,480 executions · 4,160/s · coverage 312 · 3 open" with Start / Pause (F) and Distill. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FuzzStrip(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit) {
    val f = state.fuzz
    val status = when {
        f.running -> "Fuzzing"
        f.finished != null && f.finished != StopReason.Cancelled -> "Finished (${f.finished.name})"
        f.executions > 0 -> "Paused"
        else -> "Ready"
    }
    val text = listOf(
        status,
        "${KotlinTestEmitter.formatCount(f.executions)} executions",
        "${KotlinTestEmitter.formatCount(f.perSecond)}/s",
        "coverage ${f.coverage}",
        "${state.openCount} open",
    ).joinToString(" · ")
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Fuzz status"
                stateDescription = text
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MonoText(text, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { onUiEvent(RulingsUiEvent.ToggleFuzz) }, enabled = !state.complete, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
                Text(stringResource(if (f.running) Res.string.rulings_fuzz_pause else Res.string.rulings_fuzz_start), style = MonoType.caption, color = BenchTokens.TextPrimary)
            }
            OutlinedButton(
                onClick = { onUiEvent(RulingsUiEvent.Distill) },
                enabled = !state.distilling && (state.classes.isNotEmpty() || state.complete),
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
            ) {
                Text(stringResource(if (state.distilling) Res.string.rulings_distilling else Res.string.rulings_distill), style = MonoType.caption, color = BenchTokens.TextPrimary)
            }
        }
    }
}

@Composable
private fun ViewChips(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit) {
    val items = buildList {
        add(RulingsView.Deck to stringResource(Res.string.rulings_view_deck, state.openCount))
        add(RulingsView.Classes to stringResource(Res.string.rulings_classes, state.classes.size))
        if (state.distill != null) add(RulingsView.Distill to stringResource(Res.string.rulings_distill))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (view, label) ->
            FilterChip(
                selected = state.view == view,
                onClick = { onUiEvent(RulingsUiEvent.ViewSelected(view)) },
                label = { Text(label, style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaneSummary(state: RulingsUiState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MonoText(stringResource(Res.string.rulings_surviving_lanes), style = MonoType.caption, maxLines = 1)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { state.survivors.forEach { LaneChip(it.index, it) } }
        }
        if (state.struck.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MonoText(stringResource(Res.string.rulings_struck_lanes), style = MonoType.caption, maxLines = 1)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { state.struck.forEach { LaneChip(it.index, it) } }
            }
        }
    }
}

@Composable
private fun GuardAlerts(state: RulingsUiState) {
    // Complexity strikes (one per struck lane) always show; of the fuzzer's GuardBroken alerts, the newest two.
    val (strikes, broken) = state.guardAlerts.partition { it.lane != null }
    (strikes + broken.takeLast(2)).forEach { a ->
        MonoText(
            a.text,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BenchTokens.TextMuted, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .semantics { contentDescription = "Guard alert" },
            style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
            maxLines = 2,
        )
    }
}

@Composable
private fun Message(text: String) {
    MonoText(
        text,
        style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        modifier = Modifier.semantics {
            contentDescription = "Rulings message"
            liveRegion = LiveRegionMode.Polite
        },
    )
}

@Preview
@Composable
private fun RulingsScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        RulingsScreen(uiState = RulingsPreviewData.touching, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun RulingsScreenCompletePreview() {
    AppTheme(isDarkMode = true) {
        RulingsScreen(uiState = RulingsPreviewData.complete, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "05-rulings")
@Composable
private fun RulingsStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        RulingsScreen(uiState = RulingsPreviewData.touching, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "05-rulings")
@Composable
private fun RulingsStoreScreenshot_Tablet_en() {
    AppTheme(isDarkMode = true) {
        RulingsScreen(uiState = RulingsPreviewData.touching, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
