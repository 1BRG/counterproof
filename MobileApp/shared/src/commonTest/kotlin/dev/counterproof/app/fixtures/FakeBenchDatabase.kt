package dev.counterproof.app.fixtures

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.RulingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.SuiteRepository
import dev.counterproof.app.data.repository.TunnelRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.source.local.dao.CapsuleDao
import dev.counterproof.app.data.source.local.dao.CaseDao
import dev.counterproof.app.data.source.local.dao.DistilledSuiteDao
import dev.counterproof.app.data.source.local.dao.LaneDao
import dev.counterproof.app.data.source.local.dao.ProbeAttemptDao
import dev.counterproof.app.data.source.local.dao.RatingHistoryDao
import dev.counterproof.app.data.source.local.dao.RulingDao
import dev.counterproof.app.data.source.local.dao.SessionDao
import dev.counterproof.app.data.source.local.dao.TunnelRunDao
import dev.counterproof.app.data.source.local.dao.WitnessDao
import dev.counterproof.app.data.source.local.entity.CapsuleEntity
import dev.counterproof.app.data.source.local.entity.CaseEntity
import dev.counterproof.app.data.source.local.entity.DistilledSuiteEntity
import dev.counterproof.app.data.source.local.entity.FamilyStatRow
import dev.counterproof.app.data.source.local.entity.LaneEntity
import dev.counterproof.app.data.source.local.entity.ProbeAttemptEntity
import dev.counterproof.app.data.source.local.entity.RatingHistoryEntity
import dev.counterproof.app.data.source.local.entity.RulingEntity
import dev.counterproof.app.data.source.local.entity.SessionEntity
import dev.counterproof.app.data.source.local.entity.TunnelRunEntity
import dev.counterproof.app.data.source.local.entity.WitnessEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlin.coroutines.CoroutineContext

/**
 * In-memory stand-ins for the five Bench DAOs and the rating, capsule, suite, ruling and tunnel-run DAOs, so commonTest (JVM and Android host) can drive the real repositories
 * without Room. Queries mirror the SQL orderings of the real DAOs.
 */
class FakeBenchDatabase {
    val cases = MutableStateFlow<Map<String, CaseEntity>>(emptyMap())
    val lanes = MutableStateFlow<Map<String, LaneEntity>>(emptyMap())
    val sessions = MutableStateFlow<Map<String, SessionEntity>>(emptyMap())
    val attempts = MutableStateFlow<Map<String, ProbeAttemptEntity>>(emptyMap())
    val witnesses = MutableStateFlow<Map<String, WitnessEntity>>(emptyMap())
    val ratingRows = MutableStateFlow<List<RatingHistoryEntity>>(emptyList())
    val capsules = MutableStateFlow<Map<String, CapsuleEntity>>(emptyMap())
    val suites = MutableStateFlow<Map<String, DistilledSuiteEntity>>(emptyMap())
    val rulings = MutableStateFlow<Map<String, RulingEntity>>(emptyMap())
    val tunnelRuns = MutableStateFlow<Map<String, TunnelRunEntity>>(emptyMap())

    val caseDao: CaseDao = object : CaseDao {
        override suspend fun upsert(entity: CaseEntity) = cases.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = cases.value[id]
        override fun observeById(id: String): Flow<CaseEntity?> = cases.map { it[id] }
        override fun observeAll(): Flow<List<CaseEntity>> = cases.map { sortedCases(it.values) }
        override suspend fun getAll() = sortedCases(cases.value.values)
        override fun observeByKind(kind: String): Flow<List<CaseEntity>> = cases.map { m -> sortedCases(m.values.filter { it.claimKind == kind }) }
        override suspend fun updateResilience(id: String, rating: Double, deviation: Double, volatility: Double) = cases.update { m ->
            m[id]?.let { m + (id to it.copy(resilience = rating, resilienceDeviation = deviation, resilienceVolatility = volatility)) } ?: m
        }
        override suspend fun markClosed(id: String, at: Long, efficiency: Int?) = cases.update { m ->
            val c = m[id] ?: return@update m
            val best = when {
                efficiency == null -> c.bestEfficiency
                c.bestEfficiency == null || c.bestEfficiency < efficiency -> efficiency
                else -> c.bestEfficiency
            }
            m + (id to c.copy(closedAt = c.closedAt ?: at, bestEfficiency = best))
        }
        override suspend fun countBundled(version: Int) = cases.value.values.count { it.source == "BUNDLED" && it.corpusVersion == version }
        override suspend fun deleteLanesOfOldBundled(version: Int) {
            val old = cases.value.values.filter { it.source == "BUNDLED" && it.corpusVersion < version }.map { it.id }.toSet()
            lanes.update { m -> m.filterValues { it.caseId !in old } }
        }
        override suspend fun deleteOldBundledCases(version: Int): Int {
            val old = cases.value.values.filter { it.source == "BUNDLED" && it.corpusVersion < version }.map { it.id }.toSet()
            cases.update { m -> m - old }
            return old.size
        }
        override suspend fun deleteLanesOf(caseId: String) = lanes.update { m -> m.filterValues { it.caseId != caseId } }
        override suspend fun upsertLanes(lanes: List<LaneEntity>) = this@FakeBenchDatabase.lanes.update { m -> m + lanes.associateBy { it.id } }
        override suspend fun deleteById(id: String) = cases.update { it - id }
    }

