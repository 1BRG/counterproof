package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.DistilledSuiteDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.DistilledSuite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Distilled regression suites, one or more per case. */
class SuiteRepository(
    private val distilledSuiteDao: DistilledSuiteDao,
    private val executor: BackgroundExecutor,
) {
    /** Inserts or replaces the suite. */
    suspend fun save(suite: DistilledSuite): Result<Unit> = executor.execute {
        distilledSuiteDao.upsert(suite.toEntity())
        Result.success(Unit)
    }

    suspend fun get(id: String): Result<DistilledSuite?> = executor.execute {
        Result.success(distilledSuiteDao.getById(id)?.toModel())
    }

    /** The case's most recent suite, or null. */
    suspend fun latestForCase(caseId: String): Result<DistilledSuite?> = executor.execute {
        Result.success(distilledSuiteDao.latestForCase(caseId)?.toModel())
    }

    /** Newest first. */
    fun observeAll(): Flow<List<DistilledSuite>> = distilledSuiteDao.observeAll().map { rows -> rows.map { it.toModel() } }
}
