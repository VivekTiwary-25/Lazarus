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

    @Query("SELECT COUNT(*) FROM confirmation_log WHERE userId = :userId")
    suspend fun countConfirmations(userId: String): Int
}
