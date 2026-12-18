/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

enum class LiquidGlassLevel { PILL, CARD, CTA }

@Composable
fun LiquidGlassSurface(
  modifier: Modifier = Modifier,
  level: LiquidGlassLevel = LiquidGlassLevel.CARD,
  shape: Shape = RoundedCornerShape(24.dp),
  content: @Composable BoxScope.() -> Unit
) {
  val dark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
  val background = when (level) {
    LiquidGlassLevel.PILL -> if (dark) Color(0xFF292630).copy(alpha = 0.78f) else Color.White.copy(alpha = 0.72f)
    LiquidGlassLevel.CARD -> if (dark) Color(0xFF211F24).copy(alpha = 0.76f) else Color.White.copy(alpha = 0.73f)
    LiquidGlassLevel.CTA -> if (dark) Color(0xFF292433).copy(alpha = 0.86f) else Color.White.copy(alpha = 0.78f)
  }
  val highlight = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.62f)
  val gradient = when (level) {
    LiquidGlassLevel.PILL -> listOf(highlight, background.copy(alpha = background.alpha * 0.55f))
    LiquidGlassLevel.CARD -> listOf(background, background.copy(alpha = background.alpha * 0.82f))
    LiquidGlassLevel.CTA -> listOf(highlight, background, background.copy(alpha = background.alpha * 0.72f))
  }

  Box(
    modifier = modifier
      .shadow(if (level == LiquidGlassLevel.CTA) 12.dp else 8.dp, shape, clip = false)
      .clip(shape)
      .background(Brush.linearGradient(gradient))
      .border(1.dp, highlight, shape),
    content = content
  )
}

@Composable
fun LiquidGlassWell(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(24.dp),
  content: @Composable BoxScope.() -> Unit
) {
  val dark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
  Box(
    modifier = modifier
      .clip(shape)
      .background(
        Brush.linearGradient(
          if (dark) listOf(Color(0xFF08070A), Color(0xFF1D1B20))
          else listOf(Color(0xFFECE6EE), Color(0xFFFFFFFF))
        )
      )
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), shape),
    content = content
  )
}

private fun Color.luminance(): Float =
  (0.2126f * red + 0.7152f * green + 0.0722f * blue)
