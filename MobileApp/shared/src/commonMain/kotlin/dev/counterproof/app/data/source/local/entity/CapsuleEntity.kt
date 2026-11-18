package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind

/** A sealed proof capsule; see [Capsule]. */
@Entity(tableName = "capsules", indices = [Index("caseId"), Index("token")])
data class CapsuleEntity(
    @PrimaryKey val id: String,
    val caseId: String?,
    val witnessId: String?,
    val title: String,
    val token: String,
    /** LOCAL, IMPORTED, BUNDLED */
    val origin: String,
    val originPlatform: String,
    /** Lane 0, for the seal glyph. */
    val hashHi: Long,
    val hashLo: Long,
    val verifiedHere: Boolean,
    val verifyDetail: String? = null,
    val createdAt: Long,
)

/** An unknown origin name (a row written by a newer build) reads as [CapsuleOriginKind.IMPORTED]. */
fun CapsuleEntity.toModel(): Capsule = Capsule(
    id = id,
    caseId = caseId,
    witnessId = witnessId,
    title = title,
    token = token,
    origin = Columns.enumOr(origin, CapsuleOriginKind.IMPORTED),
    originPlatform = originPlatform,
    hashHi = hashHi,
    hashLo = hashLo,
    verifiedHere = verifiedHere,
    verifyDetail = verifyDetail,
    createdAt = createdAt,
)

fun Capsule.toEntity(): CapsuleEntity = CapsuleEntity(
    id = id,
    caseId = caseId,
    witnessId = witnessId,
    title = title,
    token = token,
    origin = origin.name,
    originPlatform = originPlatform,
    hashHi = hashHi,
    hashLo = hashLo,
    verifiedHere = verifiedHere,
    verifyDetail = verifyDetail,
    createdAt = createdAt,
)
