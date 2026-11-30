package dev.counterproof.app.presentation.components.guide

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.tour_agent_graph_body
import dev.counterproof.app.generated.resources.tour_agent_graph_title
import dev.counterproof.app.generated.resources.tour_agent_probes_body
import dev.counterproof.app.generated.resources.tour_agent_probes_title
import dev.counterproof.app.generated.resources.tour_agent_replay_body
import dev.counterproof.app.generated.resources.tour_agent_replay_title
import dev.counterproof.app.generated.resources.tour_agent_transcript_body
import dev.counterproof.app.generated.resources.tour_agent_transcript_title
import dev.counterproof.app.generated.resources.tour_ai_agents_body
import dev.counterproof.app.generated.resources.tour_ai_agents_title
import dev.counterproof.app.generated.resources.tour_ai_provider_body
import dev.counterproof.app.generated.resources.tour_ai_provider_title
import dev.counterproof.app.generated.resources.tour_ai_replays_body
import dev.counterproof.app.generated.resources.tour_ai_replays_title
import dev.counterproof.app.generated.resources.tour_anchor_agent_graph
import dev.counterproof.app.generated.resources.tour_anchor_agent_probes
import dev.counterproof.app.generated.resources.tour_anchor_agent_replay
import dev.counterproof.app.generated.resources.tour_anchor_agent_transcript
import dev.counterproof.app.generated.resources.tour_anchor_agents
import dev.counterproof.app.generated.resources.tour_anchor_bout_opponent
import dev.counterproof.app.generated.resources.tour_anchor_capsule_card
import dev.counterproof.app.generated.resources.tour_anchor_capsule_import
import dev.counterproof.app.generated.resources.tour_anchor_closeness
import dev.counterproof.app.generated.resources.tour_anchor_daily
import dev.counterproof.app.generated.resources.tour_anchor_debrief_actions
import dev.counterproof.app.generated.resources.tour_anchor_debrief_rating
import dev.counterproof.app.generated.resources.tour_anchor_debrief_witness
import dev.counterproof.app.generated.resources.tour_anchor_distill_actions
import dev.counterproof.app.generated.resources.tour_anchor_distill_matrix
import dev.counterproof.app.generated.resources.tour_anchor_distill_source
import dev.counterproof.app.generated.resources.tour_anchor_foundry_form
import dev.counterproof.app.generated.resources.tour_anchor_foundry_graph
import dev.counterproof.app.generated.resources.tour_anchor_foundry_variants
import dev.counterproof.app.generated.resources.tour_anchor_import_cases
import dev.counterproof.app.generated.resources.tour_anchor_import_summary
import dev.counterproof.app.generated.resources.tour_anchor_input
import dev.counterproof.app.generated.resources.tour_anchor_lineage_pairs
import dev.counterproof.app.generated.resources.tour_anchor_lineage_progress
import dev.counterproof.app.generated.resources.tour_anchor_mastery
import dev.counterproof.app.generated.resources.tour_anchor_modes
import dev.counterproof.app.generated.resources.tour_anchor_preview
import dev.counterproof.app.generated.resources.tour_anchor_proofs
import dev.counterproof.app.generated.resources.tour_anchor_provider
import dev.counterproof.app.generated.resources.tour_anchor_rating
import dev.counterproof.app.generated.resources.tour_anchor_replay_lanes
import dev.counterproof.app.generated.resources.tour_anchor_replay_slice
import dev.counterproof.app.generated.resources.tour_anchor_replay_timeline
import dev.counterproof.app.generated.resources.tour_anchor_replay_watch
import dev.counterproof.app.generated.resources.tour_anchor_replays
import dev.counterproof.app.generated.resources.tour_anchor_rulings_deck
import dev.counterproof.app.generated.resources.tour_anchor_rulings_export
import dev.counterproof.app.generated.resources.tour_anchor_rulings_fuzz
import dev.counterproof.app.generated.resources.tour_anchor_rulings_survivors
import dev.counterproof.app.generated.resources.tour_anchor_spec_code
import dev.counterproof.app.generated.resources.tour_anchor_suites
import dev.counterproof.app.generated.resources.tour_anchor_telemetry_export
import dev.counterproof.app.generated.resources.tour_anchor_telemetry_opt_in
import dev.counterproof.app.generated.resources.tour_anchor_tools
import dev.counterproof.app.generated.resources.tour_anchor_trace
import dev.counterproof.app.generated.resources.tour_anchor_tunnel_families
import dev.counterproof.app.generated.resources.tour_anchor_tunnel_plot
import dev.counterproof.app.generated.resources.tour_anchor_tunnel_verdict
import dev.counterproof.app.generated.resources.tour_bout_input_body
import dev.counterproof.app.generated.resources.tour_bout_input_title
import dev.counterproof.app.generated.resources.tour_bout_opponent_body
import dev.counterproof.app.generated.resources.tour_bout_opponent_title
import dev.counterproof.app.generated.resources.tour_bout_run_body
import dev.counterproof.app.generated.resources.tour_bout_run_title
import dev.counterproof.app.generated.resources.tour_capsule_card_body
import dev.counterproof.app.generated.resources.tour_capsule_card_title
import dev.counterproof.app.generated.resources.tour_capsule_import_body
import dev.counterproof.app.generated.resources.tour_capsule_import_desktop
import dev.counterproof.app.generated.resources.tour_capsule_import_title
import dev.counterproof.app.generated.resources.tour_closeness_body
import dev.counterproof.app.generated.resources.tour_closeness_title
import dev.counterproof.app.generated.resources.tour_debrief_actions_body
import dev.counterproof.app.generated.resources.tour_debrief_actions_title
import dev.counterproof.app.generated.resources.tour_debrief_rating_body
import dev.counterproof.app.generated.resources.tour_debrief_rating_title
import dev.counterproof.app.generated.resources.tour_debrief_witness_body
import dev.counterproof.app.generated.resources.tour_debrief_witness_title
import dev.counterproof.app.generated.resources.tour_distill_actions_body
import dev.counterproof.app.generated.resources.tour_distill_actions_title
import dev.counterproof.app.generated.resources.tour_distill_matrix_body
import dev.counterproof.app.generated.resources.tour_distill_matrix_title
import dev.counterproof.app.generated.resources.tour_distill_source_body
import dev.counterproof.app.generated.resources.tour_distill_source_title
import dev.counterproof.app.generated.resources.tour_foundry_form_body
import dev.counterproof.app.generated.resources.tour_foundry_form_title
import dev.counterproof.app.generated.resources.tour_foundry_graph_body
import dev.counterproof.app.generated.resources.tour_foundry_graph_title
import dev.counterproof.app.generated.resources.tour_foundry_variants_body
import dev.counterproof.app.generated.resources.tour_foundry_variants_title
import dev.counterproof.app.generated.resources.tour_import_cases_body
import dev.counterproof.app.generated.resources.tour_import_cases_title
import dev.counterproof.app.generated.resources.tour_import_summary_body
import dev.counterproof.app.generated.resources.tour_import_summary_title
import dev.counterproof.app.generated.resources.tour_inputs_body
import dev.counterproof.app.generated.resources.tour_inputs_title
import dev.counterproof.app.generated.resources.tour_lab_body
import dev.counterproof.app.generated.resources.tour_lab_title
import dev.counterproof.app.generated.resources.tour_lineage_pairs_body
import dev.counterproof.app.generated.resources.tour_lineage_pairs_title
import dev.counterproof.app.generated.resources.tour_lineage_progress_body
import dev.counterproof.app.generated.resources.tour_lineage_progress_title
import dev.counterproof.app.generated.resources.tour_modes_body
import dev.counterproof.app.generated.resources.tour_modes_title
import dev.counterproof.app.generated.resources.tour_progress_mastery_body
import dev.counterproof.app.generated.resources.tour_progress_mastery_title
import dev.counterproof.app.generated.resources.tour_progress_proofs_body
import dev.counterproof.app.generated.resources.tour_progress_proofs_title
import dev.counterproof.app.generated.resources.tour_progress_rating_body
import dev.counterproof.app.generated.resources.tour_progress_rating_title
import dev.counterproof.app.generated.resources.tour_progress_suites_body
import dev.counterproof.app.generated.resources.tour_progress_suites_title
import dev.counterproof.app.generated.resources.tour_puzzles_daily_body
import dev.counterproof.app.generated.resources.tour_puzzles_daily_title
import dev.counterproof.app.generated.resources.tour_puzzles_modes_body
import dev.counterproof.app.generated.resources.tour_puzzles_modes_title
import dev.counterproof.app.generated.resources.tour_puzzles_preview_body
import dev.counterproof.app.generated.resources.tour_puzzles_preview_title
import dev.counterproof.app.generated.resources.tour_replay_lanes_body
import dev.counterproof.app.generated.resources.tour_replay_lanes_title
import dev.counterproof.app.generated.resources.tour_replay_slice_body
import dev.counterproof.app.generated.resources.tour_replay_slice_desktop
import dev.counterproof.app.generated.resources.tour_replay_slice_title
import dev.counterproof.app.generated.resources.tour_replay_timeline_body
import dev.counterproof.app.generated.resources.tour_replay_timeline_desktop
import dev.counterproof.app.generated.resources.tour_replay_timeline_title
import dev.counterproof.app.generated.resources.tour_replay_watch_body
import dev.counterproof.app.generated.resources.tour_replay_watch_title
import dev.counterproof.app.generated.resources.tour_rulings_deck_body
import dev.counterproof.app.generated.resources.tour_rulings_deck_desktop
import dev.counterproof.app.generated.resources.tour_rulings_deck_title
import dev.counterproof.app.generated.resources.tour_rulings_export_body
import dev.counterproof.app.generated.resources.tour_rulings_export_title
import dev.counterproof.app.generated.resources.tour_rulings_fuzz_body
import dev.counterproof.app.generated.resources.tour_rulings_fuzz_desktop
import dev.counterproof.app.generated.resources.tour_rulings_fuzz_title
import dev.counterproof.app.generated.resources.tour_rulings_survivors_body
import dev.counterproof.app.generated.resources.tour_rulings_survivors_title
import dev.counterproof.app.generated.resources.tour_solve_input_body
import dev.counterproof.app.generated.resources.tour_solve_input_title
import dev.counterproof.app.generated.resources.tour_solve_run_body
import dev.counterproof.app.generated.resources.tour_solve_run_title
import dev.counterproof.app.generated.resources.tour_solve_spec_body
import dev.counterproof.app.generated.resources.tour_solve_spec_title
import dev.counterproof.app.generated.resources.tour_solve_tools_body
import dev.counterproof.app.generated.resources.tour_solve_tools_desktop
import dev.counterproof.app.generated.resources.tour_solve_tools_title
import dev.counterproof.app.generated.resources.tour_solve_trace_body
import dev.counterproof.app.generated.resources.tour_solve_trace_desktop
import dev.counterproof.app.generated.resources.tour_solve_trace_title
import dev.counterproof.app.generated.resources.tour_telemetry_export_body
import dev.counterproof.app.generated.resources.tour_telemetry_export_title
import dev.counterproof.app.generated.resources.tour_telemetry_opt_in_body
import dev.counterproof.app.generated.resources.tour_telemetry_opt_in_title
import dev.counterproof.app.generated.resources.tour_tunnel_families_body
import dev.counterproof.app.generated.resources.tour_tunnel_families_title
import dev.counterproof.app.generated.resources.tour_tunnel_plot_body
import dev.counterproof.app.generated.resources.tour_tunnel_plot_title
import dev.counterproof.app.generated.resources.tour_tunnel_verdict_body
import dev.counterproof.app.generated.resources.tour_tunnel_verdict_title
import dev.counterproof.app.generated.resources.tour_welcome_body
import dev.counterproof.app.generated.resources.tour_welcome_title
import dev.counterproof.app.presentation.components.common.DesktopShortcut
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.LedgerScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.TopLevelScreenRoute
import org.jetbrains.compose.resources.StringResource

