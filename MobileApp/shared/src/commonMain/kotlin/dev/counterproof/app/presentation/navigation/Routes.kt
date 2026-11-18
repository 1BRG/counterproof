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

/** Trace Replay of a stored witness's minimal probe (pushed on Compact and Medium; an Inspector tab on Expanded). */
@Serializable
@SerialName("Replay")
data class ReplayScreenRoute(val witnessId: String) : ScreenRoute

/** The Debrief of a concluded Bench session (a sheet on Compact Bench, an Inspector tab on Expanded). */
@Serializable
@SerialName("Debrief")
data class DebriefScreenRoute(val sessionId: String) : ScreenRoute

/** A stored proof capsule; an empty [capsuleId] opens the screen in Import mode (paste a token or open a `.cproof`). */
@Serializable
@SerialName("Capsule")
data class CapsuleScreenRoute(val capsuleId: String = "") : ScreenRoute

// Add new routes below — generate_screen.sh inserts here.
