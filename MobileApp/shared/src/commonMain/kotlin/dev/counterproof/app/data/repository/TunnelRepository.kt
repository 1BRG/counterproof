package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.TunnelRunDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.TunnelRun
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Stored Wind Tunnel sweeps, several per case (one per lane, family and seed run). */
class TunnelRepository(
    private val tunnelRunDao: TunnelRunDao,
    private val executor: BackgroundExecutor,
) {
    /** Inserts or replaces the run. */
    suspend fun save(run: TunnelRun): Result<Unit> = executor.execute {
        tunnelRunDao.upsert(run.toEntity())
        Result.success(Unit)
    }

    suspend fun get(id: String): Result<TunnelRun?> = executor.execute {
        Result.success(tunnelRunDao.getById(id)?.toModel())
    }

    /** Newest first (ties by id). */
    fun observeByCase(caseId: String): Flow<List<TunnelRun>> = tunnelRunDao.observeByCase(caseId).map { rows -> rows.map { it.toModel() } }
}
