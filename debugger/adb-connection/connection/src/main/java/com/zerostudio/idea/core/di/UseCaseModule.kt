package com.zerostudio.idea.core.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.core.domain.repository.DownloadRepository
import com.zerostudio.idea.core.domain.usecase.DownloadApkUseCase
import com.zerostudio.idea.settings.domain.usecase.GetAllChangelogsUseCase
import com.zerostudio.idea.shell.common.domain.usecase.ExtractLastCommandOutputUseCase
import com.zerostudio.idea.shell.common.domain.usecase.GetSaveOutputFileNameUseCase
import com.zerostudio.idea.shell.local_adb_shell.data.shell.ShellCommandExecutor
import com.zerostudio.idea.shell.local_adb_shell.data.shizuku.ShizukuPermissionHandler

@Module
@InstallIn(SingletonComponent::class)
object UseCaseModule {

    @Provides
    fun provideGetChangelogsUseCase(@ApplicationContext context: Context): GetAllChangelogsUseCase =
        GetAllChangelogsUseCase(context)

    @Provides
    fun provideDownloadApkUseCase(repo: DownloadRepository): DownloadApkUseCase =
        DownloadApkUseCase(repo)

    @Provides
    fun provideShellCommandExecutor(): ShellCommandExecutor = ShellCommandExecutor()

    @Provides
    fun provideShizukuPermissionHandler(): ShizukuPermissionHandler = ShizukuPermissionHandler()

    @Provides
    fun provideExtractLastCommandOutputUseCase(): ExtractLastCommandOutputUseCase =
        ExtractLastCommandOutputUseCase()

    @Provides
    fun provideGetSaveOutputFileNameUseCase(): GetSaveOutputFileNameUseCase =
        GetSaveOutputFileNameUseCase()
}