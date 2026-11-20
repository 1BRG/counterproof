package dev.counterproof.app.presentation.screens.lab

import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.engine.casefile.ClaimKind

/** Lab fixtures for previews and headless UI tests. */
object LabPreviewData {
    private const val DAY = 86_400_000L
    private const val NOV_20 = 20_412L * DAY

    val cases: List<LabCaseOptionUi> = listOf(
        LabCaseOptionUi("longest-run", "Longest increasing run", ClaimKind.REFUTE),
        LabCaseOptionUi("midpoint-overflow", "Midpoint overflow", ClaimKind.REFUTE),
        LabCaseOptionUi("coins-greedy", "Greedy coin change", ClaimKind.REFUTE),
    )

    val bundledRun = LabRunUi(
        id = "bundled:adversary-longest-run",
        agentKind = AgentKind.ADVERSARY,
        caseId = "longest-run",
        caseTitle = "Longest increasing run",
        provider = "anthropic",
        model = "claude-sonnet-5-5",
        outcome = AgentOutcome.WITNESS,
        llmCalls = 13,
        toolCalls = 12,
        replayVerified = true,
        bundled = true,
        startedAt = NOV_20,
    )

    val myRun = LabRunUi(
        id = "run-1",
        agentKind = AgentKind.ADVERSARY,
        caseId = "midpoint-overflow",
        caseTitle = "Midpoint overflow",
        provider = "ollama",
        model = "llama3.2",
        outcome = AgentOutcome.BUDGET,
        llmCalls = 24,
        toolCalls = 31,
        replayVerified = null,
        bundled = false,
        startedAt = NOV_20 + 3_600_000L,
    )

    /** Android with no key: replay only. */
    val replayOnly = LabUiState(
        loading = false,
        provider = LabProviderUi.ReplayOnly,
        cases = cases,
        selectedCaseId = "longest-run",
        bundledRuns = listOf(bundledRun),
        myRuns = emptyList(),
        isDesktop = false,
    )

    /** Desktop with an Anthropic key: live runs, own runs and the desktop tools. */
    val desktopCloud = LabUiState(
        loading = false,
        provider = LabProviderUi(AiProviderKind.ANTHROPIC, "Anthropic", "claude-sonnet-5-5", configured = true, deidentify = true),
        cases = cases,
        selectedCaseId = "midpoint-overflow",
        bundledRuns = listOf(bundledRun),
        myRuns = listOf(myRun),
        isDesktop = true,
    )
}
