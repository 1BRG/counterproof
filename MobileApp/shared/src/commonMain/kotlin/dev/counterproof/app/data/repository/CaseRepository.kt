package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.CaseDao
import dev.counterproof.app.data.source.local.dao.LaneDao
import dev.counterproof.app.data.source.local.entity.CaseEntity
import dev.counterproof.app.data.source.local.entity.Columns
import dev.counterproof.app.data.source.local.entity.LaneEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Cases and their lanes. Writes go through [BackgroundExecutor] and return [Result]; reads observe Room directly. */
class CaseRepository(
    private val caseDao: CaseDao,
    private val laneDao: LaneDao,
    private val executor: BackgroundExecutor,
) {
    /** Every case in display order. */
    fun observeAll(): Flow<List<CaseSummary>> = caseDao.observeAll().map { rows -> rows.map { it.toModel() } }

    fun observeByKind(kind: ClaimKind): Flow<List<CaseSummary>> = caseDao.observeByKind(kind.name).map { rows -> rows.map { it.toModel() } }

    fun observeCase(id: String): Flow<CaseSummary?> = caseDao.observeById(id).map { it?.toModel() }

    fun observeLanes(caseId: String): Flow<List<LaneInfo>> = laneDao.observeByCase(caseId).map { rows -> rows.map { it.toModel() } }

    suspend fun getCase(id: String): Result<CaseSummary?> = executor.execute {
        Result.success(caseDao.getById(id)?.toModel())
    }

    suspend fun getAll(): Result<List<CaseSummary>> = executor.execute {
        Result.success(caseDao.getAll().map { it.toModel() })
    }

    suspend fun getLanes(caseId: String): Result<List<LaneInfo>> = executor.execute {
        Result.success(laneDao.getByCase(caseId).map { it.toModel() })
    }

    /**
     * Rebuilds the engine's [CaseSpec] from the stored manifest, contract and lane sources, ready for
     * `BenchEngine.compile`. Null when the case does not exist.
     */
    suspend fun loadSpec(caseId: String): Result<CaseSpec?> = executor.execute {
        val case = caseDao.getById(caseId) ?: return@execute Result.success(null)
        val manifest = CaseJson.decodeManifest(case.manifestJson)
        val lanes = laneDao.getByCase(caseId)
        check(lanes.size == manifest.lanes.size) {
            "Case $caseId has ${lanes.size} stored lanes but its manifest lists ${manifest.lanes.size}"
        }
        Result.success(CaseSpec(manifest, case.contractSource, lanes.map { it.sourceText }))
    }

    /**
     * Writes a compiled-and-accepted case and replaces its lanes. An existing row keeps its progress: `createdAt`,
     * `closedAt`, `bestEfficiency` and the Resilience triple.
     */
    suspend fun install(
        spec: CaseSpec,
        source: CaseSource,
        corpusVersion: Int,
        sortOrder: Int,
        createdAt: Long,
        laneOrigin: String = LaneInfo.ORIGIN_AUTHORED,
    ): Result<Unit> = executor.execute {
        val (case, lanes) = toRows(spec, source, corpusVersion, sortOrder, createdAt, laneOrigin)
        caseDao.installCase(case, lanes)
        Result.success(Unit)
    }

    suspend fun countBundled(version: Int): Result<Int> = executor.execute {
        Result.success(caseDao.countBundled(version))
    }

    /** Removes bundled cases of corpus versions older than [version]; returns how many were removed. */
    suspend fun deleteOldBundled(version: Int): Result<Int> = executor.execute {
        Result.success(caseDao.deleteOldBundled(version))
    }

    suspend fun updateResilience(id: String, resilience: RatingSnapshot): Result<Unit> = executor.execute {
        caseDao.updateResilience(id, resilience.rating, resilience.deviation, resilience.volatility)
        Result.success(Unit)
    }

    /** Marks the case closed; `bestEfficiency` keeps the larger of the stored value and [efficiency]. */
    suspend fun markClosed(id: String, at: Long, efficiency: Int?): Result<Unit> = executor.execute {
        caseDao.markClosed(id, at, efficiency)
        Result.success(Unit)
    }

    suspend fun setLaneStatus(laneId: String, status: LaneStatus, rulingId: String? = null): Result<Unit> = executor.execute {
        laneDao.setStatus(laneId, status.name, if (status == LaneStatus.STRUCK) rulingId else null)
        Result.success(Unit)
    }

    suspend fun resetLaneStatuses(caseId: String): Result<Unit> = executor.execute {
        laneDao.resetStatuses(caseId)
        Result.success(Unit)
    }

    internal companion object {
        /** Bundled cases ship calibrated (blueprint Section 4.5): their Resilience starts at deviation 80, not 350. */
        const val BUNDLED_RESILIENCE_DEVIATION: Double = 80.0

        /** The Resilience deviation a newly installed case starts with; an existing row keeps its own triple. */
        fun initialResilienceDeviation(source: CaseSource): Double = if (source == CaseSource.BUNDLED) BUNDLED_RESILIENCE_DEVIATION else RatingSnapshot.DEFAULT_DEVIATION

        fun toRows(
            spec: CaseSpec,
            source: CaseSource,
            corpusVersion: Int,
            sortOrder: Int,
            createdAt: Long,
            laneOrigin: String,
        ): Pair<CaseEntity, List<LaneEntity>> {
            val manifest = spec.manifest
            require(spec.laneSources.size == manifest.lanes.size) {
                "Case ${manifest.id}: ${spec.laneSources.size} lane sources for ${manifest.lanes.size} manifest lanes"
            }
            val case = CaseEntity(
                id = manifest.id,
                title = manifest.title,
                claimKind = manifest.claim.name,
                family = manifest.family,
                tagsJson = Columns.encodeStrings(manifest.tags),
                source = source.name,
                manifestJson = CaseJson.encodeManifest(manifest),
                contractSource = spec.contractSource,
                resilience = manifest.resilience,
                resilienceDeviation = initialResilienceDeviation(source),
                resilienceVolatility = RatingSnapshot.DEFAULT_VOLATILITY,
                parProbes = manifest.parProbes,
                sortOrder = sortOrder,
                corpusVersion = corpusVersion,
                createdAt = createdAt,
            )
            val lanes = manifest.lanes.mapIndexed { ordinal, lane ->
                LaneEntity(
                    id = LaneInfo.idOf(manifest.id, ordinal),
                    caseId = manifest.id,
                    ordinal = ordinal,
                    label = lane.label,
                    role = lane.role.name,
                    sealed = lane.sealed,
                    sourceText = spec.laneSources[ordinal],
                    origin = laneOrigin,
                    status = LaneStatus.ACTIVE.name,
                    truthCorrect = lane.truthCorrect,
                )
            }
            return case to lanes
        }
    }
}
