package dev.counterproof.app.presentation.screens.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.ledger_capsule_mismatch
import dev.counterproof.app.generated.resources.ledger_capsule_mismatch_pill
import dev.counterproof.app.generated.resources.ledger_capsule_unverified
import dev.counterproof.app.generated.resources.ledger_capsule_verified
import dev.counterproof.app.generated.resources.ledger_capsule_verified_pill
import dev.counterproof.app.generated.resources.ledger_capsules
import dev.counterproof.app.generated.resources.ledger_capsules_empty
import dev.counterproof.app.generated.resources.ledger_chart_empty
import dev.counterproof.app.generated.resources.ledger_explored
import dev.counterproof.app.generated.resources.ledger_families
import dev.counterproof.app.generated.resources.ledger_import_proof
import dev.counterproof.app.generated.resources.ledger_outcome_abandoned
import dev.counterproof.app.generated.resources.ledger_outcome_budget
import dev.counterproof.app.generated.resources.ledger_outcome_witness
import dev.counterproof.app.generated.resources.ledger_provisional_until
import dev.counterproof.app.generated.resources.ledger_rating_cd
import dev.counterproof.app.generated.resources.ledger_recent
import dev.counterproof.app.generated.resources.ledger_recent_empty
import dev.counterproof.app.generated.resources.ledger_rigor_label
import dev.counterproof.app.generated.resources.ledger_saved_count
import dev.counterproof.app.generated.resources.ledger_session_line
import dev.counterproof.app.generated.resources.ledger_solved
import dev.counterproof.app.generated.resources.ledger_suite_covered
import dev.counterproof.app.generated.resources.ledger_suites
import dev.counterproof.app.generated.resources.ledger_suites_empty
import dev.counterproof.app.generated.resources.rating_provisional
import dev.counterproof.app.generated.resources.title_screen_ledger
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.capsule.SealGlyph
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.PageGuideButton
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.ledger.FamilyGrid
import dev.counterproof.app.presentation.components.ledger.RatingChart
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.dividerBottom
import dev.counterproof.app.presentation.components.studio.topWash
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.navigation.LocalPhoneSettingsAction
import dev.counterproof.app.presentation.navigation.PhoneSettingsAction
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/**
 * The Progress tab. Effects go to the host: [onOpenDebrief] and [onOpenCapsule] (through the Inspector router, so they
 * land in the Solve drawer on Expanded), [onImportCapsule] and [onOpenSuite] (the Export Tests route). A note shows as
 * a snackbar.
 */
