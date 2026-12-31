/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import kotlinx.coroutines.CoroutineScope

/**
 * Distinct qualifier for the cleanup scope borrowed by Activity event-domain coordinators.
 *
 * The Application remains the owner of this scope. Activity coordinators may launch bounded
 * domain-release work in it, but must never cancel the scope itself.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ComposeActivityEventApplicationScope

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ComposeActivityEventEntryPoint {
  fun applicationEventRuntime(): ApplicationEventRuntime

  @ComposeActivityEventApplicationScope
  fun applicationScope(): CoroutineScope
}