/**
 * Which tour runs. [QuickOverview] is the five-step tour across the app (first launch and Replay Guided Tour). [Solve],
 * [Puzzles], [Progress] and [AiLab] are the top-level page tours: each names its own tab, and runs in place when the
 * user is already on that tab. The rest are page tours of pushed screens and Inspector tabs: every step has a null
 * [TourStep.route], so they always run in place and never touch navigation (a live search, trace, match or agent run
 * keeps going underneath).
 */
enum class TourKind {
    QuickOverview,
    Solve,
    Puzzles,
    Progress,
    AiLab,
    Replay,
    Rulings,
    Distill,
    Tunnel,
    Lineage,
    Bout,
    Debrief,
    Capsule,
    AgentRun,
    Foundry,
    Telemetry,
    ImportData,
}

/**
 * One stop of a tour: the tab it shows ([route]; null keeps the tour in place on whatever screen is showing), what it
 * spotlights (null = a centered card) and its platform-neutral copy. [desktopHint] is an extra keyboard line the card
 * shows only on Desktop, never on Android or a Compact window; when it names a modified key, its `%1$s` is filled with
 * [desktopHintKey]'s platform-native label (`⌘J` on a Mac, `Ctrl+J` on Windows and Linux).
 */
data class TourStep(
    val route: TopLevelScreenRoute? = null,
    val anchor: TourAnchorId?,
    val title: StringResource,
    val body: StringResource,
    val desktopHint: StringResource? = null,
    val desktopHintKey: DesktopShortcut? = null,
)

