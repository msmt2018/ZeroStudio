package com.zerostudio.idea

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.crashreporter.domain.repository.CrashRepository
import com.zerostudio.idea.qstiles.data.provider.TileComponentManager

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppEntryPoint {
    fun crashRepository(): CrashRepository
    fun tileComponentManager(): TileComponentManager
}
