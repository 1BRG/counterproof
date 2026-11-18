package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.engine.casefile.ClaimKind

@Entity(tableName = "cases", indices = [Index("claimKind"), Index("source", "corpusVersion")])
data class CaseEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** REFUTE, ARBITRATE, STRESS, LINEAGE */
    val claimKind: String,
    /** Fault family id, blueprint Section 5.3. */
    val family: String,
    val tagsJson: String,
    /** BUNDLED, IMPORTED, FOUNDRY, FORGED */
    val source: String,
    /** The `CaseManifest` as written by `CaseJson`: schema, targets, guards, budget, brushes, seals. */
    val manifestJson: String,
    val contractSource: String,
    val resilience: Double,
    val resilienceDeviation: Double,
    val resilienceVolatility: Double,
    val parProbes: Int,
    val sortOrder: Int,
    val corpusVersion: Int,
    val createdAt: Long,
    val closedAt: Long? = null,
    val bestEfficiency: Int? = null,
)

fun CaseEntity.toModel(): CaseSummary = CaseSummary(
    id = id,
    title = title,
    claim = Columns.enumOr(claimKind, ClaimKind.REFUTE),
    family = family,
    tags = Columns.decodeStrings(tagsJson),
    source = Columns.enumOr(source, CaseSource.IMPORTED),
    resilience = RatingSnapshot(resilience, resilienceDeviation, resilienceVolatility),
    parProbes = parProbes,
    sortOrder = sortOrder,
    corpusVersion = corpusVersion,
    createdAt = createdAt,
    closedAt = closedAt,
    bestEfficiency = bestEfficiency,
)

/** The summary does not carry the manifest or contract, so the caller supplies them. */
fun CaseSummary.toEntity(manifestJson: String, contractSource: String): CaseEntity = CaseEntity(
    id = id,
    title = title,
    claimKind = claim.name,
    family = family,
    tagsJson = Columns.encodeStrings(tags),
    source = source.name,
    manifestJson = manifestJson,
    contractSource = contractSource,
    resilience = resilience.rating,
    resilienceDeviation = resilience.deviation,
    resilienceVolatility = resilience.volatility,
    parProbes = parProbes,
    sortOrder = sortOrder,
    corpusVersion = corpusVersion,
    createdAt = createdAt,
    closedAt = closedAt,
    bestEfficiency = bestEfficiency,
)
