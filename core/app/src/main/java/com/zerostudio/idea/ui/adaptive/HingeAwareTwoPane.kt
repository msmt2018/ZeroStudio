/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.weight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Places independent content regions on either side of a separating fold. Hinge bounds are
 * reported in window pixels by WindowManager; the split ratio is calculated against the current
 * Compose constraints. Non-separating creases and flat devices use a conventional two-pane split.
 */
@Composable
fun HingeAwareTwoPane(
  foldingInfo: WindowFoldingInfo,
  modifier: Modifier = Modifier,
  first: @Composable () -> Unit,
  second: @Composable () -> Unit,
) {
  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
    val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

    when {
      foldingInfo.isVerticalHinge -> {
        val left = foldingInfo.boundsLeft.toFloat().coerceIn(0f, widthPx)
        val right = foldingInfo.boundsRight.toFloat().coerceIn(left, widthPx)
        val firstWeight = (left / widthPx).coerceIn(0.2f, 0.8f)
        val secondWeight = ((widthPx - right) / widthPx).coerceIn(0.2f, 0.8f)
        Row(Modifier.fillMaxSize()) {
          Box(Modifier.weight(firstWeight)) { first() }
          Box(Modifier.weight(secondWeight)) { second() }
        }
      }
      foldingInfo.isHorizontalHinge -> {
        val top = foldingInfo.boundsTop.toFloat().coerceIn(0f, heightPx)
        val bottom = foldingInfo.boundsBottom.toFloat().coerceIn(top, heightPx)
        val firstWeight = (top / heightPx).coerceIn(0.2f, 0.8f)
        val secondWeight = ((heightPx - bottom) / heightPx).coerceIn(0.2f, 0.8f)
        Column(Modifier.fillMaxSize()) {
          Box(Modifier.weight(firstWeight)) { first() }
          Box(Modifier.weight(secondWeight)) { second() }
        }
      }
      else -> {
        Row(Modifier.fillMaxSize()) {
          Box(Modifier.weight(1f)) { first() }
          Box(Modifier.weight(1f)) { second() }
        }
      }
    }
  }
}