@Composable
fun LedgerScreen(
    viewModel: LedgerViewModel,
    onOpenDebrief: (sessionId: String) -> Unit,
    onOpenCapsule: (capsuleId: String) -> Unit,
    onImportCapsule: () -> Unit,
    onOpenSuite: (caseId: String, suiteId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val openDebrief by rememberUpdatedState(onOpenDebrief)
    val openCapsule by rememberUpdatedState(onOpenCapsule)
    val importCapsule by rememberUpdatedState(onImportCapsule)
    val openSuite by rememberUpdatedState(onOpenSuite)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is LedgerEffect.OpenDebrief -> openDebrief(effect.sessionId)
                is LedgerEffect.OpenCapsule -> openCapsule(effect.capsuleId)
                LedgerEffect.ImportCapsule -> importCapsule()
                is LedgerEffect.OpenSuite -> openSuite(effect.caseId, effect.suiteId)
            }
        }
    }
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            AppGlobalUiState.showUiMessage(UiMessage.Message(it))
            viewModel.onUiEvent(LedgerUiEvent.MessageShown)
        }
    }
    LedgerScreen(
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests: Progress as a centred editorial analytics
 * page. A 56 dp header (`Progress` · `+ Import Proof`) over one scrolling column (max 1120 dp off Compact): the hero
 * rating card with its confidence curve, then `BUG TYPE MASTERY` (~58%) beside Proof Cards, Saved Test Suites and
 * Recent Sessions (~42%). Compact stacks everything in one column.
 */
@Composable
fun LedgerScreen(
    uiState: LedgerUiState,
    onUiEvent: (LedgerUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val compact = windowClass == AppWindowClass.Compact
    // Top-level tab: the screen owns the status-bar inset (the chrome only consumes the navigation bar on Compact).
    Column(modifier.fillMaxSize().background(CounterproofColors.bgCanvas).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ProgressHeader(compact, onImport = { onUiEvent(LedgerUiEvent.ImportCapsule) })
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .then(if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 1120.dp).fillMaxWidth())
                    .padding(horizontal = if (compact) 16.dp else 28.dp, vertical = if (compact) 16.dp else 28.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 20.dp else 28.dp),
            ) {
                HeroRatingCard(uiState, compact)
                if (compact) {
                    MasterySection(uiState, columns = 2)
                    ShelvesColumn(uiState, onUiEvent)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(0.58f)) {
                            MasterySection(uiState, columns = if (windowClass == AppWindowClass.Expanded) 3 else 2)
                        }
                        Column(Modifier.weight(0.42f), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            ShelvesColumn(uiState, onUiEvent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressHeader(compact: Boolean, onImport: () -> Unit) {
    val phoneSettings = compact && LocalPhoneSettingsAction.current != null
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .dividerBottom()
            // On phone the chrome's ⚙ closes the row (a 44 dp touch target whose icon lines up with the 16 dp margin).
            .padding(
                start = if (compact) 16.dp else 28.dp,
                end = if (phoneSettings) {
                    4.dp
                } else if (compact) {
                    16.dp
                } else {
                    28.dp
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.title_screen_ledger),
            style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop.copy(fontSize = 28.sp, lineHeight = 32.sp),
            color = CounterproofColors.textPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        // Compact keeps `Progress` whole at 360 dp: a tighter Import pill and 2 dp gaps around the `?`.
        TonalPillButton(stringResource(Res.string.ledger_import_proof), onImport, height = 36.dp, horizontalPadding = if (compact) 12.dp else 18.dp)
        Spacer(Modifier.width(if (compact) 2.dp else 8.dp))
        PageGuideButton(GuidePage.Progress)
        if (phoneSettings) {
            Spacer(Modifier.width(2.dp))
            PhoneSettingsAction()
        }
    }
}

/** The full-width hero: RATING overline, the serif rating with a Provisional pill, the solved line and the curve. */
@Composable
private fun HeroRatingCard(state: LedgerUiState, compact: Boolean) {
    val rigor = state.rigor
    val provisional = stringResource(Res.string.rating_provisional)
    val ratingState = buildString {
        append(rigor.text)
        if (rigor.provisional) append(" · ").append(provisional)
        append(" · ±").append(rigor.deviation)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.LedgerRating)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .topWash(ModeAccents.tint(ModeAccents.Sky, 0.06f), depth = 120.dp)
            .border(1.dp, CounterproofColors.borderSubtle, RoundedCornerShape(16.dp))
            .padding(if (compact) 18.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val ratingBlock: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Overline(stringResource(Res.string.ledger_rigor_label))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        rigor.text,
                        style = CounterproofTypography.displayHero.copy(fontSize = 40.sp, lineHeight = 44.sp),
                        color = CounterproofColors.textPrimary,
                        maxLines = 1,
                    )
                    if (rigor.provisional) MetaPill(provisional, fill = CounterproofColors.warningTint, ink = CounterproofColors.warning)
                }
            }
        }
        val summary: @Composable (Alignment.Horizontal) -> Unit = { align ->
            Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (state.caseCount > 0) {
                    Text(stringResource(Res.string.ledger_solved, state.solvedCount, state.caseCount), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary, maxLines = 1)
                }
                if (rigor.provisional) {
                    Text(stringResource(Res.string.ledger_provisional_until, rigor.deviation), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
                }
            }
        }
        val ratingDescription = stringResource(Res.string.ledger_rating_cd)
        Box(
            Modifier.semantics(mergeDescendants = true) {
                contentDescription = ratingDescription
                stateDescription = ratingState
            },
        ) {
            if (compact) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ratingBlock()
                    summary(Alignment.Start)
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ratingBlock() }
                    summary(Alignment.End)
                }
            }
        }
        RatingChart(
            points = state.history,
            current = rigor,
            emptyNote = stringResource(Res.string.ledger_chart_empty),
            height = if (compact) 160.dp else 180.dp,
        )
    }
}

@Composable
private fun MasterySection(state: LedgerUiState, columns: Int) {
    Column(Modifier.tourAnchor(TourAnchorId.LedgerMastery), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            stringResource(Res.string.ledger_families),
            trailing = stringResource(Res.string.ledger_explored, state.families.count { it.probed }, state.families.size),
        )
        FamilyGrid(state.families, columns = columns)
    }
}

@Composable
private fun ColumnScope.ShelvesColumn(state: LedgerUiState, onUiEvent: (LedgerUiEvent) -> Unit) {
    Shelf(
        title = stringResource(Res.string.ledger_capsules),
        trailing = state.capsules.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.ledger_saved_count, it.size) },
        empty = stringResource(Res.string.ledger_capsules_empty).takeIf { state.capsules.isEmpty() },
        modifier = Modifier.tourAnchor(TourAnchorId.LedgerProofs),
    ) {
        state.capsules.forEach { c -> ProofRow(c) { onUiEvent(LedgerUiEvent.OpenCapsule(c.id)) } }
    }
    Shelf(
        title = stringResource(Res.string.ledger_suites),
        empty = stringResource(Res.string.ledger_suites_empty).takeIf { state.suites.isEmpty() },
        modifier = Modifier.tourAnchor(TourAnchorId.LedgerSuites),
    ) {
        state.suites.forEach { s -> SuiteRow(s) { onUiEvent(LedgerUiEvent.OpenSuite(s.id)) } }
    }
    Shelf(
        title = stringResource(Res.string.ledger_recent),
        empty = stringResource(Res.string.ledger_recent_empty).takeIf { state.recentSessions.isEmpty() },
    ) {
        state.recentSessions.forEach { s -> SessionRow(s) { onUiEvent(LedgerUiEvent.OpenDebrief(s.id)) } }
    }
}

