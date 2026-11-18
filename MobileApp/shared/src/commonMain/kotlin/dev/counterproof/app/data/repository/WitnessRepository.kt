package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.WitnessDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.Witness
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Witnesses found on the Bench, by probers and by agents. */
class WitnessRepository(
    private val witnessDao: WitnessDao,
    private val executor: BackgroundExecutor,
) {
    /** Inserts or replaces the witness (a reduction re-saves it with the minimal probe). */
    suspend fun save(witness: Witness): Result<Unit> = executor.execute {
        witnessDao.upsert(witness.toEntity())
        Result.success(Unit)
    }

    suspend fun get(id: String): Result<Witness?> = executor.execute {
        Result.success(witnessDao.getById(id)?.toModel())
    }

    suspend fun bySession(sessionId: String): Result<List<Witness>> = executor.execute {
        Result.success(witnessDao.getBySession(sessionId).map { it.toModel() })
    }

    /** The most recent minimal witness of a case, or null. */
    suspend fun minimalForCase(caseId: String): Result<Witness?> = executor.execute {
        Result.success(witnessDao.minimalForCase(caseId)?.toModel())
    }

    /** Newest first. */
    fun observeByCase(caseId: String): Flow<List<Witness>> = witnessDao.observeByCase(caseId).map { rows -> rows.map { it.toModel() } }
}
