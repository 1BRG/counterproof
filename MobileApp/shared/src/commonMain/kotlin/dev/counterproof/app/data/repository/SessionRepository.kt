@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.ProbeAttemptDao
import dev.counterproof.app.data.source.local.dao.SessionDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.FamilyStat
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Sessions and their probe attempts. */
class SessionRepository(
    private val sessionDao: SessionDao,
    private val probeAttemptDao: ProbeAttemptDao,
    private val executor: BackgroundExecutor,
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
) {
    /** Opens a new session on [caseId] and returns it. */
    suspend fun start(
        caseId: String,
        actorKind: ActorKind,
        actorId: String,
        seed: Long,
        platform: String,
    ): Result<BenchSession> = executor.execute {
        val session = BenchSession(
            id = newId(),
            caseId = caseId,
            actorKind = actorKind,
            actorId = actorId,
            seed = seed,
            platform = platform,
            startedAt = clock(),
        )
        sessionDao.upsert(session.toEntity())
        Result.success(session)
    }

    suspend fun get(id: String): Result<BenchSession?> = executor.execute {
        Result.success(sessionDao.getById(id)?.toModel())
    }

    fun observe(id: String): Flow<BenchSession?> = sessionDao.observeById(id).map { it?.toModel() }

    suspend fun finish(
        id: String,
        outcome: SessionOutcome,
        score: Double? = null,
        efficiency: Int? = null,
        ratingBefore: Double? = null,
        ratingAfter: Double? = null,
        endedAt: Long = clock(),
    ): Result<Unit> = executor.execute {
        sessionDao.finish(id, endedAt, outcome.name, score, efficiency, ratingBefore, ratingAfter)
        Result.success(Unit)
    }

    /** Adds the increments to the session's probe and reveal counters. */
    suspend fun bumpCounts(id: String, total: Int = 0, valid: Int = 0, reveals: Int = 0): Result<Unit> = executor.execute {
        sessionDao.bumpCounts(id, total, valid, reveals)
        Result.success(Unit)
    }

    fun observeRecent(limit: Int): Flow<List<BenchSession>> = sessionDao.observeRecent(limit).map { rows -> rows.map { it.toModel() } }

    fun observeByCase(caseId: String): Flow<List<BenchSession>> = sessionDao.observeByCase(caseId).map { rows -> rows.map { it.toModel() } }

    /** The Ledger's family grid for [actorId]. */
    fun observeFamilyStats(actorId: String = BenchSession.ACTOR_ME): Flow<List<FamilyStat>> = sessionDao.observeFamilyStats(actorId).map { rows -> rows.map { it.toModel() } }

    /**
     * Stores a committed probe and bumps the session's counters (one probe, plus one valid probe when it was valid).
     * Use [attemptId] for the attempt's id so it is stable across retries.
     */
    suspend fun recordAttempt(attempt: ProbeAttempt): Result<Unit> = executor.execute {
        val isNew = probeAttemptDao.getById(attempt.id) == null
        probeAttemptDao.upsert(attempt.toEntity())
        if (isNew) sessionDao.bumpCounts(attempt.sessionId, total = 1, valid = if (attempt.valid) 1 else 0, reveals = 0)
        Result.success(Unit)
    }

    suspend fun attempts(sessionId: String): Result<List<ProbeAttempt>> = executor.execute {
        Result.success(probeAttemptDao.getBySession(sessionId).map { it.toModel() })
    }

    fun observeAttempts(sessionId: String): Flow<List<ProbeAttempt>> = probeAttemptDao.observeBySession(sessionId).map { rows -> rows.map { it.toModel() } }

    suspend fun setGrade(attemptId: String, grade: String?): Result<Unit> = executor.execute {
        probeAttemptDao.setGrade(attemptId, grade)
        Result.success(Unit)
    }

    companion object {
        /** The id of the [ordinal]-th attempt of [sessionId]: `"<sessionId>#<ordinal>"`. */
        fun attemptId(sessionId: String, ordinal: Int): String = "$sessionId#$ordinal"
    }
}
