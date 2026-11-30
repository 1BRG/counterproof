package dev.counterproof.app.presentation.components.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.guide_ai_bug_hunter
import dev.counterproof.app.generated.resources.guide_ai_bug_hunter_body
import dev.counterproof.app.generated.resources.guide_ai_creator
import dev.counterproof.app.generated.resources.guide_ai_creator_body
import dev.counterproof.app.generated.resources.guide_ai_explainer
import dev.counterproof.app.generated.resources.guide_ai_explainer_body
import dev.counterproof.app.generated.resources.guide_ai_overline
import dev.counterproof.app.generated.resources.guide_ai_providers
import dev.counterproof.app.generated.resources.guide_chapter_ai
import dev.counterproof.app.generated.resources.guide_chapter_progress
import dev.counterproof.app.generated.resources.guide_chapter_puzzles
import dev.counterproof.app.generated.resources.guide_chapter_solve
import dev.counterproof.app.generated.resources.guide_chapters_label
import dev.counterproof.app.generated.resources.guide_close
import dev.counterproof.app.generated.resources.guide_footer
import dev.counterproof.app.generated.resources.guide_loop_build
import dev.counterproof.app.generated.resources.guide_loop_build_body
import dev.counterproof.app.generated.resources.guide_loop_overline
import dev.counterproof.app.generated.resources.guide_loop_probe
import dev.counterproof.app.generated.resources.guide_loop_probe_body
import dev.counterproof.app.generated.resources.guide_loop_prove
import dev.counterproof.app.generated.resources.guide_loop_prove_body
import dev.counterproof.app.generated.resources.guide_mode_bug
import dev.counterproof.app.generated.resources.guide_mode_bug_body
import dev.counterproof.app.generated.resources.guide_mode_compare
import dev.counterproof.app.generated.resources.guide_mode_compare_body
import dev.counterproof.app.generated.resources.guide_mode_history
import dev.counterproof.app.generated.resources.guide_mode_history_body
import dev.counterproof.app.generated.resources.guide_mode_stress
import dev.counterproof.app.generated.resources.guide_mode_stress_body
import dev.counterproof.app.generated.resources.guide_modes_overline
import dev.counterproof.app.generated.resources.guide_replay_tour
import dev.counterproof.app.generated.resources.guide_shortcut_close
import dev.counterproof.app.generated.resources.guide_shortcut_fuzz
import dev.counterproof.app.generated.resources.guide_shortcut_import
import dev.counterproof.app.generated.resources.guide_shortcut_quick
import dev.counterproof.app.generated.resources.guide_shortcut_run
import dev.counterproof.app.generated.resources.guide_shortcut_seal
import dev.counterproof.app.generated.resources.guide_shortcut_shrink
import dev.counterproof.app.generated.resources.guide_shortcut_trace
import dev.counterproof.app.generated.resources.guide_shortcut_undo
import dev.counterproof.app.generated.resources.guide_shortcut_vote
import dev.counterproof.app.generated.resources.guide_shortcuts_overline
import dev.counterproof.app.generated.resources.guide_subtitle
import dev.counterproof.app.generated.resources.guide_title
import dev.counterproof.app.generated.resources.guide_trace_fork
import dev.counterproof.app.generated.resources.guide_trace_fork_body
import dev.counterproof.app.generated.resources.guide_trace_overline
import dev.counterproof.app.generated.resources.guide_trace_scrub
import dev.counterproof.app.generated.resources.guide_trace_scrub_body
import dev.counterproof.app.generated.resources.guide_trace_slice
import dev.counterproof.app.generated.resources.guide_trace_slice_body
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Test tags of the How It Works guide. */
object GuideTags {
    const val SHEET = "guide_sheet"
    const val SCRIM = "guide_scrim"
    const val CLOSE = "guide_close"
    const val REPLAY_TOUR = "guide_replay_tour"
    const val LOOP = "guide_loop"
    const val MODES = "guide_modes"
    const val TRACE = "guide_trace"
    const val AI = "guide_ai"
    const val SHORTCUTS = "guide_shortcuts"
    const val FOOTER = "guide_footer"
    const val CHAPTERS = "guide_chapters"

    /** The chapter pill that starts the [kind] mini-tour. */
    fun chapter(kind: TourKind): String = "guide_chapter_${kind.name}"
}

/**
 * The always-available How It Works reference: an in-layout modal over a scrim (a tap on the scrim or Esc closes it).
 * Medium and Expanded centre a `bgSurface` card at most 720 dp wide; Compact rises as a full-width sheet with rounded
 * top corners inside the safe area. One scrolling column: the header with a prominent Replay Guided Tour, the
 * Build → Probe → Prove loop, the four verification modes in their accents, the forensic trace, the AI Lab, the
 * Desktop shortcuts ([isDesktop] and not Compact only) and the version footer. Under Replay Guided Tour (the Quick
 * Overview, [onReplayTour]) a row of chapter pills starts one tab's mini-tour through [onStartTour].
 *
 * The root takes focus on open, so Esc works at once on Desktop.
 */
