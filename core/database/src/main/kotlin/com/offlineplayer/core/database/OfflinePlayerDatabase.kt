package com.offlineplayer.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ServerEntity::class,
        DownloadTaskEntity::class,
        SyncPolicyEntity::class,
        LocalMediaEntity::class,
        PlaybackProgressEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class OfflinePlayerDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun downloadDao(): DownloadDao
    abstract fun syncPolicyDao(): SyncPolicyDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun playbackDao(): PlaybackDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_policy ADD COLUMN downloadTreeUri TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_policy ADD COLUMN autoCheckUpdates INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE sync_policy ADD COLUMN autoDownloadUpdates INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
