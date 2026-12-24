/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.components

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens

@Composable
fun SquircleProgressButton(
  currentStep: Int,
  width: Dp,
  text: String? = null,
  icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Rounded.ArrowForward,
  contentDescriptionText: String,
  enabled: Boolean = true,
  onClick: () -> Unit
) {
  val current = currentStep.coerceIn(0, ZeroStudioVisualTokens.totalOnboardingPages - 1)
  val idle = if (MaterialTheme.colorScheme.surface.luminance() < 0.35f) {
    ZeroStudioVisualTokens.arcIdleDark
  } else {
    ZeroStudioVisualTokens.arcIdleLight
  }
  val colors = (0 until ZeroStudioVisualTokens.totalOnboardingPages).map { index ->
    val target = when {
      index < current -> ZeroStudioVisualTokens.arcDone
      index == current -> ZeroStudioVisualTokens.arcActive
      else -> idle
    }
    animateColorAsState(targetValue = target, label = "onboarding_arc_$index").value
  }

  LiquidGlassSurface(
    modifier = Modifier
      .width(width)
      .height(56.dp)
      .alpha(if (enabled) 1f else 0.48f)
      .semantics {
        contentDescription = contentDescriptionText
        role = Role.Button
      }
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    level = LiquidGlassLevel.SQUIRCLE,
    shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val inset = ZeroStudioVisualTokens.arcInset.toPx()
        val radius = (20.dp.toPx() - inset).coerceAtLeast(1f)
        val left = inset
        val top = inset
        val right = size.width - inset
        val bottom = size.height - inset
        val centerX = size.width / 2f

        val perimeterPath = Path().apply {
          moveTo(centerX, top)
          lineTo(right - radius, top)
          arcTo(
            rect = Rect(right - radius * 2f, top, right, top + radius * 2f),
            startAngleDegrees = -90f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false
          )
          lineTo(right, bottom - radius)
          arcTo(
            rect = Rect(right - radius * 2f, bottom - radius * 2f, right, bottom),
            startAngleDegrees = 0f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false
          )
          lineTo(left + radius, bottom)
          arcTo(
            rect = Rect(left, bottom - radius * 2f, left + radius * 2f, bottom),
            startAngleDegrees = 90f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false
          )
          lineTo(left, top + radius)
          arcTo(
            rect = Rect(left, top, left + radius * 2f, top + radius * 2f),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false
          )
          lineTo(centerX, top)
          close()
        }

        val pathMeasure = PathMeasure()
        pathMeasure.setPath(perimeterPath, forceClosed = true)
        val perimeter = pathMeasure.length
        val segmentLength = perimeter / ZeroStudioVisualTokens.totalOnboardingPages
        val gap = perimeter * ZeroStudioVisualTokens.arcGapFraction

        drawPath(
          path = perimeterPath,
          color = idle,
          style = Stroke(width = ZeroStudioVisualTokens.arcStrokeWidth.toPx(), cap = StrokeCap.Round)
        )

        repeat(ZeroStudioVisualTokens.totalOnboardingPages) { index ->
          val segment = Path()
          val start = index * segmentLength + gap / 2f
          val end = (index + 1) * segmentLength - gap / 2f
          if (pathMeasure.getSegment(start, end, segment, startWithMoveTo = true)) {
            drawPath(
              path = segment,
              color = colors[index],
              style = Stroke(width = ZeroStudioVisualTokens.arcStrokeWidth.toPx(), cap = StrokeCap.Round)
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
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
        if (text == null) {
          Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
        } else {
          Box(
            modifier = Modifier.size(32.dp),
            shape = CircleShape,
            contentAlignment = Alignment.Center
          ) {
            androidx.compose.foundation.layout.Box(
              modifier = Modifier.fillMaxSize().then(Modifier),
              contentAlignment = Alignment.Center
            ) {
              androidx.compose.foundation.background(MaterialTheme.colorScheme.primary, CircleShape)
              Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(19.dp))
            }
          }
        }
      }
    }
  }
}
