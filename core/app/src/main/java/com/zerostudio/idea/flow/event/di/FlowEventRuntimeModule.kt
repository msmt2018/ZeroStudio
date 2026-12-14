package com.zerostudio.idea.flow.event.di

import android.content.Context
import android.net.ConnectivityManager
import com.zerostudio.idea.flow.event.android.connectivity.AndroidConnectivityPlatform
import com.zerostudio.idea.flow.event.android.connectivity.ConnectivityMonitor
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
public object FlowEventRuntimeModule {
  @Provides
  @Singleton
  fun provideConnectivityMonitor(@ApplicationContext context: Context): ConnectivityMonitor {
    val connectivityManager =
      checkNotNull(context.getSystemService(ConnectivityManager::class.java)) {
        "ConnectivityManager is unavailable"
      }
    return ConnectivityMonitor(AndroidConnectivityPlatform(connectivityManager))
  }

  @Provides
  @Singleton
  fun provideEventBus(): InMemoryEventBus = InMemoryEventBus()

  @Provides
  @Singleton
  @FlowEventApplicationScope
  fun provideApplicationEventScope(): CoroutineScope =
    CoroutineScope(SupervisorJob() + Dispatchers.Default)

  @Provides
  @Singleton
  fun provideApplicationEventRuntime(
    bus: InMemoryEventBus,
    @FlowEventApplicationScope parentScope: CoroutineScope,
  ): ApplicationEventRuntime =
    ApplicationEventRuntime(
      bus = bus,
      parentScope = parentScope,
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    )
}
