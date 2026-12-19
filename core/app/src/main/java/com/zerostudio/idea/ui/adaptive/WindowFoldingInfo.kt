/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.adaptive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.collect

/** Live fold/hinge information from AndroidX WindowManager for the current Activity window. */
data class WindowFoldingInfo(
  val hasFeature: Boolean = false,
  val isSeparating: Boolean = false,
  val orientation: FoldingFeature.Orientation? = null,
  val state: FoldingFeature.State? = null,
  val boundsLeft: Int = 0,
  val boundsTop: Int = 0,
  val boundsRight: Int = 0,
  val boundsBottom: Int = 0,
) {
  val createsTwoRegions: Boolean
    get() = hasFeature && isSeparating

  val isVerticalHinge: Boolean
    get() = createsTwoRegions && orientation == FoldingFeature.Orientation.VERTICAL

  val isHorizontalHinge: Boolean
    get() = createsTwoRegions && orientation == FoldingFeature.Orientation.HORIZONTAL

  val isHalfOpened: Boolean
    get() = state == FoldingFeature.State.HALF_OPENED
}

/**
 * Collects live WindowLayoutInfo updates. The Flow is scoped to the composable and is cancelled
 * when the host leaves composition. A separating feature is distinct from a non-separating crease.
 */
@Composable
fun rememberWindowFoldingInfo(activity: FragmentActivity?): WindowFoldingInfo {
  val result = produceState(
    initialValue = WindowFoldingInfo(),
    key1 = activity,
  ) {
    if (activity == null) {
      value = WindowFoldingInfo()
      return@produceState
    }
    activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      WindowInfoTracker.getOrCreate(activity)
        .windowLayoutInfo(activity)
        .collect { layoutInfo ->
        val feature = layoutInfo.displayFeatures
          .filterIsInstance<FoldingFeature>()
          .firstOrNull()
        value = if (feature == null) {
          WindowFoldingInfo()
        } else {
          WindowFoldingInfo(
            hasFeature = true,
            isSeparating = feature.isSeparating,
            orientation = feature.orientation,
            state = feature.state,
            boundsLeft = feature.bounds.left,
            boundsTop = feature.bounds.top,
            boundsRight = feature.bounds.right,
            boundsBottom = feature.bounds.bottom,
          )
        }
      }
    }
  }
  return result.value
}