/** The scripts: the ~25 second Quick Overview and one 2–5 step page tour per screen. */
object TourScript {
    /** The Quick Overview (kept for callers that predate the page tours). */
    val steps: List<TourStep> get() = stepsFor(TourKind.QuickOverview)

    fun stepsFor(kind: TourKind): List<TourStep> = when (kind) {
        TourKind.QuickOverview -> quickOverview
        TourKind.Solve -> solve
        TourKind.Puzzles -> puzzles
        TourKind.Progress -> progress
        TourKind.AiLab -> aiLab
        TourKind.Replay -> replay
        TourKind.Rulings -> rulings
        TourKind.Distill -> distill
        TourKind.Tunnel -> tunnel
        TourKind.Lineage -> lineage
        TourKind.Bout -> bout
        TourKind.Debrief -> debrief
        TourKind.Capsule -> capsule
        TourKind.AgentRun -> agentRun
        TourKind.Foundry -> foundry
        TourKind.Telemetry -> telemetry
        TourKind.ImportData -> importData
    }

    /** A step that shows [route] first. */
    private fun on(
        route: TopLevelScreenRoute,
        anchor: TourAnchorId?,
        title: StringResource,
        body: StringResource,
        desktopHint: StringResource? = null,
        desktopHintKey: DesktopShortcut? = null,
    ) = TourStep(route = route, anchor = anchor, title = title, body = body, desktopHint = desktopHint, desktopHintKey = desktopHintKey)

