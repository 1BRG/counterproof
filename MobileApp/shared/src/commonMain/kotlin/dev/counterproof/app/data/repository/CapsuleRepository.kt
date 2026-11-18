package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.CapsuleDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.Capsule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Stored proof capsules: sealed here, imported, or bundled. */
class CapsuleRepository(
    private val capsuleDao: CapsuleDao,
    private val executor: BackgroundExecutor,
) {
    /** Inserts or replaces the capsule. */
    suspend fun save(capsule: Capsule): Result<Unit> = executor.execute {
        capsuleDao.upsert(capsule.toEntity())
        Result.success(Unit)
    }

    suspend fun get(id: String): Result<Capsule?> = executor.execute {
        Result.success(capsuleDao.getById(id)?.toModel())
    }

    /** The stored capsule with exactly this token, so an import of the same capsule is not stored twice. */
    suspend fun findByToken(token: String): Result<Capsule?> = executor.execute {
        Result.success(capsuleDao.findByToken(token)?.toModel())
    }

    /** Records the result of verifying [id] on this device; a missing capsule is left alone. Returns the updated row. */
    suspend fun updateVerification(id: String, verifiedHere: Boolean, detail: String?): Result<Capsule?> = executor.execute {
        val row = capsuleDao.getById(id) ?: return@execute Result.success(null)
        val updated = row.copy(verifiedHere = verifiedHere, verifyDetail = detail)
        capsuleDao.upsert(updated)
        Result.success(updated.toModel())
    }

    /** Newest first. */
    fun observeAll(): Flow<List<Capsule>> = capsuleDao.observeAll().map { rows -> rows.map { it.toModel() } }
}