@Composable
fun GuideSheet(
    onDismiss: () -> Unit,
    onReplayTour: () -> Unit,
    windowClass: AppWindowClass,
    isDesktop: Boolean,
    versionInfo: String,
    modifier: Modifier = Modifier,
    onStartTour: (TourKind) -> Unit = { onReplayTour() },
) {
    val compact = windowClass == AppWindowClass.Compact
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val title = stringResource(Res.string.guide_title)
    val close = stringResource(Res.string.guide_close)
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(SCRIM)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = close, onClick = onDismiss)
                .testTag(GuideTags.SCRIM),
        )
        val frame = if (compact) {
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(top = 24.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
        } else {
            Modifier
                .align(Alignment.Center)
                .padding(24.dp)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .heightIn(max = (maxHeight - 48.dp).coerceAtLeast(240.dp))
                .clip(RoundedCornerShape(20.dp))
        }
        Column(
            frame
                .background(CounterproofColors.bgSurface)
                // Taps inside the sheet never reach the scrim (a gesture, not a click: the sheet's content keeps its
                // own semantics instead of merging into one node).
                .pointerInput(Unit) { detectTapGestures {} }
                .semantics { paneTitle = title }
                .testTag(GuideTags.SHEET),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .then(if (compact) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) else Modifier)
                    .padding(horizontal = if (compact) 18.dp else 28.dp, vertical = if (compact) 18.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 22.dp else 26.dp),
            ) {
                Header(title, close, compact, onDismiss, onReplayTour, onStartTour)
                CoreLoop(compact)
                Modes(compact)
                Trace()
                AiLab()
                if (isDesktop && !compact) Shortcuts()
                Text(
                    stringResource(Res.string.guide_footer, versionInfo, Kite.VM_VERSION),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textMuted,
                    modifier = Modifier.testTag(GuideTags.FOOTER),
                )
            }
        }
    }
}

private val SCRIM = Color(0x99000000)

@Composable
private fun Header(title: String, close: String, compact: Boolean, onDismiss: () -> Unit, onReplayTour: () -> Unit, onStartTour: (TourKind) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title,
                    style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop,
                    color = CounterproofColors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(Res.string.guide_subtitle), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(CounterproofColors.bgElevated)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = close }
                    .testTag(GuideTags.CLOSE),
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
            }
        }
        PrimaryPillButton(
            text = stringResource(Res.string.guide_replay_tour),
            onClick = onReplayTour,
            modifier = (if (compact) Modifier.fillMaxWidth() else Modifier).testTag(GuideTags.REPLAY_TOUR),
            height = 44.dp,
        )
        ChapterPills(onStartTour)
    }
}

/** The four one-tab mini-tours, `Or tour one tab: [Solve & Trace] [Puzzles & Bots] [Progress & Proofs] [AI Lab]`. */
private val CHAPTERS: List<Pair<TourKind, StringResource>> = listOf(
    TourKind.SolveTrace to Res.string.guide_chapter_solve,
    TourKind.PuzzlesBots to Res.string.guide_chapter_puzzles,
    TourKind.ProgressProofs to Res.string.guide_chapter_progress,
    TourKind.AiLab to Res.string.guide_chapter_ai,
)

@Composable
private fun ChapterPills(onStartTour: (TourKind) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag(GuideTags.CHAPTERS), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.guide_chapters_label), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CHAPTERS.forEach { (kind, label) ->
                TonalPillButton(stringResource(label), onClick = { onStartTour(kind) }, modifier = Modifier.testTag(GuideTags.chapter(kind)), height = 36.dp)
            }
        }
    }
}

