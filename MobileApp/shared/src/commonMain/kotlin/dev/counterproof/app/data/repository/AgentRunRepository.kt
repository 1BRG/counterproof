package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.AgentRunDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.AgentRun
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Stored agent runs: the user's own and the bundled recordings. */
class AgentRunRepository(
    private val agentRunDao: AgentRunDao,
    private val executor: BackgroundExecutor,
) {
    /** Inserts or replaces the run. */
    suspend fun save(run: AgentRun): Result<Unit> = executor.execute {
        agentRunDao.upsert(run.toEntity())
        Result.success(Unit)
    }

    suspend fun get(id: String): Result<AgentRun?> = executor.execute {
        Result.success(agentRunDao.getById(id)?.toModel())
    }

    /** Newest first. */
    fun observeAll(): Flow<List<AgentRun>> = agentRunDao.observeAll().map { rows -> rows.map { it.toModel() } }

    /** Newest first. */
    fun observeByCase(caseId: String): Flow<List<AgentRun>> = agentRunDao.observeByCase(caseId).map { rows -> rows.map { it.toModel() } }

    suspend fun countBundled(): Result<Int> = executor.execute {
        Result.success(agentRunDao.countBundled())
    }
}
