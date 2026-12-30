package com.offlineplayer.core.database

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): OfflinePlayerDatabase =
        Room.databaseBuilder(
            context,
            OfflinePlayerDatabase::class.java,
            "offlineplayer.db",
        ).addMigrations(
            OfflinePlayerDatabase.MIGRATION_1_2,
            OfflinePlayerDatabase.MIGRATION_2_3,
        )
            .build()

    @Provides
    fun provideServerDao(db: OfflinePlayerDatabase): ServerDao = db.serverDao()

    @Provides
    fun provideDownloadDao(db: OfflinePlayerDatabase): DownloadDao = db.downloadDao()

    @Provides
    fun provideSyncPolicyDao(db: OfflinePlayerDatabase): SyncPolicyDao = db.syncPolicyDao()

    @Provides
    fun provideLocalMediaDao(db: OfflinePlayerDatabase): LocalMediaDao = db.localMediaDao()

    @Provides
    fun providePlaybackDao(db: OfflinePlayerDatabase): PlaybackDao = db.playbackDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CredentialBindModule {
    @Binds
    @Singleton
    abstract fun bindCredentialStore(impl: EncryptedCredentialStore): CredentialStore
}