    /** A step that stays on the screen already showing. */
    private fun here(
        anchor: TourAnchorId,
        title: StringResource,
        body: StringResource,
        desktopHint: StringResource? = null,
        desktopHintKey: DesktopShortcut? = null,
    ) = TourStep(route = null, anchor = anchor, title = title, body = body, desktopHint = desktopHint, desktopHintKey = desktopHintKey)

    // ── Cross-tab ──

    private val quickOverview = listOf(
        on(BenchScreenRoute, null, Res.string.tour_welcome_title, Res.string.tour_welcome_body),
        on(BenchScreenRoute, TourAnchorId.InputStage, Res.string.tour_inputs_title, Res.string.tour_inputs_body),
        on(BenchScreenRoute, TourAnchorId.ClosenessAndRun, Res.string.tour_closeness_title, Res.string.tour_closeness_body),
        on(DocketScreenRoute, TourAnchorId.DocketModes, Res.string.tour_modes_title, Res.string.tour_modes_body),
        on(LabScreenRoute, TourAnchorId.LabProvider, Res.string.tour_lab_title, Res.string.tour_lab_body),
    )

    // ── Top-level pages ──

    private val solve = listOf(
        on(BenchScreenRoute, TourAnchorId.SpecAndCode, Res.string.tour_solve_spec_title, Res.string.tour_solve_spec_body),
        on(BenchScreenRoute, TourAnchorId.InputStage, Res.string.tour_solve_input_title, Res.string.tour_solve_input_body),
        on(BenchScreenRoute, TourAnchorId.ClosenessAndRun, Res.string.tour_solve_run_title, Res.string.tour_solve_run_body),
        on(BenchScreenRoute, TourAnchorId.TraceDrawer, Res.string.tour_solve_trace_title, Res.string.tour_solve_trace_body, Res.string.tour_solve_trace_desktop, DesktopShortcut.ToggleTrace),
        on(BenchScreenRoute, TourAnchorId.TopBarTools, Res.string.tour_solve_tools_title, Res.string.tour_solve_tools_body, Res.string.tour_solve_tools_desktop, DesktopShortcut.QuickActions),
    )

    private val puzzles = listOf(
        on(DocketScreenRoute, TourAnchorId.DocketDaily, Res.string.tour_puzzles_daily_title, Res.string.tour_puzzles_daily_body),
        on(DocketScreenRoute, TourAnchorId.DocketModes, Res.string.tour_puzzles_modes_title, Res.string.tour_puzzles_modes_body),
        on(DocketScreenRoute, TourAnchorId.DocketPreview, Res.string.tour_puzzles_preview_title, Res.string.tour_puzzles_preview_body),
    )

    private val progress = listOf(
        on(LedgerScreenRoute, TourAnchorId.LedgerRating, Res.string.tour_progress_rating_title, Res.string.tour_progress_rating_body),
        on(LedgerScreenRoute, TourAnchorId.LedgerMastery, Res.string.tour_progress_mastery_title, Res.string.tour_progress_mastery_body),
        on(LedgerScreenRoute, TourAnchorId.LedgerProofs, Res.string.tour_progress_proofs_title, Res.string.tour_progress_proofs_body),
        on(LedgerScreenRoute, TourAnchorId.LedgerSuites, Res.string.tour_progress_suites_title, Res.string.tour_progress_suites_body),
    )

    private val aiLab = listOf(
        on(LabScreenRoute, TourAnchorId.LabProvider, Res.string.tour_ai_provider_title, Res.string.tour_ai_provider_body),
        on(LabScreenRoute, TourAnchorId.LabAgents, Res.string.tour_ai_agents_title, Res.string.tour_ai_agents_body),
        on(LabScreenRoute, TourAnchorId.LabReplays, Res.string.tour_ai_replays_title, Res.string.tour_ai_replays_body),
    )

    // ── Sub-screens (always in place) ──

