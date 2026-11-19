package dev.counterproof.app.presentation.screens.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.ledger_capsule_mismatch
import dev.counterproof.app.generated.resources.ledger_capsule_unverified
import dev.counterproof.app.generated.resources.ledger_capsule_verified
import dev.counterproof.app.generated.resources.ledger_capsules
import dev.counterproof.app.generated.resources.ledger_capsules_empty
import dev.counterproof.app.generated.resources.ledger_chart_empty
import dev.counterproof.app.generated.resources.ledger_efficiency
import dev.counterproof.app.generated.resources.ledger_families
import dev.counterproof.app.generated.resources.ledger_import_capsule
import dev.counterproof.app.generated.resources.ledger_outcome_abandoned
import dev.counterproof.app.generated.resources.ledger_outcome_budget
import dev.counterproof.app.generated.resources.ledger_outcome_witness
import dev.counterproof.app.generated.resources.ledger_provisional
import dev.counterproof.app.generated.resources.ledger_recent
import dev.counterproof.app.generated.resources.ledger_recent_empty
import dev.counterproof.app.generated.resources.ledger_rigor_detail
import dev.counterproof.app.generated.resources.ledger_rigor_label
import dev.counterproof.app.generated.resources.ledger_solved
import dev.counterproof.app.generated.resources.ledger_suite_detail
import dev.counterproof.app.generated.resources.ledger_suites
import dev.counterproof.app.generated.resources.ledger_suites_empty
import dev.counterproof.app.generated.resources.title_screen_ledger
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.capsule.SealGlyph
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.ledger.FamilyGrid
import dev.counterproof.app.presentation.components.ledger.RatingChart
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/**
 * The Ledger tab. Effects go to the host: [onOpenDebrief] and [onOpenCapsule] (through the Inspector router, so they
 * land in the Bench Inspector on Expanded), [onImportCapsule] and [onOpenSuite] (the Distill route). A note shows as a
 * snackbar.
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
 * Pure overload for `@Preview`, store screenshots and headless UI tests. Compact is one scrolling column; Medium and
 * Expanded put Rigor, the [RatingChart] and the [FamilyGrid] on the left and recent sessions, capsules and suites on the
 * right.
 */
