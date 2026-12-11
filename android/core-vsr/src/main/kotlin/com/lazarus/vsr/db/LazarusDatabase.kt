package com.lazarus.vsr.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        UserProfileEntity::class,
        UserExemplarEntity::class,
        ConfirmationLogEntity::class,
        NgramCountEntity::class,
    ],
    version = 1,
    exportSchema = false
)
abstract class LazarusDatabase : RoomDatabase() {
    abstract fun lazarusDao(): LazarusDao

    companion object {
        fun build(context: Context): LazarusDatabase = Room.databaseBuilder(
            context.applicationContext,
            LazarusDatabase::class.java,
            "lazarus.db"
        ).build()
    }
}