    private val replay = listOf(
        here(TourAnchorId.ReplayTimeline, Res.string.tour_replay_timeline_title, Res.string.tour_replay_timeline_body, Res.string.tour_replay_timeline_desktop, DesktopShortcut.Shift),
        here(TourAnchorId.ReplayLanes, Res.string.tour_replay_lanes_title, Res.string.tour_replay_lanes_body),
        here(TourAnchorId.ReplaySlice, Res.string.tour_replay_slice_title, Res.string.tour_replay_slice_body, Res.string.tour_replay_slice_desktop),
        here(TourAnchorId.ReplayWatch, Res.string.tour_replay_watch_title, Res.string.tour_replay_watch_body),
    )

    private val rulings = listOf(
        here(TourAnchorId.RulingsFuzzBar, Res.string.tour_rulings_fuzz_title, Res.string.tour_rulings_fuzz_body, Res.string.tour_rulings_fuzz_desktop),
        here(TourAnchorId.RulingsSurvivors, Res.string.tour_rulings_survivors_title, Res.string.tour_rulings_survivors_body),
        here(TourAnchorId.RulingsDeck, Res.string.tour_rulings_deck_title, Res.string.tour_rulings_deck_body, Res.string.tour_rulings_deck_desktop),
        here(TourAnchorId.RulingsExport, Res.string.tour_rulings_export_title, Res.string.tour_rulings_export_body),
    )

    private val distill = listOf(
        here(TourAnchorId.DistillMatrix, Res.string.tour_distill_matrix_title, Res.string.tour_distill_matrix_body),
        here(TourAnchorId.DistillSource, Res.string.tour_distill_source_title, Res.string.tour_distill_source_body),
        here(TourAnchorId.DistillActions, Res.string.tour_distill_actions_title, Res.string.tour_distill_actions_body),
    )

    private val tunnel = listOf(
        here(TourAnchorId.TunnelFamilies, Res.string.tour_tunnel_families_title, Res.string.tour_tunnel_families_body),
        here(TourAnchorId.TunnelPlot, Res.string.tour_tunnel_plot_title, Res.string.tour_tunnel_plot_body),
        here(TourAnchorId.TunnelVerdict, Res.string.tour_tunnel_verdict_title, Res.string.tour_tunnel_verdict_body),
    )

    private val lineage = listOf(
        here(TourAnchorId.LineageProgress, Res.string.tour_lineage_progress_title, Res.string.tour_lineage_progress_body),
        here(TourAnchorId.LineagePairs, Res.string.tour_lineage_pairs_title, Res.string.tour_lineage_pairs_body),
    )

    private val bout = listOf(
        here(TourAnchorId.BoutOpponent, Res.string.tour_bout_opponent_title, Res.string.tour_bout_opponent_body),
        here(TourAnchorId.InputStage, Res.string.tour_bout_input_title, Res.string.tour_bout_input_body),
        here(TourAnchorId.ClosenessAndRun, Res.string.tour_bout_run_title, Res.string.tour_bout_run_body),
    )

    private val debrief = listOf(
        here(TourAnchorId.DebriefRating, Res.string.tour_debrief_rating_title, Res.string.tour_debrief_rating_body),
        here(TourAnchorId.DebriefWitness, Res.string.tour_debrief_witness_title, Res.string.tour_debrief_witness_body),
        here(TourAnchorId.DebriefActions, Res.string.tour_debrief_actions_title, Res.string.tour_debrief_actions_body),
    )

    private val capsule = listOf(
        here(TourAnchorId.CapsuleCard, Res.string.tour_capsule_card_title, Res.string.tour_capsule_card_body),
        here(TourAnchorId.CapsuleImport, Res.string.tour_capsule_import_title, Res.string.tour_capsule_import_body, Res.string.tour_capsule_import_desktop, DesktopShortcut.ImportProof),
    )

    private val agentRun = listOf(
        here(TourAnchorId.AgentGraph, Res.string.tour_agent_graph_title, Res.string.tour_agent_graph_body),
        here(TourAnchorId.AgentReplayBar, Res.string.tour_agent_replay_title, Res.string.tour_agent_replay_body),
        here(TourAnchorId.AgentProbes, Res.string.tour_agent_probes_title, Res.string.tour_agent_probes_body),
        here(TourAnchorId.AgentTranscript, Res.string.tour_agent_transcript_title, Res.string.tour_agent_transcript_body),
    )

    private val foundry = listOf(
        here(TourAnchorId.FoundryForm, Res.string.tour_foundry_form_title, Res.string.tour_foundry_form_body),
        here(TourAnchorId.FoundryGraph, Res.string.tour_foundry_graph_title, Res.string.tour_foundry_graph_body),
        here(TourAnchorId.FoundryVariants, Res.string.tour_foundry_variants_title, Res.string.tour_foundry_variants_body),
    )

