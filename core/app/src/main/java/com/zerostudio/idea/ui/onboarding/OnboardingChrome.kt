/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.ZeroStudioHazeProvider
import com.zerostudio.idea.common.compose.components.zeroStudioHazeSource
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens
import dev.chrisbanes.haze.HazeState

@Composable
fun OnboardingAmbientBackground(
  pageIndex: Int,
  darkTheme: Boolean,
  hazeState: HazeState,
  content: @Composable BoxScope.() -> Unit
) {
  val palette = ZeroStudioVisualTokens.onboardingPalette(pageIndex, darkTheme)
  ZeroStudioHazeProvider(state = hazeState) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(palette.surface)
        .zeroStudioHazeSource(hazeState)
    ) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        palette.orbs.forEach { orb ->
          val radius = orb.diameter.toPx() / 2f
          val alignedX = when (orb.alignment) {
            Alignment.TopStart, Alignment.BottomStart -> radius
            Alignment.TopEnd, Alignment.BottomEnd, Alignment.CenterEnd -> size.width - radius
            else -> size.width / 2f
          }
          val alignedY = when (orb.alignment) {
            Alignment.TopStart, Alignment.TopEnd -> radius
            Alignment.BottomStart, Alignment.BottomEnd -> size.height - radius
            else -> size.height / 2f
          }
          val center = Offset(
            (orb.centerXFraction?.times(size.width) ?: alignedX) + orb.offsetX.toPx(),
            (orb.centerYFraction?.times(size.height) ?: alignedY) + orb.offsetY.toPx()
          )
          drawCircle(
            brush = Brush.radialGradient(
              colorStops = arrayOf(
                0f to orb.color,
                0.45f to orb.color.copy(alpha = orb.color.alpha * 0.55f),
                0.78f to orb.color.copy(alpha = orb.color.alpha * 0.15f),
                1f to Color.Transparent
              ),
              center = center,
              radius = radius
            ),
            radius = radius,
            center = center
          )
        }
      }
      content()
    }
  }
}

@Composable
fun OnboardingHeader(
  stepText: String,
  hapticLabel: String,
  darkTheme: Boolean,
  onThemeToggle: () -> Unit,
  onTelemetry: (String) -> Unit,
  modifier: Modifier = Modifier
) {
  val haptic = LocalHapticFeedback.current
  Row(
    modifier = modifier,
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    LiquidGlassSurface(
      level = LiquidGlassLevel.PILL,
      shape = CircleShape,
      modifier = Modifier.padding(vertical = 2.dp)
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Box(
          Modifier
            .size(8.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
        )
        Text(stepText, style = MaterialTheme.typography.labelSmall)
      }
    }

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
        Row(
          modifier = Modifier
            .clip(CircleShape)
            .clickable {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onTelemetry("TextHandleMove")
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
          Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          Text(hapticLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
        IconButton(
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry(if (darkTheme) "ToggleOff" else "ToggleOn")
            onThemeToggle()
          },
          modifier = Modifier.size(40.dp)
        ) {
          Icon(
            imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
            contentDescription = "切换深浅色主题",
            tint = MaterialTheme.colorScheme.onSurface
          )
        }
      }
    }
  }
}