    val laneDao: LaneDao = object : LaneDao {
        override suspend fun upsert(entity: LaneEntity) = lanes.update { it + (entity.id to entity) }
        override suspend fun upsertAll(entities: List<LaneEntity>) = lanes.update { m -> m + entities.associateBy { it.id } }
        override suspend fun getById(id: String) = lanes.value[id]
        override suspend fun getByCase(caseId: String) = lanes.value.values.filter { it.caseId == caseId }.sortedBy { it.ordinal }
        override fun observeByCase(caseId: String): Flow<List<LaneEntity>> = lanes.map { m -> m.values.filter { it.caseId == caseId }.sortedBy { it.ordinal } }
        override suspend fun setStatus(id: String, status: String, rulingId: String?) = lanes.update { m ->
            m[id]?.let { m + (id to it.copy(status = status, struckByRulingId = rulingId)) } ?: m
        }
        override suspend fun resetStatuses(caseId: String) = lanes.update { m ->
            m.mapValues { (_, l) -> if (l.caseId == caseId) l.copy(status = "ACTIVE", struckByRulingId = null) else l }
        }
    }

    val sessionDao: SessionDao = object : SessionDao {
        override suspend fun upsert(entity: SessionEntity) = sessions.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = sessions.value[id]
        override fun observeById(id: String): Flow<SessionEntity?> = sessions.map { it[id] }
        override suspend fun finish(id: String, endedAt: Long, outcome: String, score: Double?, efficiency: Int?, ratingBefore: Double?, ratingAfter: Double?) = sessions.update { m ->
            m[id]?.let { m + (id to it.copy(endedAt = endedAt, outcome = outcome, score = score, efficiency = efficiency, ratingBefore = ratingBefore, ratingAfter = ratingAfter)) } ?: m
        }
        override suspend fun bumpCounts(id: String, total: Int, valid: Int, reveals: Int) = sessions.update { m ->
            m[id]?.let { m + (id to it.copy(probesTotal = it.probesTotal + total, probesValid = it.probesValid + valid, revealsUsed = it.revealsUsed + reveals)) } ?: m
        }
        override fun observeRecent(limit: Int): Flow<List<SessionEntity>> = sessions.map { m -> m.values.sortedWith(compareByDescending<SessionEntity> { it.startedAt }.thenBy { it.id }).take(limit) }
        override fun observeByCase(caseId: String): Flow<List<SessionEntity>> = sessions.map { m -> m.values.filter { it.caseId == caseId }.sortedByDescending { it.startedAt } }

        // Mirrors the SQL: finished sessions of the actor joined to their case, grouped by family; AVG skips nulls.
        override fun observeFamilyStats(actorId: String): Flow<List<FamilyStatRow>> = combine(sessions, cases) { s, c ->
            s.values
                .filter { it.actorId == actorId && it.endedAt != null }
                .mapNotNull { session -> c[session.caseId]?.let { it.family to session } }
                .groupBy({ it.first }, { it.second })
                .entries
                .sortedBy { it.key }
                .map { (family, rows) ->
                    val efficiencies = rows.mapNotNull { it.efficiency }
                    FamilyStatRow(
                        family = family,
                        played = rows.size,
                        won = rows.count { it.outcome == "WITNESS" },
                        meanEfficiency = if (efficiencies.isEmpty()) null else efficiencies.average(),
                    )
                }
        }
    }

    val probeAttemptDao: ProbeAttemptDao = object : ProbeAttemptDao {
        override suspend fun upsert(entity: ProbeAttemptEntity) = attempts.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = attempts.value[id]
        override suspend fun getBySession(sessionId: String) = attempts.value.values.filter { it.sessionId == sessionId }.sortedBy { it.ordinal }
        override fun observeBySession(sessionId: String): Flow<List<ProbeAttemptEntity>> = attempts.map { m -> m.values.filter { it.sessionId == sessionId }.sortedBy { it.ordinal } }
        override suspend fun setGrade(id: String, grade: String?) = attempts.update { m -> m[id]?.let { m + (id to it.copy(grade = grade)) } ?: m }
    }