    private val telemetry = listOf(
        here(TourAnchorId.TelemetryOptIn, Res.string.tour_telemetry_opt_in_title, Res.string.tour_telemetry_opt_in_body),
        here(TourAnchorId.TelemetryExport, Res.string.tour_telemetry_export_title, Res.string.tour_telemetry_export_body),
    )

    private val importData = listOf(
        here(TourAnchorId.ImportCases, Res.string.tour_import_cases_title, Res.string.tour_import_cases_body),
        here(TourAnchorId.ImportSummary, Res.string.tour_import_summary_title, Res.string.tour_import_summary_body),
    )

    /** How the spotlight names each anchor to accessibility services. */
    fun anchorLabel(id: TourAnchorId): StringResource = when (id) {
        TourAnchorId.InputStage -> Res.string.tour_anchor_input
        TourAnchorId.ClosenessAndRun -> Res.string.tour_anchor_closeness
        TourAnchorId.DocketModes -> Res.string.tour_anchor_modes
        TourAnchorId.LabProvider -> Res.string.tour_anchor_provider
        TourAnchorId.TopBarTools -> Res.string.tour_anchor_tools
        TourAnchorId.SpecAndCode -> Res.string.tour_anchor_spec_code
        TourAnchorId.TraceDrawer -> Res.string.tour_anchor_trace
        TourAnchorId.DocketDaily -> Res.string.tour_anchor_daily
        TourAnchorId.DocketPreview -> Res.string.tour_anchor_preview
        TourAnchorId.LedgerRating -> Res.string.tour_anchor_rating
        TourAnchorId.LedgerProofs -> Res.string.tour_anchor_proofs
        TourAnchorId.LabAgents -> Res.string.tour_anchor_agents
        TourAnchorId.LabReplays -> Res.string.tour_anchor_replays
        TourAnchorId.ReplayTimeline -> Res.string.tour_anchor_replay_timeline
        TourAnchorId.ReplayLanes -> Res.string.tour_anchor_replay_lanes
        TourAnchorId.ReplaySlice -> Res.string.tour_anchor_replay_slice
        TourAnchorId.ReplayWatch -> Res.string.tour_anchor_replay_watch
        TourAnchorId.RulingsFuzzBar -> Res.string.tour_anchor_rulings_fuzz
        TourAnchorId.RulingsSurvivors -> Res.string.tour_anchor_rulings_survivors
        TourAnchorId.RulingsDeck -> Res.string.tour_anchor_rulings_deck
        TourAnchorId.RulingsExport -> Res.string.tour_anchor_rulings_export
        TourAnchorId.DistillMatrix -> Res.string.tour_anchor_distill_matrix
        TourAnchorId.DistillSource -> Res.string.tour_anchor_distill_source
        TourAnchorId.DistillActions -> Res.string.tour_anchor_distill_actions
        TourAnchorId.TunnelFamilies -> Res.string.tour_anchor_tunnel_families
        TourAnchorId.TunnelPlot -> Res.string.tour_anchor_tunnel_plot
        TourAnchorId.TunnelVerdict -> Res.string.tour_anchor_tunnel_verdict
        TourAnchorId.LineageProgress -> Res.string.tour_anchor_lineage_progress
        TourAnchorId.LineagePairs -> Res.string.tour_anchor_lineage_pairs
        TourAnchorId.BoutOpponent -> Res.string.tour_anchor_bout_opponent
        TourAnchorId.LedgerMastery -> Res.string.tour_anchor_mastery
        TourAnchorId.LedgerSuites -> Res.string.tour_anchor_suites
        TourAnchorId.DebriefRating -> Res.string.tour_anchor_debrief_rating
        TourAnchorId.DebriefWitness -> Res.string.tour_anchor_debrief_witness
        TourAnchorId.DebriefActions -> Res.string.tour_anchor_debrief_actions
        TourAnchorId.CapsuleCard -> Res.string.tour_anchor_capsule_card
        TourAnchorId.CapsuleImport -> Res.string.tour_anchor_capsule_import
        TourAnchorId.AgentGraph -> Res.string.tour_anchor_agent_graph
        TourAnchorId.AgentReplayBar -> Res.string.tour_anchor_agent_replay
        TourAnchorId.AgentProbes -> Res.string.tour_anchor_agent_probes
        TourAnchorId.AgentTranscript -> Res.string.tour_anchor_agent_transcript
        TourAnchorId.FoundryForm -> Res.string.tour_anchor_foundry_form
        TourAnchorId.FoundryGraph -> Res.string.tour_anchor_foundry_graph
        TourAnchorId.FoundryVariants -> Res.string.tour_anchor_foundry_variants
        TourAnchorId.TelemetryOptIn -> Res.string.tour_anchor_telemetry_opt_in
        TourAnchorId.TelemetryExport -> Res.string.tour_anchor_telemetry_export
        TourAnchorId.ImportCases -> Res.string.tour_anchor_import_cases
        TourAnchorId.ImportSummary -> Res.string.tour_anchor_import_summary
    }
}

