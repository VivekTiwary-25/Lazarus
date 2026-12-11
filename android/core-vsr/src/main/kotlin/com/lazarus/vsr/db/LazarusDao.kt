package com.lazarus.vsr.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface LazarusDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("SELECT * FROM user_profiles WHERE userId = :userId LIMIT 1")
    suspend fun getProfile(userId: String): UserProfileEntity?

    @Insert
    suspend fun insertExemplar(exemplar: UserExemplarEntity): Long

    @Query("SELECT * FROM user_exemplars WHERE userId = :userId ORDER BY createdAtMs ASC, id ASC")
    suspend fun getExemplarsForUser(userId: String): List<UserExemplarEntity>

    @Query("DELETE FROM user_exemplars WHERE id = :id")
    suspend fun deleteExemplarById(id: Long)

    @Query("DELETE FROM user_exemplars WHERE userId = :userId AND wordId = :wordId AND isSeed = 1")
    suspend fun deleteSeedExemplarsForWord(userId: String, wordId: String)

    @Query("DELETE FROM user_exemplars WHERE userId = :userId AND isSeed = 1")
    suspend fun deleteAllSeedExemplarsForUser(userId: String)

    @Query("DELETE FROM user_exemplars WHERE userId = :userId")
    suspend fun deleteAllExemplarsForUser(userId: String)

    @Insert
    suspend fun insertConfirmation(log: ConfirmationLogEntity): Long

    @Query("SELECT * FROM confirmation_log WHERE userId = :userId ORDER BY txId DESC LIMIT 1")
    suspend fun getLatestConfirmation(userId: String): ConfirmationLogEntity?

    @Query("DELETE FROM confirmation_log WHERE txId = :txId")
    suspend fun deleteConfirmationById(txId: Long)

    @Query("SELECT * FROM confirmation_log WHERE userId = :userId ORDER BY txId ASC")
    suspend fun getAllConfirmations(userId: String): List<ConfirmationLogEntity>

    @Query("SELECT COUNT(*) FROM confirmation_log WHERE userId = :userId")
    suspend fun countConfirmations(userId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNgramCounts(counts: List<NgramCountEntity>)

    @Query("SELECT * FROM ngram_counts WHERE userId = :userId")
    suspend fun getNgramCounts(userId: String): List<NgramCountEntity>

    @Query("DELETE FROM ngram_counts WHERE userId = :userId AND count <= 0")
    suspend fun pruneZeroNgrams(userId: String)
}
