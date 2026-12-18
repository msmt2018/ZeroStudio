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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Renders two independent panes around the physical separating feature.
 *
 * WindowManager reports FoldingFeature.bounds in window coordinates, not coordinates local to
 * this composable. The origin is therefore measured with onGloballyPositioned before converting
 * the hinge bounds to local Dp. The hinge itself is represented by an empty spacer so neither
 * pane is laid out underneath the physical hinge. This also handles a host inset by a toolbar.
 *
 * A horizontal HALF_OPENED fold naturally produces a tabletop arrangement: the first slot is
 * above the hinge and the second slot below it. Callers should assign controls/content suitable
 * for the tabletop posture to those slots.
 */
@Composable
fun HingeAwareTwoPane(
  foldingInfo: WindowFoldingInfo,
  modifier: Modifier = Modifier,
  first: @Composable () -> Unit,
  second: @Composable () -> Unit,
) {
  var originX by remember { mutableStateOf(0f) }
  var originY by remember { mutableStateOf(0f) }

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .onGloballyPositioned { coordinates ->
        val position = coordinates.positionInWindow()
        originX = position.x
        originY = position.y
      }
  ) {
    val density = LocalDensity.current
    val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
    val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

    when {
      foldingInfo.isVerticalHinge -> {
        val leftPx = (foldingInfo.boundsLeft - originX).coerceIn(0f, widthPx)
        val rightPx = (foldingInfo.boundsRight - originX).coerceIn(leftPx, widthPx)
        val leftWidth = with(density) { leftPx.toDp() }
        val hingeWidth = with(density) { (rightPx - leftPx).toDp() }
        Row(Modifier.fillMaxSize()) {
          Box(Modifier.width(leftWidth).weight(0.0001f, fill = false)) { first() }
          Spacer(Modifier.width(hingeWidth))
          Box(Modifier.weight(1f)) { second() }
        }
      }
      foldingInfo.isHorizontalHinge -> {
        val topPx = (foldingInfo.boundsTop - originY).coerceIn(0f, heightPx)
        val bottomPx = (foldingInfo.boundsBottom - originY).coerceIn(topPx, heightPx)
        val topHeight = with(density) { topPx.toDp() }
        val hingeHeight = with(density) { (bottomPx - topPx).toDp() }
        Column(Modifier.fillMaxSize()) {
          Box(Modifier.height(topHeight).weight(0.0001f, fill = false)) { first() }
          Spacer(Modifier.height(hingeHeight))
          Box(Modifier.weight(1f)) { second() }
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
