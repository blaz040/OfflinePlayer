package com.offlineplayer.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ServerEntity::class,
        DownloadTaskEntity::class,
        SyncPolicyEntity::class,
        LocalMediaEntity::class,
        PlaybackProgressEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class OfflinePlayerDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun downloadDao(): DownloadDao
    abstract fun syncPolicyDao(): SyncPolicyDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun playbackDao(): PlaybackDao
}
