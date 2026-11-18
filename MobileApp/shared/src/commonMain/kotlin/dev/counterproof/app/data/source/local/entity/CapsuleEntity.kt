package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** A sealed proof capsule. Its domain model and mappers arrive with `CapsuleRepository` (Epic 7). */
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
