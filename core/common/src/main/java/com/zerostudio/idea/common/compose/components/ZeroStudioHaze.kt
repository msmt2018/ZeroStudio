/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

private val LocalZeroStudioHazeState = staticCompositionLocalOf<HazeState?> { null }

@Composable
fun rememberZeroStudioHazeState(): HazeState = remember { HazeState() }

@Composable
fun ZeroStudioHazeProvider(
  state: HazeState,
  content: @Composable () -> Unit
) {
  CompositionLocalProvider(LocalZeroStudioHazeState provides state, content = content)
}

fun Modifier.zeroStudioHazeSource(state: HazeState): Modifier =
  hazeSource(state = state)

@Composable
fun Modifier.zeroStudioHazeEffect(
  blurRadius: Dp = 22.dp,
  dark: Boolean
): Modifier {
  val state = LocalZeroStudioHazeState.current ?: return this
  val background = if (dark) Color(0xFF141218) else Color(0xFFFDF7FF)
  val tint = if (dark) Color(0x24FFFFFF) else Color(0x52FFFFFF)
  return hazeBlur(
    input = dev.chrisbanes.haze.HazeInput.Backdrop(state),
    style = HazeBlurStyle {
      backgroundColor(background)
      colorEffects(listOf(HazeColorEffect.tint(tint)))
      blurRadius(blurRadius)
      noiseFactor(0.03f)
    }
  )
}
