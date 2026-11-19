package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.RulingDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.Ruling
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Arbitrate rulings, in decision order per case. */
class RulingRepository(
    private val rulingDao: RulingDao,
    private val executor: BackgroundExecutor,
) {
    /** Inserts or replaces the ruling. */
    suspend fun save(ruling: Ruling): Result<Unit> = executor.execute {
        rulingDao.upsert(ruling.toEntity())
        Result.success(Unit)
    }

    suspend fun get(id: String): Result<Ruling?> = executor.execute {
        Result.success(rulingDao.getById(id)?.toModel())
    }

    /** The case's rulings, oldest first. */
    suspend fun byCase(caseId: String): Result<List<Ruling>> = executor.execute {
        Result.success(rulingDao.getByCase(caseId).map { it.toModel() })
    }

    /** Oldest first. */
    fun observeByCase(caseId: String): Flow<List<Ruling>> = rulingDao.observeByCase(caseId).map { rows -> rows.map { it.toModel() } }

    /** Removes every ruling of the case, as when its arbitration is reset. */
    suspend fun deleteByCase(caseId: String): Result<Unit> = executor.execute {
        rulingDao.deleteByCase(caseId)
        Result.success(Unit)
    }
}
