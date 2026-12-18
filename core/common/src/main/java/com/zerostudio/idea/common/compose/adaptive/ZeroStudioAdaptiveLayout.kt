/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowWidthSizeClass

enum class ZeroStudioWindowClass { COMPACT, MEDIUM, EXPANDED }

@Composable
fun rememberZeroStudioWindowClass(): ZeroStudioWindowClass =
  when (currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass) {
    WindowWidthSizeClass.EXPANDED -> ZeroStudioWindowClass.EXPANDED
    WindowWidthSizeClass.MEDIUM -> ZeroStudioWindowClass.MEDIUM
    else -> ZeroStudioWindowClass.COMPACT
  }

@Composable
fun ZeroStudioAdaptiveContent(
  modifier: Modifier = Modifier,
  compact: @Composable () -> Unit,
  medium: @Composable () -> Unit = compact,
  expanded: @Composable () -> Unit = medium
) {
  when (rememberZeroStudioWindowClass()) {
    ZeroStudioWindowClass.COMPACT -> Box(modifier = modifier.fillMaxSize()) { compact() }
    ZeroStudioWindowClass.MEDIUM -> Box(modifier = modifier.fillMaxSize()) { medium() }
    ZeroStudioWindowClass.EXPANDED -> Box(modifier = modifier.fillMaxSize()) { expanded() }
  }
}

/**
 * Reusable master/detail layout. Compact and medium callers can keep their own
 * navigation treatment; expanded windows receive a persistent two-pane layout.
 */
@Composable
fun ZeroStudioTwoPaneLayout(
  modifier: Modifier = Modifier,
  masterWidth: Dp = 320.dp,
  divider: Boolean = true,
  master: @Composable () -> Unit,
  detail: @Composable () -> Unit
) {
  Row(modifier = modifier.fillMaxSize()) {
    Box(
      modifier = Modifier
        .width(masterWidth)
        .fillMaxHeight()
    ) {
      master()
    }
    if (divider) {
      VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxHeight()
    ) {
      detail()
    }
  }
}

/**
 * Width constraint used by single-pane screens on tablets and desktop windows.
 */
@Composable
fun ZeroStudioContentWidth(
  modifier: Modifier = Modifier,
  maxWidth: Dp = 840.dp,
  content: @Composable () -> Unit
) {
  androidx.compose.foundation.layout.BoxWithConstraints(
    modifier = modifier.fillMaxSize()
  ) {
    val contentWidth = minOf(maxWidth, this.maxWidth)
    Box(
      modifier = Modifier
        .width(contentWidth)
        .fillMaxHeight()
    ) {
      content()
    }
  }
}
