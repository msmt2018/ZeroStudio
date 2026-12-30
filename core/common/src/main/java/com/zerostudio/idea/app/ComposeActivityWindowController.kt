/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect

/**
 * Owns the Activity Window integration and fold-feature observation.
 *
 * The controller is Activity-owned, never process-global. Its collector is attached to the
 * ActivityTaskScheduler and is cancelled on STOP/DESTROY. It does not consume Compose insets.
 */
class ComposeActivityWindowController internal constructor(
  private val activity: ComponentActivity,
  private val taskScheduler: ActivityTaskScheduler,
) : Closeable {

  private val closed = AtomicBoolean(false)
  private val mutableSeparatingHinge = MutableStateFlow(false)
  private var windowLayoutJob: Job? = null

  val separatingHinge: StateFlow<Boolean> = mutableSeparatingHinge.asStateFlow()

  fun install(edgeToEdgeEnabled: Boolean) {
    check(!closed.get()) { "Window controller is already closed" }
    if (edgeToEdgeEnabled) {
      activity.enableEdgeToEdge()
    } else {
      WindowCompat.setDecorFitsSystemWindows(activity.window, true)
    }
  }

  fun startObserving() {
    check(!closed.get()) { "Window controller is already closed" }
    if (windowLayoutJob != null) return

    windowLayoutJob = taskScheduler.launchStarted {
      WindowInfoTracker.getOrCreate(activity)
        .windowLayoutInfo(activity)
        .collect { layoutInfo ->
          mutableSeparatingHinge.value = layoutInfo.displayFeatures.any { feature ->
            feature is FoldingFeature && feature.isSeparating
          }
        }
    }
  }

  fun updateSystemBarAppearance(darkTheme: Boolean) {
    if (closed.get()) return
    val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
    controller.isAppearanceLightStatusBars = !darkTheme
    controller.isAppearanceLightNavigationBars = !darkTheme
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      windowLayoutJob?.cancel()
      windowLayoutJob = null
      mutableSeparatingHinge.value = false
    }
  }
}
