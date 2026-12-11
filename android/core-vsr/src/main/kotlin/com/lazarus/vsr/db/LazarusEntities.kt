package com.lazarus.vsr.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room SQLite schema matching Doc 05 §3 (Database v1).
 */
@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val calibrationJson: String,
    val preferredLocale: String,
    val createdAtMs: Long
)

@Entity(
    tableName = "user_exemplars",
    indices = [Index(value = ["userId"]), Index(value = ["wordId"])]
)
data class UserExemplarEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val userId: String,
    val wordId: String,
    val isSeed: Boolean,
    val embedding768: ByteArray?,
    val articulatory30x128: ByteArray,
    val createdAtMs: Long
)

@Entity(tableName = "confirmation_log")
data class ConfirmationLogEntity(
    @PrimaryKey(autoGenerate = true) val txId: Long = 0L,
    val userId: String,
    val exemplarId: Long,
    val wordId: String,
    val prevWord1: String?,
    val prevWord2: String?,
    val wasTop1: Boolean,
    val createdAtMs: Long
)

@Entity(
    tableName = "ngram_counts",
    primaryKeys = ["userId", "contextKey", "nextWordId"]
)
data class NgramCountEntity(
    val userId: String,
    val contextKey: String,
    val nextWordId: String,
    val count: Int
)
