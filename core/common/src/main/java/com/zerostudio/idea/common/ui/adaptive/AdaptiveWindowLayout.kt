/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.ui.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Material window width breakpoints, evaluated from the current window constraints. */
enum class WindowWidthClass { COMPACT, MEDIUM, EXPANDED }

enum class WindowHeightClass { COMPACT, MEDIUM, EXPANDED }

@Immutable
data class AdaptiveWindowInfo(
  val widthClass: WindowWidthClass,
  val heightClass: WindowHeightClass,
  val isLandscape: Boolean,
  /** True when the caller has detected a separating fold/hinge in the current window. */
  val hasSeparatingHinge: Boolean,
)

fun calculateWindowWidthClass(width: Dp): WindowWidthClass = when {
  width < 600.dp -> WindowWidthClass.COMPACT
  width < 840.dp -> WindowWidthClass.MEDIUM
  else -> WindowWidthClass.EXPANDED
}

fun calculateWindowHeightClass(height: Dp): WindowHeightClass = when {
  height < 480.dp -> WindowHeightClass.COMPACT
  height < 900.dp -> WindowHeightClass.MEDIUM
  else -> WindowHeightClass.EXPANDED
}

/**
 * A constraint-driven layout primitive for phone, tablet, foldable and landscape windows.
 *
 * A separating hinge is supplied by the host after consulting WindowInfoTracker. This keeps
 * core/common independent from the WindowManager artifact while allowing the app layer to
 * provide real fold posture information. The expanded slot is used for wide windows or a
 * separating hinge; compact/medium windows render the single-pane slot.
 */
@Composable
fun AdaptiveWindowLayout(
  modifier: Modifier = Modifier,
  hasSeparatingHinge: Boolean = false,
  compact: @Composable (AdaptiveWindowInfo) -> Unit,
  medium: @Composable (AdaptiveWindowInfo) -> Unit = compact,
  expanded: @Composable (AdaptiveWindowInfo) -> Unit,
) {
  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val info = AdaptiveWindowInfo(
      widthClass = calculateWindowWidthClass(maxWidth),
      heightClass = calculateWindowHeightClass(maxHeight),
      isLandscape = maxWidth > maxHeight,
      hasSeparatingHinge = hasSeparatingHinge,
    )
    when {
      info.widthClass == WindowWidthClass.EXPANDED || hasSeparatingHinge -> expanded(info)
      info.widthClass == WindowWidthClass.MEDIUM -> medium(info)
      else -> compact(info)
    }
  }
}

/** Centers content on wide windows while allowing full-width compact layouts. */
@Composable
fun AdaptiveContentWidth(
  widthClass: WindowWidthClass,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val maxContentWidth = when (widthClass) {
    WindowWidthClass.COMPACT -> Dp.Unspecified
    WindowWidthClass.MEDIUM -> 720.dp
    WindowWidthClass.EXPANDED -> 960.dp
  }
  Box(modifier = modifier.fillMaxWidth().then(
    if (maxContentWidth == Dp.Unspecified) Modifier else Modifier.widthIn(max = maxContentWidth)
  )) {
    content()
  }
}
