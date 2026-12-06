package com.zerostudio.idea.shell.adbsideload.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.shell.adbsideload.data.file.SideloadPackageInspectorImpl
import com.zerostudio.idea.shell.adbsideload.data.repository.SideloadRepositoryImpl
import com.zerostudio.idea.shell.adbsideload.data.session.SideloadForegroundSessionImpl
import com.zerostudio.idea.shell.adbsideload.domain.repository.SideloadPackageInspector
import com.zerostudio.idea.shell.adbsideload.domain.repository.SideloadRepository
import com.zerostudio.idea.shell.adbsideload.domain.session.SideloadForegroundSession
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SideloadModule {

    @Binds
    @Singleton
    abstract fun bindSideloadRepository(impl: SideloadRepositoryImpl): SideloadRepository

    @Binds
    @Singleton
    abstract fun bindPackageInspector(impl: SideloadPackageInspectorImpl): SideloadPackageInspector

    @Binds
    @Singleton
    abstract fun bindForegroundSession(impl: SideloadForegroundSessionImpl): SideloadForegroundSession
}