    val witnessDao: WitnessDao = object : WitnessDao {
        override suspend fun upsert(entity: WitnessEntity) = witnesses.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = witnesses.value[id]
        override fun observeByCase(caseId: String): Flow<List<WitnessEntity>> = witnesses.map { m -> m.values.filter { it.caseId == caseId }.sortedByDescending { it.createdAt } }
        override suspend fun getBySession(sessionId: String) = witnesses.value.values.filter { it.sessionId == sessionId }.sortedByDescending { it.createdAt }
        override suspend fun minimalForCase(caseId: String) = witnesses.value.values.filter { it.caseId == caseId && it.isMinimal }.maxByOrNull { it.createdAt }
    }

    val ratingHistoryDao: RatingHistoryDao = object : RatingHistoryDao {
        override suspend fun insert(row: RatingHistoryEntity): Long {
            var seq = 0L
            ratingRows.update { rows ->
                seq = (rows.maxOfOrNull { it.seq } ?: 0L) + 1
                rows + row.copy(seq = seq)
            }
            return seq
        }
        override fun observe(actorId: String): Flow<List<RatingHistoryEntity>> = ratingRows.map { rows -> rows.filter { it.actorId == actorId }.sortedBy { it.seq } }
        override suspend fun latest(actorId: String) = ratingRows.value.filter { it.actorId == actorId }.maxByOrNull { it.seq }
    }

    val capsuleDao: CapsuleDao = object : CapsuleDao {
        override suspend fun upsert(entity: CapsuleEntity) = capsules.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = capsules.value[id]
        override fun observeAll(): Flow<List<CapsuleEntity>> = capsules.map { m -> m.values.sortedWith(compareByDescending<CapsuleEntity> { it.createdAt }.thenBy { it.id }) }
        override suspend fun findByToken(token: String) = capsules.value.values.firstOrNull { it.token == token }
    }

    val distilledSuiteDao: DistilledSuiteDao = object : DistilledSuiteDao {
        override suspend fun upsert(entity: DistilledSuiteEntity) = suites.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = suites.value[id]
        override suspend fun latestForCase(caseId: String) = suites.value.values.filter { it.caseId == caseId }.sortedWith(compareByDescending<DistilledSuiteEntity> { it.createdAt }.thenBy { it.id }).firstOrNull()
        override fun observeAll(): Flow<List<DistilledSuiteEntity>> = suites.map { m -> m.values.sortedWith(compareByDescending<DistilledSuiteEntity> { it.createdAt }.thenBy { it.id }) }
    }

    val rulingDao: RulingDao = object : RulingDao {
        override suspend fun upsert(entity: RulingEntity) = rulings.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = rulings.value[id]
        override suspend fun getByCase(caseId: String) = byCase(rulings.value, caseId)
        override fun observeByCase(caseId: String): Flow<List<RulingEntity>> = rulings.map { byCase(it, caseId) }
        override suspend fun deleteByCase(caseId: String) = rulings.update { m -> m.filterValues { it.caseId != caseId } }

        private fun byCase(m: Map<String, RulingEntity>, caseId: String) = m.values.filter { it.caseId == caseId }.sortedWith(compareBy<RulingEntity> { it.decidedAt }.thenBy { it.id })
    }

    val tunnelRunDao: TunnelRunDao = object : TunnelRunDao {
        override suspend fun upsert(entity: TunnelRunEntity) = tunnelRuns.update { it + (entity.id to entity) }
        override suspend fun getById(id: String) = tunnelRuns.value[id]
        override fun observeByCase(caseId: String): Flow<List<TunnelRunEntity>> = tunnelRuns.map { m -> m.values.filter { it.caseId == caseId }.sortedWith(compareByDescending<TunnelRunEntity> { it.createdAt }.thenBy { it.id }) }
    }

    fun ratingRepository(context: CoroutineContext, settings: SettingsRepository) = RatingRepository(settings, ratingHistoryDao, BackgroundExecutor(context))

    fun capsuleRepository(context: CoroutineContext) = CapsuleRepository(capsuleDao, BackgroundExecutor(context))

    fun suiteRepository(context: CoroutineContext) = SuiteRepository(distilledSuiteDao, BackgroundExecutor(context))

    fun rulingRepository(context: CoroutineContext) = RulingRepository(rulingDao, BackgroundExecutor(context))

    fun tunnelRepository(context: CoroutineContext) = TunnelRepository(tunnelRunDao, BackgroundExecutor(context))

    fun caseRepository(context: CoroutineContext) = CaseRepository(caseDao, laneDao, BackgroundExecutor(context))

    fun sessionRepository(context: CoroutineContext, clock: () -> Long, newId: () -> String) = SessionRepository(sessionDao, probeAttemptDao, BackgroundExecutor(context), clock, newId)

    fun witnessRepository(context: CoroutineContext) = WitnessRepository(witnessDao, BackgroundExecutor(context))

    private fun sortedCases(values: Collection<CaseEntity>) = values.sortedWith(compareBy<CaseEntity> { it.sortOrder }.thenBy { it.id })
}
