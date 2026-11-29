package com.zerostudio.idea.core.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.shell.common.data.repository.ShellRepositoryImpl
import com.zerostudio.idea.shell.common.domain.repository.ShellRepository
import com.zerostudio.idea.shell.local_adb_shell.data.shell.ShellCommandExecutor
import com.zerostudio.idea.shell.local_adb_shell.data.shizuku.ShizukuPermissionHandler
import com.zerostudio.idea.shell.otg_adb_shell.data.repository.OtgRepositoryImpl
import com.zerostudio.idea.shell.otg_adb_shell.domain.repository.OtgRepository
import com.zerostudio.idea.shell.fastboot.data.repository.FastbootRepositoryImpl
import com.zerostudio.idea.shell.fastboot.domain.repository.FastbootRepository
import com.zerostudio.idea.shell.wifi_adb_shell.data.local.database.WifiAdbDeviceDao
import com.zerostudio.idea.shell.wifi_adb_shell.data.repository.WifiAdbRepositoryImpl
import com.zerostudio.idea.shell.wifi_adb_shell.domain.repository.WifiAdbRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ShellModule {
    @Provides
    fun provideShellRepository(
        shellCommandExecutor: ShellCommandExecutor,
        shizukuPermissionHandler: ShizukuPermissionHandler,
        @ApplicationContext context: Context
    ): ShellRepository =
        ShellRepositoryImpl(shellCommandExecutor, shizukuPermissionHandler, context)

    @Provides
    @Singleton
    fun provideOtgRepository(@ApplicationContext context: Context): OtgRepository {
        return OtgRepositoryImpl(context)
    }

    @Provides
    @Singleton
    fun provideWifiAdbRepository(
        @ApplicationContext context: Context,
        deviceDao: WifiAdbDeviceDao
    ): WifiAdbRepository {
        return WifiAdbRepositoryImpl(context, deviceDao)
    }

    @Provides
    @Singleton
    fun provideFastbootRepository(@ApplicationContext context: Context): FastbootRepository {
        return FastbootRepositoryImpl(context)
    }
}
