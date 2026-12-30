/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.flow.event.di

import com.zerostudio.idea.app.ComposeActivityEventApplicationScope
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

/** Exposes the existing Application-owned Flow Event scope through the base-Activity entry point. */
@Module
@InstallIn(SingletonComponent::class)
object ComposeActivityEventRuntimeModule {

  @Provides
  @Singleton
  @ComposeActivityEventApplicationScope
  fun provideComposeActivityEventApplicationScope(
    @FlowEventApplicationScope applicationScope: CoroutineScope,
  ): CoroutineScope = applicationScope
}