@Composable
fun LedgerScreen(
    uiState: LedgerUiState,
    onUiEvent: (LedgerUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(modifier = modifier, title = stringResource(Res.string.title_screen_ledger)) {
        val spacing = Arrangement.spacedBy(12.dp)
        when (windowClass) {
            AppWindowClass.Compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = spacing,
            ) {
                RecordColumn(uiState, familyColumns = 2)
                ShelvesColumn(uiState, onUiEvent)
            }

            AppWindowClass.Medium, AppWindowClass.Expanded -> Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = spacing) {
                    RecordColumn(uiState, familyColumns = if (windowClass == AppWindowClass.Expanded) 3 else 2)
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = spacing) {
                    ShelvesColumn(uiState, onUiEvent)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.RecordColumn(state: LedgerUiState, familyColumns: Int) {
    RigorCard(state)
    RatingChart(points = state.history, current = state.rigor, emptyNote = stringResource(Res.string.ledger_chart_empty))
    SectionTitle(stringResource(Res.string.ledger_families))
    FamilyGrid(state.families, columns = familyColumns)
}

@Composable
private fun ColumnScope.ShelvesColumn(state: LedgerUiState, onUiEvent: (LedgerUiEvent) -> Unit) {
    SectionTitle(stringResource(Res.string.ledger_recent))
    if (state.recentSessions.isEmpty()) {
        EmptyNote(stringResource(Res.string.ledger_recent_empty))
    } else {
        state.recentSessions.forEach { s -> SessionRow(s) { onUiEvent(LedgerUiEvent.OpenDebrief(s.id)) } }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(stringResource(Res.string.ledger_capsules), Modifier.weight(1f))
        OutlinedButton(onClick = { onUiEvent(LedgerUiEvent.ImportCapsule) }, modifier = Modifier.heightIn(min = BenchTokens.MinTouch)) {
            Text(stringResource(Res.string.ledger_import_capsule), style = MonoType.value, color = BenchTokens.TextPrimary)
        }
    }
    if (state.capsules.isEmpty()) {
        EmptyNote(stringResource(Res.string.ledger_capsules_empty))
    } else {
        state.capsules.forEach { c -> CapsuleRow(c) { onUiEvent(LedgerUiEvent.OpenCapsule(c.id)) } }
    }

    SectionTitle(stringResource(Res.string.ledger_suites))
    if (state.suites.isEmpty()) {
        EmptyNote(stringResource(Res.string.ledger_suites_empty))
    } else {
        state.suites.forEach { s -> SuiteRow(s) { onUiEvent(LedgerUiEvent.OpenSuite(s.id)) } }
    }
}

@Composable
private fun RigorCard(state: LedgerUiState) {
    val rigor = state.rigor
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = "Current Rigor"
                stateDescription = "${rigor.text} · RD ${rigor.deviation} · ${rigor.band}"
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MonoText(stringResource(Res.string.ledger_rigor_label).uppercase(), style = MonoType.caption, maxLines = 1)
        Text(rigor.text, style = MonoType.value.copy(color = BenchTokens.TextPrimary, fontSize = 30.sp, lineHeight = 34.sp), maxLines = 1)
        MonoText(stringResource(Res.string.ledger_rigor_detail, rigor.deviation, rigor.band), style = MonoType.value, maxLines = 1)
        if (rigor.provisional) MonoText(stringResource(Res.string.ledger_provisional), style = MonoType.caption)
        if (state.caseCount > 0) MonoText(stringResource(Res.string.ledger_solved, state.solvedCount, state.caseCount), style = MonoType.caption)
    }
}

@Composable
private fun SessionRow(session: LedgerSessionUi, onClick: () -> Unit) {
    val outcome = outcomeText(session.outcome)
    val details = buildList {
        add(outcome)
        session.efficiency?.let { add(stringResource(Res.string.ledger_efficiency, it)) }
        session.ratingDelta?.let { add("Rigor " + if (it >= 0) "+$it" else "$it") }
    }
    Row(
        rowModifier(onClick).semantics(mergeDescendants = true) {
            contentDescription = "Session ${session.caseTitle}"
            stateDescription = outcome
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(session.caseTitle, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            MonoText(details.joinToString(" · "), style = MonoType.caption, maxLines = 1)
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

@Composable
private fun CapsuleRow(capsule: LedgerCapsuleUi, onClick: () -> Unit) {
    val status = stringResource(
        when (capsule.status) {
            CapsuleVerifyStatus.Verified -> Res.string.ledger_capsule_verified
            CapsuleVerifyStatus.Mismatch, CapsuleVerifyStatus.Incompatible -> Res.string.ledger_capsule_mismatch
            CapsuleVerifyStatus.Idle, CapsuleVerifyStatus.Running -> Res.string.ledger_capsule_unverified
        },
    )
    Row(
        rowModifier(onClick).semantics(mergeDescendants = true) {
            contentDescription = "Capsule ${capsule.title}"
            stateDescription = status
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SealGlyph(capsule.glyph, capsule.status, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(capsule.title, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            MonoText(capsule.hashText, style = MonoType.caption, maxLines = 1)
            MonoText("${capsule.originText} · $status", style = MonoType.caption, maxLines = 1)
        }
    }
}

@Composable
private fun SuiteRow(suite: LedgerSuiteUi, onClick: () -> Unit) {
    Column(
        rowModifier(onClick).semantics(mergeDescendants = true) { contentDescription = "Suite ${suite.caseTitle}" },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(suite.caseTitle, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        MonoText(stringResource(Res.string.ledger_suite_detail, suite.obligationCount, suite.candidateCount), style = MonoType.caption, maxLines = 1)
    }
}

private fun rowModifier(onClick: () -> Unit): Modifier = Modifier
    .fillMaxWidth()
    .heightIn(min = BenchTokens.MinTouch)
    .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
    .clickable(onClick = onClick)
    .padding(horizontal = 10.dp, vertical = 6.dp)

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    MonoText(text.uppercase(), modifier = modifier.padding(top = 4.dp), style = MonoType.caption, maxLines = 1)
}

@Composable
private fun EmptyNote(text: String) {
    MonoText(text, modifier = Modifier.padding(vertical = 2.dp), style = MonoType.caption)
}

@Preview
@Composable
private fun LedgerScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun LedgerScreenNewPlayerPreview() {
    AppTheme(isDarkMode = true) {
        LedgerScreen(uiState = LedgerPreviewData.newPlayer, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun LedgerScreenExpandedPreview() {
    AppTheme(isDarkMode = true) {
        LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "12-ledger")
@Composable
private fun LedgerStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
