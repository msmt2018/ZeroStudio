package com.zerostudio.idea.core.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.commandexamples.data.local.repository.CommandRepositoryImpl
import com.zerostudio.idea.commandexamples.domain.repository.CommandRepository
import com.zerostudio.idea.crashreporter.data.repository.CrashRepositoryImpl
import com.zerostudio.idea.crashreporter.domain.repository.CrashRepository
import com.zerostudio.idea.settings.data.repository.BackupAndRestoreRepositoryImpl
import com.zerostudio.idea.settings.data.repository.NoOpGoogleAuthRepositoryImpl
import com.zerostudio.idea.settings.data.repository.NoOpGoogleDriveRepositoryImpl
import com.zerostudio.idea.settings.domain.repository.BackupAndRestoreRepository
import com.zerostudio.idea.settings.domain.repository.GoogleAuthRepository
import com.zerostudio.idea.settings.domain.repository.GoogleDriveRepository
import com.zerostudio.idea.shell.common.data.repository.BookmarkRepositoryImpl
import com.zerostudio.idea.shell.common.data.repository.PackageRepositoryImpl
import com.zerostudio.idea.shell.common.domain.repository.BookmarkRepository
import com.zerostudio.idea.shell.common.domain.repository.PackageRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindCommandRepository(
        commandRepositoryImpl: CommandRepositoryImpl
    ): CommandRepository

    @Binds
    @Singleton
    abstract fun bindBookmarkRepository(
        bookmarkRepositoryImpl: BookmarkRepositoryImpl
    ): BookmarkRepository

    @Binds
    @Singleton
    abstract fun bindBackupAndRestoreRepository(
        backupAndRestoreRepositoryImpl: BackupAndRestoreRepositoryImpl
    ): BackupAndRestoreRepository

    @Binds
    @Singleton
    abstract fun bindGoogleAuthRepository(
        noOpGoogleAuthRepositoryImpl: NoOpGoogleAuthRepositoryImpl
    ): GoogleAuthRepository

    @Binds
    @Singleton
    abstract fun bindGoogleDriveRepository(
        noOpGoogleDriveRepositoryImpl: NoOpGoogleDriveRepositoryImpl
    ): GoogleDriveRepository

    @Binds
    @Singleton
    abstract fun bindCrashRepository(
        crashRepositoryImpl: CrashRepositoryImpl
    ): CrashRepository

    @Binds
    @Singleton
    abstract fun bindPackageRepository(
        packageRepositoryImpl: PackageRepositoryImpl
    ): PackageRepository
}
