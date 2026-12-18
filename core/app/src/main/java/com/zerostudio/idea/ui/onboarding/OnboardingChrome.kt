/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface

@Composable
fun OnboardingAmbientBackground(content: @Composable BoxScope.() -> Unit) {
  val transition = rememberInfiniteTransition(label = "onboarding_ambient")
  val drift by transition.animateFloat(
    initialValue = -18f,
    targetValue = 18f,
    animationSpec = infiniteRepeatable(
      animation = tween(12000, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "ambient_drift"
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
  ) {
    Box(
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(start = 0.dp, top = 4.dp)
        .size(280.dp)
        .background(
          Brush.radialGradient(
            listOf(
              MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
              MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0f)
            )
          ),
          CircleShape
        )
        .blur(44.dp)
    )
    Box(
      modifier = Modifier
        .align(Alignment.CenterEnd)
        .padding(end = drift.dp)
        .size(300.dp)
        .background(
          Brush.radialGradient(
            listOf(Color(0xFF56CFE1).copy(alpha = 0.24f), Color.Transparent)
          ),
          CircleShape
        )
        .blur(48.dp)
    )
    Box(
      modifier = Modifier
        .align(Alignment.BottomStart)
        .padding(start = 32.dp, bottom = 8.dp)
        .size(260.dp)
        .background(
          Brush.radialGradient(
            listOf(Color(0xFFF2B8C6).copy(alpha = 0.28f), Color.Transparent)
          ),
          CircleShape
        )
        .blur(48.dp)
    )
    content()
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
            .background(Color.Transparent)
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
            onTelemetry("ToggleOn")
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
