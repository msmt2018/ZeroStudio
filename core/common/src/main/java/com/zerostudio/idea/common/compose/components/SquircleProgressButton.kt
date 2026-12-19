/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens

/**
 * Shared four-segment onboarding navigation control.
 *
 * The segment order is stable across screens. [currentStep] is zero-based:
 * previous segments are rendered as completed and the current segment is active.
 */
@Composable
fun SquircleProgressButton(
  currentStep: Int,
  width: Dp,
  text: String? = null,
  icon: ImageVector = Icons.AutoMirrored.Rounded.ArrowForward,
  contentDescriptionText: String,
  enabled: Boolean = true,
  onClick: () -> Unit
) {
  val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
  val idle = if (MaterialTheme.colorScheme.surface.luminance() < 0.35f) {
    ZeroStudioVisualTokens.arcIdleDark
  } else {
    ZeroStudioVisualTokens.arcIdleLight
  }
  val done = ZeroStudioVisualTokens.arcDone
  val active = ZeroStudioVisualTokens.arcActive

  LiquidGlassSurface(
    modifier = Modifier
      .width(width)
      .height(56.dp)
      .alpha(if (enabled) 1f else 0.48f)
      .semantics { contentDescription = contentDescriptionText }
      .clickable(enabled = enabled, onClick = onClick),
    level = LiquidGlassLevel.SQUIRCLE,
    shape = shape
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val inset = 5.7.dp.toPx()
        val strokeWidth = 3.2.dp.toPx()
        val left = inset
        val top = inset
        val rectWidth = size.width - inset * 2
        val rectHeight = size.height - inset * 2
        val perimeter = 2f * (rectWidth + rectHeight - 4f * (20.dp.toPx() - inset))
          + (2f * Math.PI.toFloat() * (20.dp.toPx() - inset))
        val quarter = perimeter / 4f
        val gap = 7.dp.toPx()
        val onLength = (quarter - gap).coerceAtLeast(1f)
        val offLength = (perimeter - onLength).coerceAtLeast(1f)

        drawRoundRect(
          color = idle,
          topLeft = Offset(left, top),
          size = Size(rectWidth, rectHeight),
          cornerRadius = CornerRadius((20.dp.toPx() - inset).coerceAtLeast(1f)),
          style = Stroke(strokeWidth)
        )

        repeat(4) { index ->
          val color = when {
            index < currentStep -> done
            index == currentStep -> active
            else -> idle
          }
          drawRoundRect(
            color = color,
            topLeft = Offset(left, top),
            size = Size(rectWidth, rectHeight),
            cornerRadius = CornerRadius((20.dp.toPx() - inset).coerceAtLeast(1f)),
            style = Stroke(
              width = strokeWidth,
              pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(onLength, offLength),
                phase = quarter * (index + 1)
              )
            )
          )
        }
      }

      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = if (text == null) Arrangement.Center else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        if (text != null) {
          Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
          )
        }
        Box(
          modifier = Modifier
            .size(32.dp)
            .then(if (text == null) Modifier else Modifier),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(19.dp)
          )
        }
      }
    }
  }
}
