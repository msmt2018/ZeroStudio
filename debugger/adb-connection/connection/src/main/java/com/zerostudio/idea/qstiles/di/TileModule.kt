package com.zerostudio.idea.qstiles.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.qstiles.data.executor.RootExecutor
import com.zerostudio.idea.qstiles.data.executor.ShizukuExecutor
import com.zerostudio.idea.qstiles.data.provider.TileNotificationHelper
import com.zerostudio.idea.qstiles.data.repository.TileLogRepositoryImpl
import com.zerostudio.idea.qstiles.data.repository.TileRepositoryImpl
import com.zerostudio.idea.qstiles.domain.executor.CommandExecutor
import com.zerostudio.idea.qstiles.domain.executor.TileExecutionManager
import com.zerostudio.idea.qstiles.domain.processor.TileCommandKeywordProcessor
import com.zerostudio.idea.qstiles.domain.processor.TileIconMatcher
import com.zerostudio.idea.qstiles.domain.repository.TileLogRepository
import com.zerostudio.idea.qstiles.domain.repository.TileRepository
import com.zerostudio.idea.qstiles.domain.usecase.CreateTileUseCase
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TileModule {

    @Provides
    @Singleton
    fun provideTileRepository(impl: TileRepositoryImpl): TileRepository = impl

    @Provides
    @Singleton
    fun provideTileLogRepository(impl: TileLogRepositoryImpl): TileLogRepository = impl

    @Provides
    fun provideIconMatcher(): TileIconMatcher {
        return TileIconMatcher(TileCommandKeywordProcessor())
    }

    @Provides
    fun provideCreateTileUseCase(
        repo: TileRepository,
        matcher: TileIconMatcher
    ) = CreateTileUseCase(repo, matcher)

    @Provides
    @Singleton
    @Named("shizuku")
    fun provideShizukuExecutor(impl: ShizukuExecutor): CommandExecutor = impl

    @Provides
    @Singleton
    @Named("root")
    fun provideRootExecutor(impl: RootExecutor): CommandExecutor = impl

    @Provides
    @Singleton
    fun provideTileNotificationHelper(
        @ApplicationContext context: Context
    ): TileNotificationHelper = TileNotificationHelper(context)

    @Provides
    @Singleton
    fun provideTileExecutionManager(
        @Named("shizuku") shizukuExecutor: CommandExecutor,
        @Named("root") rootExecutor: CommandExecutor,
        logRepository: TileLogRepository,
        notificationHelper: TileNotificationHelper
    ): TileExecutionManager = TileExecutionManager(
        shizukuExecutor = shizukuExecutor,
        rootExecutor = rootExecutor,
        logRepository = logRepository,
        notificationHelper = notificationHelper
    )
}