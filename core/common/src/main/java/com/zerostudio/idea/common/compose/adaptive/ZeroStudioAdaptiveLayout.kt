/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.adaptive

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowWidthSizeClass
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.collect

enum class ZeroStudioWindowClass { COMPACT, MEDIUM, EXPANDED }

enum class ZeroStudioFoldOrientation { VERTICAL, HORIZONTAL }

data class ZeroStudioHingeBounds(
  val left: Int,
  val top: Int,
  val right: Int,
  val bottom: Int
) {
  val width: Int get() = (right - left).coerceAtLeast(0)
  val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class ZeroStudioFoldableInfo(
  val isSeparating: Boolean = false,
  val orientation: ZeroStudioFoldOrientation? = null,
  val isHalfOpened: Boolean = false,
  val hingeBounds: ZeroStudioHingeBounds? = null
)

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun rememberZeroStudioWindowClass(): ZeroStudioWindowClass =
  when (currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass) {
    WindowWidthSizeClass.EXPANDED -> ZeroStudioWindowClass.EXPANDED
    WindowWidthSizeClass.MEDIUM -> ZeroStudioWindowClass.MEDIUM
    else -> ZeroStudioWindowClass.COMPACT
  }

@Composable
fun rememberZeroStudioFoldableInfo(): ZeroStudioFoldableInfo {
  val context = LocalContext.current
  val activity = remember(context) { context.findActivity() }
  val layoutInfo by produceState<WindowLayoutInfo?>(initialValue = null, activity) {
    if (activity != null) {
      WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { value = it }
    }
  }
  val feature = layoutInfo?.displayFeatures
    ?.filterIsInstance<FoldingFeature>()
    ?.firstOrNull { it.isSeparating }

  return remember(feature) {
    if (feature == null) {
      ZeroStudioFoldableInfo()
    } else {
      ZeroStudioFoldableInfo(
        isSeparating = feature.isSeparating,
        orientation = when (feature.orientation) {
          FoldingFeature.Orientation.VERTICAL -> ZeroStudioFoldOrientation.VERTICAL
          FoldingFeature.Orientation.HORIZONTAL -> ZeroStudioFoldOrientation.HORIZONTAL
          else -> null
        },
        isHalfOpened = feature.state == FoldingFeature.State.HALF_OPENED,
        hingeBounds = ZeroStudioHingeBounds(
          left = feature.bounds.left,
          top = feature.bounds.top,
          right = feature.bounds.right,
          bottom = feature.bounds.bottom
        )
      )
    }
  }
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
 * Reusable master/detail layout for unfolded tablets and large windows.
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
    Box(modifier = Modifier.width(masterWidth).fillMaxHeight()) { master() }
    if (divider) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Box(modifier = Modifier.weight(1f).fillMaxHeight()) { detail() }
  }
}

/**
 * Hinge-aware master/detail layout for book and tabletop fold postures.
 * A separating vertical hinge creates left/right panes; a horizontal hinge
 * creates top/bottom panes. Non-folding windows fall back to a normal split.
 */
@Composable
fun ZeroStudioFoldAwareTwoPaneLayout(
  modifier: Modifier = Modifier,
  masterWidth: Dp = 320.dp,
  hingeGutter: Dp = 12.dp,
  master: @Composable () -> Unit,
  detail: @Composable () -> Unit
) {
  val foldableInfo = rememberZeroStudioFoldableInfo()
  val density = LocalDensity.current
  val hinge = foldableInfo.hingeBounds

  if (!foldableInfo.isSeparating || hinge == null || foldableInfo.orientation == null) {
    ZeroStudioTwoPaneLayout(
      modifier = modifier,
      masterWidth = masterWidth,
      master = master,
      detail = detail
    )
  } else {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
      when (foldableInfo.orientation) {
        ZeroStudioFoldOrientation.VERTICAL -> {
          val leftWidth = with(density) { hinge.left.toDp() }.coerceIn(0.dp, maxWidth)
          val measuredHingeWidth = with(density) { hinge.width.toDp() }
          val gutter = measuredHingeWidth.coerceAtLeast(hingeGutter)
          Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.width(leftWidth).fillMaxHeight()) { master() }
            Spacer(modifier = Modifier.width(gutter))
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) { detail() }
          }
        }
        ZeroStudioFoldOrientation.HORIZONTAL -> {
          val topHeight = with(density) { hinge.top.toDp() }.coerceIn(0.dp, maxHeight)
          val measuredHingeHeight = with(density) { hinge.height.toDp() }
          val gutter = measuredHingeHeight.coerceAtLeast(hingeGutter)
          Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth().height(topHeight)) { master() }
            Spacer(modifier = Modifier.height(gutter))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) { detail() }
          }
        }
      }
    }
  }
}

/**
 * Centers readable single-pane content on tablets and desktop-sized windows.
 */
@Composable
fun ZeroStudioContentWidth(
  modifier: Modifier = Modifier,
  maxWidth: Dp = 840.dp,
  content: @Composable () -> Unit
) {
  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val contentWidth = minOf(maxWidth, this.maxWidth)
    Box(
      modifier = Modifier
        .width(contentWidth)
        .fillMaxHeight()
        .align(Alignment.TopCenter)
    ) {
      content()
    }
  }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
