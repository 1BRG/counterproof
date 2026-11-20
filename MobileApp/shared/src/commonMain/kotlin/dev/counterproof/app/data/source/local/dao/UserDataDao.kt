package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction

/**
 * Settings' "Delete all data": removes everything the user made in one transaction while keeping the bundled corpus,
 * bundled capsules and bundled agent runs. Bundled cases lose their progress (closed, best efficiency) and every lane
 * is active again. No table is dropped; the schema is unchanged.
 */
@Dao
interface UserDataDao {
    /** Returns the number of user cases removed. */
    @Transaction
    suspend fun clearUserData(): Int {
        deleteProbeAttempts()
        deleteSessions()
        deleteWitnesses()
        deleteRulings()
        deleteRatingHistory()
        deleteDistilledSuites()
        deleteTunnelRuns()
        deleteUserCapsules()
        deleteUserAgentRuns()
        deleteTelemetryEvents()
        deleteLanesOfUserCases()
        val removed = deleteUserCases()
        resetBundledCaseProgress()
        resetLaneStatuses()
        return removed
    }

    @Query("DELETE FROM probe_attempts")
    suspend fun deleteProbeAttempts()

    @Query("DELETE FROM sessions")
    suspend fun deleteSessions()

    @Query("DELETE FROM witnesses")
    suspend fun deleteWitnesses()

    @Query("DELETE FROM rulings")
    suspend fun deleteRulings()

    @Query("DELETE FROM rating_history")
    suspend fun deleteRatingHistory()

    @Query("DELETE FROM distilled_suites")
    suspend fun deleteDistilledSuites()

    @Query("DELETE FROM tunnel_runs")
    suspend fun deleteTunnelRuns()

    @Query("DELETE FROM capsules WHERE origin != 'BUNDLED'")
    suspend fun deleteUserCapsules()

    @Query("DELETE FROM agent_runs WHERE bundled = 0")
    suspend fun deleteUserAgentRuns()

    @Query("DELETE FROM telemetry_events")
    suspend fun deleteTelemetryEvents()

    @Query("DELETE FROM lanes WHERE caseId IN (SELECT id FROM cases WHERE source != 'BUNDLED')")
    suspend fun deleteLanesOfUserCases()

    @Query("DELETE FROM cases WHERE source != 'BUNDLED'")
    suspend fun deleteUserCases(): Int

    @Query("UPDATE cases SET closedAt = NULL, bestEfficiency = NULL WHERE source = 'BUNDLED'")
    suspend fun resetBundledCaseProgress()

    @Query("UPDATE lanes SET status = 'ACTIVE', struckByRulingId = NULL")
    suspend fun resetLaneStatuses()
}