/** `1. Build → 2. Probe → 3. Prove`: three tonal cells, a row on wide layouts and a stack on the phone. */
@Composable
private fun CoreLoop(compact: Boolean) {
    val steps = listOf(
        Res.string.guide_loop_build to Res.string.guide_loop_build_body,
        Res.string.guide_loop_probe to Res.string.guide_loop_probe_body,
        Res.string.guide_loop_prove to Res.string.guide_loop_prove_body,
    )
    Section(stringResource(Res.string.guide_loop_overline), GuideTags.LOOP) {
        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                steps.forEach { (t, b) -> LoopStep(t, b, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                steps.forEachIndexed { i, (t, b) ->
                    if (i > 0) Arrow()
                    LoopStep(t, b, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun RowScope.Arrow() {
    Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textMuted, modifier = Modifier.padding(horizontal = 8.dp).align(Alignment.CenterVertically))
}

@Composable
private fun LoopStep(title: StringResource, body: StringResource, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(CounterproofColors.bgElevated).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
        Text(stringResource(body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
    }
}

private class ModeEntry(val title: StringResource, val body: StringResource, val accent: Color)

/** The four modes, each on a card with its locked [ModeAccents] hue: a 2 × 2 grid on wide layouts, a stack on the phone. */
@Composable
private fun Modes(compact: Boolean) {
    val modes = listOf(
        ModeEntry(Res.string.guide_mode_bug, Res.string.guide_mode_bug_body, ModeAccents.Amber),
        ModeEntry(Res.string.guide_mode_compare, Res.string.guide_mode_compare_body, ModeAccents.Sky),
        ModeEntry(Res.string.guide_mode_stress, Res.string.guide_mode_stress_body, ModeAccents.Coral),
        ModeEntry(Res.string.guide_mode_history, Res.string.guide_mode_history_body, ModeAccents.Violet),
    )
    Section(stringResource(Res.string.guide_modes_overline), GuideTags.MODES) {
        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { modes.forEach { ModeCard(it, Modifier.fillMaxWidth()) } }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                modes.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { ModeCard(it, Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCard(mode: ModeEntry, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(ModeAccents.tint(mode.accent, 0.08f))
            .border(1.dp, ModeAccents.tint(mode.accent, ModeAccents.BORDER_ALPHA), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(mode.title), style = CounterproofTypography.uiLabel, color = mode.accent)
        Text(stringResource(mode.body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
    }
}

@Composable
private fun Trace() {
    Section(stringResource(Res.string.guide_trace_overline), GuideTags.TRACE) {
        Item(Res.string.guide_trace_scrub, Res.string.guide_trace_scrub_body, ModeAccents.Sky)
        Item(Res.string.guide_trace_slice, Res.string.guide_trace_slice_body, ModeAccents.Coral)
        Item(Res.string.guide_trace_fork, Res.string.guide_trace_fork_body, ModeAccents.Mint)
    }
}

@Composable
private fun AiLab() {
    Section(stringResource(Res.string.guide_ai_overline), GuideTags.AI) {
        Item(Res.string.guide_ai_bug_hunter, Res.string.guide_ai_bug_hunter_body, ModeAccents.Violet)
        Item(Res.string.guide_ai_explainer, Res.string.guide_ai_explainer_body, ModeAccents.Violet)
        Item(Res.string.guide_ai_creator, Res.string.guide_ai_creator_body, ModeAccents.Violet)
        Text(
            stringResource(Res.string.guide_ai_providers),
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.textSecondary,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CounterproofColors.bgElevated).padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** A titled row with a small accent dot: `● Causal slicing — Root Cause keeps only…`. */
@Composable
private fun Item(title: StringResource, body: StringResource, accent: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 6.dp).size(7.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
            Text(stringResource(body), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
        }
    }
}

/** The Desktop keys, two columns of `key · what it does`. */
private val SHORTCUTS: List<Pair<String, StringResource>> = listOf(
    "⌘↵" to Res.string.guide_shortcut_run,
    "⌘K" to Res.string.guide_shortcut_quick,
    "⌘J" to Res.string.guide_shortcut_trace,
    "⌘Z  ⇧⌘Z" to Res.string.guide_shortcut_undo,
    "⌘O" to Res.string.guide_shortcut_import,
    "R" to Res.string.guide_shortcut_shrink,
    "S" to Res.string.guide_shortcut_seal,
    "F" to Res.string.guide_shortcut_fuzz,
    "A  D  W  S" to Res.string.guide_shortcut_vote,
    "Esc" to Res.string.guide_shortcut_close,
)

@Composable
private fun Shortcuts() {
    Section(stringResource(Res.string.guide_shortcuts_overline), GuideTags.SHORTCUTS) {
        SHORTCUTS.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEach { (key, label) -> Shortcut(key, stringResource(label), Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Shortcut(key: String, label: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            key,
            style = CounterproofTypography.codeInline,
            color = CounterproofColors.textPrimary,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 84.dp).clip(RoundedCornerShape(6.dp)).background(CounterproofColors.bgElevated).padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 1)
    }
}

@Composable
private fun Section(title: String, tag: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().semantics { contentDescription = title }.testTag(tag),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Overline(title, modifier = Modifier.semantics { heading() })
        content()
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun GuideSheetCompactPreview() {
    CounterproofPreviewTheme {
        GuideSheet(onDismiss = {}, onReplayTour = {}, windowClass = AppWindowClass.Compact, isDesktop = false, versionInfo = "1.0.0")
    }
}

@Preview(widthDp = 1440, heightDp = 900)
@Composable
private fun GuideSheetExpandedPreview() {
    CounterproofPreviewTheme {
        GuideSheet(onDismiss = {}, onReplayTour = {}, windowClass = AppWindowClass.Expanded, isDesktop = true, versionInfo = "1.0.0")
    }
}
