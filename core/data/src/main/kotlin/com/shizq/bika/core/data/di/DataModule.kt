package com.shizq.bika.core.data.di

import com.shizq.bika.core.data.network.DataStoreDnsSettingsSource
import com.shizq.bika.core.data.network.DataStoreSessionTokenStore
import com.shizq.bika.core.data.repository.AppUpdateRepository
import com.shizq.bika.core.data.repository.AppUpdateRepositoryImpl
import com.shizq.bika.core.data.repository.AuthRepository
import com.shizq.bika.core.data.repository.ChapterRepository
import com.shizq.bika.core.data.repository.ChapterRepositoryImpl
import com.shizq.bika.core.data.repository.CoilImageCacheRepository
import com.shizq.bika.core.data.repository.ComicsRepository
import com.shizq.bika.core.data.repository.CommentsRepository
import com.shizq.bika.core.data.repository.CommentsRepositoryImpl
import com.shizq.bika.core.data.repository.DashboardRepository
import com.shizq.bika.core.data.repository.DashboardRepositoryImpl
import com.shizq.bika.core.data.repository.DataStoreUpdatePromptRepository
import com.shizq.bika.core.data.repository.DataStoreUserPreferencesRepository
import com.shizq.bika.core.data.repository.DefaultAuthRepository
import com.shizq.bika.core.data.repository.DefaultNetworkSettingsRepository
import com.shizq.bika.core.data.repository.ImageCacheRepository
import com.shizq.bika.core.data.repository.NetworkComicsRepository
import com.shizq.bika.core.data.repository.NetworkSettingsRepository
import com.shizq.bika.core.data.repository.ReadingHistoryRepository
import com.shizq.bika.core.data.repository.RoomReadingHistoryRepository
import com.shizq.bika.core.data.repository.UpdatePromptRepository
import com.shizq.bika.core.data.repository.UserPreferencesRepository
import com.shizq.bika.core.data.repository.UserRepository
import com.shizq.bika.core.data.repository.UserRepositoryImpl
import com.shizq.bika.core.network.DnsSettingsSource
import com.shizq.bika.core.network.SessionTokenStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import jakarta.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindUserRepository(impl: UserRepositoryImpl): UserRepository

    @Binds
    @Singleton
    abstract fun bindAppUpdateRepository(impl: AppUpdateRepositoryImpl): AppUpdateRepository

    @Binds
    @Singleton
    abstract fun bindChapterRepository(impl: ChapterRepositoryImpl): ChapterRepository

    @Binds
    @Singleton
    abstract fun bindDashboardRepository(impl: DashboardRepositoryImpl): DashboardRepository

    @Binds
    @Singleton
    abstract fun bindCommentsRepository(impl: CommentsRepositoryImpl): CommentsRepository

    @Binds
    @Singleton
    abstract fun bindComicsRepository(impl: NetworkComicsRepository): ComicsRepository

    @Binds
    @Singleton
    abstract fun bindReadingHistoryRepository(impl: RoomReadingHistoryRepository): ReadingHistoryRepository

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: DefaultAuthRepository): AuthRepository

    @Binds
    @Singleton
    abstract fun bindUserPreferencesRepository(
        impl: DataStoreUserPreferencesRepository,
    ): UserPreferencesRepository

    @Binds
    @Singleton
    abstract fun bindNetworkSettingsRepository(
        impl: DefaultNetworkSettingsRepository,
    ): NetworkSettingsRepository

    @Binds
    @Singleton
    abstract fun bindImageCacheRepository(impl: CoilImageCacheRepository): ImageCacheRepository

    @Binds
    @Singleton
    abstract fun bindUpdatePromptRepository(impl: DataStoreUpdatePromptRepository): UpdatePromptRepository

    // ── 网络层声明、由本层对接存储实现的接口 ──

    @Binds
    @Singleton
    abstract fun bindSessionTokenStore(impl: DataStoreSessionTokenStore): SessionTokenStore

    @Binds
    @Singleton
    abstract fun bindDnsSettingsSource(impl: DataStoreDnsSettingsSource): DnsSettingsSource
}