@Composable
private fun Shelf(title: String, trailing: String? = null, empty: String? = null, modifier: Modifier = Modifier, rows: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title, trailing)
        if (empty != null) {
            Text(empty, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        } else {
            rows()
        }
    }
}

@Composable
private fun SectionHeader(title: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Overline(title, Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
    }
}

@Composable
private fun SessionRow(session: LedgerSessionUi, onClick: () -> Unit) {
    val outcome = outcomeText(session.outcome)
    val line = session.efficiency?.let { stringResource(Res.string.ledger_session_line, outcome, it) } ?: outcome
    Row(
        rowModifier(onClick).semantics(mergeDescendants = true) {
            contentDescription = "Session ${session.caseTitle}"
            stateDescription = outcome
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(session.caseTitle, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
        }
        session.ratingDelta?.let { delta ->
            Text(
                if (delta >= 0) "+$delta" else "−${-delta}",
                style = CounterproofTypography.uiLabel,
                color = if (delta >= 0) CounterproofColors.solved else CounterproofColors.closenessHot,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun outcomeText(outcome: SessionOutcome?): String = stringResource(
    when (outcome) {
        SessionOutcome.WITNESS -> Res.string.ledger_outcome_witness
        SessionOutcome.BUDGET -> Res.string.ledger_outcome_budget
        SessionOutcome.ABANDONED, null -> Res.string.ledger_outcome_abandoned
    },
)

/** `9C41-F0AA-12BE-77D3` → `9c41…77d3`. */
internal fun shortHash(hashText: String): String {
    val hex = hashText.replace("-", "").lowercase()
    return if (hex.length <= 8) hex else hex.take(4) + "…" + hex.takeLast(4)
}

@Composable
private fun ProofRow(capsule: LedgerCapsuleUi, onClick: () -> Unit) {
    val status = stringResource(
        when (capsule.status) {
            CapsuleVerifyStatus.Verified -> Res.string.ledger_capsule_verified
            CapsuleVerifyStatus.Mismatch, CapsuleVerifyStatus.Incompatible -> Res.string.ledger_capsule_mismatch
            CapsuleVerifyStatus.Idle, CapsuleVerifyStatus.Running -> Res.string.ledger_capsule_unverified
        },
    )
    Row(
        rowModifier(onClick).semantics(mergeDescendants = true) {
            contentDescription = "Proof card ${capsule.title}"
            stateDescription = status
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SealGlyph(capsule.glyph, capsule.status, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(capsule.title, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shortHash(capsule.hashText), style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted, maxLines = 1)
        }
        when (capsule.status) {
            CapsuleVerifyStatus.Verified -> MetaPill(stringResource(Res.string.ledger_capsule_verified_pill), fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved)

            CapsuleVerifyStatus.Mismatch, CapsuleVerifyStatus.Incompatible ->
                MetaPill(stringResource(Res.string.ledger_capsule_mismatch_pill), fill = CounterproofColors.errorTint, ink = CounterproofColors.error)

            CapsuleVerifyStatus.Idle, CapsuleVerifyStatus.Running -> Unit
        }
    }
}

/** `Merge intervals` → `MergeIntervalsTest.kt`: the Kotlin file name an exported suite is saved under. */
internal fun suiteFileName(title: String): String {
    val pascal = title.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }.joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
    return pascal.ifEmpty { "Puzzle" } + "Test.kt"
}

@Composable
private fun SuiteRow(suite: LedgerSuiteUi, onClick: () -> Unit) {
    val covered = if (suite.obligationCount <= 0) 0 else ((suite.obligationCount - suite.uncoverableCount).coerceAtLeast(0) * 100) / suite.obligationCount
    Row(
        rowModifier(onClick).semantics(mergeDescendants = true) { contentDescription = "Test suite ${suite.caseTitle}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(suiteFileName(suite.caseTitle), style = CounterproofTypography.codeInline.copy(fontSize = 13.sp), color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(Res.string.ledger_suite_covered, suite.obligationCount, covered), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
        }
        Text("→", style = CounterproofTypography.uiLabel, color = CounterproofColors.textSecondary)
    }
}

private fun rowModifier(onClick: () -> Unit): Modifier = Modifier
    .fillMaxWidth()
    .heightIn(min = 60.dp)
    .clip(RoundedCornerShape(14.dp))
    .background(CounterproofColors.bgSurface)
    .clickable(role = Role.Button, onClick = onClick)
    .padding(horizontal = 16.dp, vertical = 12.dp)

@Preview
@Composable
private fun LedgerScreenCompactPreview() {
    CounterproofPreviewTheme {
        CompositionLocalProvider(LocalPhoneSettingsAction provides {}) {
            LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }
    }
}

@Preview
@Composable
private fun LedgerScreenNewPlayerPreview() {
    CounterproofPreviewTheme {
        LedgerScreen(uiState = LedgerPreviewData.newPlayer, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun LedgerScreenExpandedPreview() {
    CounterproofPreviewTheme {
        LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "12-ledger")
@Composable
private fun LedgerStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        CompositionLocalProvider(LocalPhoneSettingsAction provides {}) {
            LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }
    }
}