/**
 * The tour as the overlay draws it. [originRoute] is the tab the user was on when it started, restored when a Quick
 * Overview ends or a navigating tour is skipped. [inPlace] is true while the tour has never moved the app: it then ends
 * exactly where it started, with no navigation at all.
 */
data class TourUiState(
    val active: Boolean = false,
    val index: Int = 0,
    val isReplay: Boolean = false,
    val originRoute: TopLevelScreenRoute? = null,
    val kind: TourKind = TourKind.QuickOverview,
    val steps: List<TourStep> = TourScript.stepsFor(kind),
    val inPlace: Boolean = false,
) {
    val step: TourStep get() = steps[index]
    val total: Int get() = steps.size
    val isFirst: Boolean get() = index == 0
    val isLast: Boolean get() = index == steps.lastIndex
}

/**
 * How the tour moves the app between tabs; bound by the nav host. [takeCovering] pops the pushed screens the tour may
 * safely put back later (Settings, where Replay Guided Tour lives) so the tab's own screen shows under the spotlight;
 * [hasCovering] says whether such a screen is on top right now.
 */
interface TourRouteHost {
    val currentTab: TopLevelScreenRoute?

    /** Whether a screen [takeCovering] would set aside (Settings) sits on top of the current tab. */
    val hasCovering: Boolean get() = false

    fun showTab(route: TopLevelScreenRoute)

    fun takeCovering(): List<ScreenRoute> = emptyList()

    fun restore(tab: TopLevelScreenRoute, covering: List<ScreenRoute>) {
        showTab(tab)
    }
}

/**
 * Runs a guided tour and calls [onCompleted] when it ends (the app persists `tourSeen`).
 *
 * A tour runs **in place** when every step has a null route (the sub-screen page tours), or when a top-level page tour
 * starts on its own tab with no Settings screen covering it. In place, the controller never calls the
 * [TourRouteHost]: no tab switch, no set-aside, and [skip] / [finish] just close the overlay, so a live search, trace,
 * bot match or agent run underneath is left untouched.
 *
 * Otherwise [start] remembers the origin tab, sets aside a covering Settings screen and switches to each step's tab.
 * [skip] puts the user back where they started (Settings included). [finish] does too for the Quick Overview, but a
 * top-level page tour finishes on its own tab (with any set-aside Settings left closed), so the user can try it at once.
 */
@Stable
class TourController(
    private val script: (TourKind) -> List<TourStep> = TourScript::stepsFor,
    private val onCompleted: () -> Unit = {},
) {
    var state: TourUiState by mutableStateOf(TourUiState(steps = script(TourKind.QuickOverview)))
        private set

    private var host: TourRouteHost? = null
    private var covering: List<ScreenRoute> = emptyList()

    /** Binds (or with null, unbinds) the nav host. A navigating tour already running moves to its current step's tab. */
    fun bindRouteHost(routeHost: TourRouteHost?) {
        host = routeHost
        if (routeHost != null && state.active && !state.inPlace) state.step.route?.let(routeHost::showTab)
    }

    /**
     * Starts the [kind] tour on its first step. While a tour runs, switches to [kind] and keeps the first origin; the
     * run stays in place only while every tour in it would.
     */
    fun start(isReplay: Boolean, kind: TourKind = TourKind.QuickOverview) {
        val steps = script(kind)
        if (state.active) {
            val inPlace = state.inPlace && runsInPlace(kind, steps)
            // The first move of a run that was in place until now: set Settings aside like a fresh start would.
            if (state.inPlace && !inPlace) covering = host?.takeCovering().orEmpty()
            state = state.copy(index = 0, kind = kind, steps = steps, inPlace = inPlace)
            showStep()
            return
        }
        val inPlace = runsInPlace(kind, steps)
        val origin = host?.currentTab
        covering = if (inPlace) emptyList() else host?.takeCovering().orEmpty()
        state = TourUiState(active = true, index = 0, isReplay = isReplay, originRoute = origin, kind = kind, steps = steps, inPlace = inPlace)
        showStep()
    }

    /** The next step; on the last step this finishes the tour. */
    fun next() {
        if (!state.active) return
        if (state.isLast) finish() else go(state.index + 1)
    }

    fun back() {
        if (state.active && !state.isFirst) go(state.index - 1)
    }

    fun skip() = end(restoreOrigin = true)

    fun finish() = end(restoreOrigin = state.kind == TourKind.QuickOverview)

    /**
     * In place: a script with no routes, or a single-tab page tour (never the Quick Overview) started on that very tab
     * with nothing covering it.
     */
    private fun runsInPlace(kind: TourKind, steps: List<TourStep>): Boolean {
        if (steps.all { it.route == null }) return true
        if (kind == TourKind.QuickOverview) return false
        val routeHost = host ?: return false
        val tab = steps.first().route
        return steps.all { it.route == tab } && routeHost.currentTab == tab && !routeHost.hasCovering
    }

    private fun go(index: Int) {
        state = state.copy(index = index.coerceIn(0, state.steps.lastIndex))
        showStep()
    }

    private fun showStep() {
        if (state.inPlace) return
        state.step.route?.let { host?.showTab(it) }
    }

    private fun end(restoreOrigin: Boolean) {
        if (!state.active) return
        val inPlace = state.inPlace
        val origin = state.originRoute
        val here = state.step.route
        state = state.copy(active = false)
        if (!inPlace) {
            if (restoreOrigin) {
                if (origin != null) host?.restore(origin, covering)
            } else if (here != null) {
                host?.showTab(here)
            }
        }
        covering = emptyList()
        onCompleted()
    }
}

