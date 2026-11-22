package dev.counterproof.app.presentation.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every navigation destination in the app.
 *
 * `@SerialName` values are the wire format on disk — keep them stable when
 * renaming routes.
 */
@Serializable
sealed interface ScreenRoute : NavKey

/** Marker for routes that root a top-level back stack (a destination in the nav chrome). */
@Serializable
sealed interface TopLevelScreenRoute : ScreenRoute

// ── Top-level places, in nav-chrome order ──────────────────────────────────────

@Serializable
@SerialName("Bench")
data object BenchScreenRoute : TopLevelScreenRoute

@Serializable
@SerialName("Docket")
data object DocketScreenRoute : TopLevelScreenRoute

@Serializable
@SerialName("Ledger")
data object LedgerScreenRoute : TopLevelScreenRoute

@Serializable
@SerialName("Lab")
data object LabScreenRoute : TopLevelScreenRoute

// ── Pushed routes ──────────────────────────────────────────────────────────────

/**
 * Trace Replay of a stored witness's minimal probe (pushed on Compact and Medium; an Inspector tab on Expanded). A
 * non-null [initialStep] opens with the playhead on that step (a Detective evidence link).
 */
@Serializable
@SerialName("Replay")
data class ReplayScreenRoute(val witnessId: String, val initialStep: Long? = null) : ScreenRoute

/** The Debrief of a concluded Bench session (a sheet on Compact Bench, an Inspector tab on Expanded). */
@Serializable
@SerialName("Debrief")
data class DebriefScreenRoute(val sessionId: String) : ScreenRoute

/** A stored proof capsule; an empty [capsuleId] opens the screen in Import mode (paste a token or open a `.cproof`). */
@Serializable
@SerialName("Capsule")
data class CapsuleScreenRoute(val capsuleId: String = "") : ScreenRoute

/** The Arbitrate ruling deck of a case (pushed on Compact and Medium; the Bench Inspector's Rulings tab on Expanded). */
@Serializable
@SerialName("Rulings")
data class RulingsScreenRoute(val caseId: String) : ScreenRoute

/**
 * Distill: a fresh suite for [caseId], or the stored suite [suiteId] (from the Ledger) with a Re-distill action.
 * Always pushed.
 */
@Serializable
@SerialName("Distill")
data class DistillScreenRoute(val caseId: String, val suiteId: String? = null) : ScreenRoute

/** The Wind Tunnel of a case (pushed on Compact and Medium; the Bench Inspector's Tunnel tab on Expanded). */
@Serializable
@SerialName("Tunnel")
data class TunnelScreenRoute(val caseId: String) : ScreenRoute

/** A Bout on [caseId] against the local prober [proberId] (always pushed). */
@Serializable
@SerialName("Bout")
data class BoutScreenRoute(val caseId: String, val proberId: String) : ScreenRoute

/** The revision ladder of a Lineage case; a pair opens the Bench focused on it (always pushed). */
@Serializable
@SerialName("Lineage")
data class LineageScreenRoute(val caseId: String) : ScreenRoute

/** Settings: AI provider and keys, Bench and engine preferences, Delete all data (pushed from the Lab). */
@Serializable
@SerialName("Settings")
data object SettingsScreenRoute : ScreenRoute

/**
 * One agent run (pushed from the Lab, Replay and the Debrief). A non-empty [runId] opens that stored or bundled run,
 * ready to inspect or Replay. An empty [runId] with a [caseId] starts an agent on that case at once (live, or a replay
 * of its newest stored run when no provider is set up): the Detective on [witnessId] when [agentKind] is `detective`,
 * else the Adversary.
 */
@Serializable
@SerialName("AgentRun")
data class AgentRunScreenRoute(
    val runId: String = "",
    val caseId: String? = null,
    val witnessId: String? = null,
    val agentKind: String? = null,
) : ScreenRoute

/** The Foundry: describe a function and let the Foundry agent write variants of it, then save them as a case (pushed from the Lab). */
@Serializable
@SerialName("Foundry")
data object FoundryScreenRoute : ScreenRoute

/** Telemetry: the opt-in, the raw event log, JSONL export and Delete all (pushed from the Lab and by Ctrl+E). */
@Serializable
@SerialName("Telemetry")
data object TelemetryScreenRoute : ScreenRoute

/** Import & Thesis Export (desktop): case datasets, multi-device telemetry and the six thesis CSVs (pushed from the Lab). */
@Serializable
@SerialName("ImportData")
data object ImportDataScreenRoute : ScreenRoute

// Add new routes below — generate_screen.sh inserts here.