/** Where the coach card goes: centered, docked to the top or bottom edge (Compact), beside the spotlight, or bottom-end. */
enum class CardPlacementKind { Centered, DockTop, DockBottom, Beside, FallbackBottomEnd }

/** A card position: [offset] is its top-left corner, in the units of the viewport it was computed for. */
data class CardPlacement(val kind: CardPlacementKind, val offset: Offset)

/** The card size used before the real one is measured (dp). */
val DefaultTourCardSize = Size(360f, 240f)

/**
 * Pure placement math for the coach card, unit-agnostic (pass dp or px consistently).
 *
 * - No [anchorRect]: [CardPlacementKind.Centered] in [viewport].
 * - Compact: a full-width dock on the edge opposite the spotlight (bottom when the spotlight's center is in the top
 *   half, top otherwise), inset by [margin].
 * - Medium and Expanded: beside the spotlight on the side with the most clearance, among the sides offering at least
 *   [minClearance] and room for the card plus two margins; centered on the spotlight along the other axis and clamped
 *   to [margin] inside [viewport]. No side qualifies: [CardPlacementKind.FallbackBottomEnd].
 */
fun computeCardPlacement(
    viewport: Rect,
    anchorRect: Rect?,
    isCompact: Boolean,
    cardSize: Size = DefaultTourCardSize,
    margin: Float = 16f,
    minClearance: Float = 200f,
): CardPlacement {
    val w = cardSize.width
    val h = cardSize.height
    fun clampX(x: Float) = x.coerceIn(viewport.left + margin, (viewport.right - margin - w).coerceAtLeast(viewport.left + margin))
    fun clampY(y: Float) = y.coerceIn(viewport.top + margin, (viewport.bottom - margin - h).coerceAtLeast(viewport.top + margin))

    if (anchorRect == null) {
        return CardPlacement(CardPlacementKind.Centered, Offset(clampX(viewport.center.x - w / 2f), clampY(viewport.center.y - h / 2f)))
    }
    if (isCompact) {
        val dockBottom = anchorRect.center.y < viewport.center.y
        return if (dockBottom) {
            CardPlacement(CardPlacementKind.DockBottom, Offset(viewport.left + margin, clampY(viewport.bottom - margin - h)))
        } else {
            CardPlacement(CardPlacementKind.DockTop, Offset(viewport.left + margin, viewport.top + margin))
        }
    }

    val below = viewport.bottom - anchorRect.bottom
    val right = viewport.right - anchorRect.right
    val above = anchorRect.top - viewport.top
    val left = anchorRect.left - viewport.left
    // Ties go in this order: below, right, above, left.
    val candidates = listOf(
        below to (h + margin * 2),
        right to (w + margin * 2),
        above to (h + margin * 2),
        left to (w + margin * 2),
    )
    var best = -1
    var bestClearance = 0f
    candidates.forEachIndexed { i, (clearance, needed) ->
        if (clearance >= minClearance && clearance >= needed && clearance > bestClearance) {
            best = i
            bestClearance = clearance
        }
    }
    val offset = when (best) {
        0 -> Offset(clampX(anchorRect.center.x - w / 2f), anchorRect.bottom + margin)
        1 -> Offset(anchorRect.right + margin, clampY(anchorRect.center.y - h / 2f))
        2 -> Offset(clampX(anchorRect.center.x - w / 2f), anchorRect.top - margin - h)
        3 -> Offset(anchorRect.left - margin - w, clampY(anchorRect.center.y - h / 2f))
        else -> return CardPlacement(CardPlacementKind.FallbackBottomEnd, Offset(clampX(viewport.right - margin - w), clampY(viewport.bottom - margin - h)))
    }
    return CardPlacement(CardPlacementKind.Beside, offset)
}
