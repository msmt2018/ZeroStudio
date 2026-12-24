/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens

enum class LiquidGlassLevel { PILL, CARD, CTA, SQUIRCLE, WELL }

@Composable
fun LiquidGlassSurface(
  modifier: Modifier = Modifier,
  level: LiquidGlassLevel = LiquidGlassLevel.CARD,
  shape: Shape = RoundedCornerShape(24.dp),
  content: @Composable BoxScope.() -> Unit
) {
  val dark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
  val (stops, borderTop, borderBottom, blur) = when (level) {
    LiquidGlassLevel.PILL -> if (dark) {
      Quad(
        arrayOf(0f to Color(0x29CFBCFF), 1f to Color(0x8C211F24)),
        Color(0x3DFFFFFF), Color(0x14FFFFFF), ZeroStudioVisualTokens.blurPill
      )
    } else {
      Quad(
        arrayOf(0f to Color(0x9EFFFFFF), 1f to Color(0x47FFFFFF)),
        Color(0xCCFFFFFF), Color(0x66FFFFFF), ZeroStudioVisualTokens.blurPill
      )
    }
    LiquidGlassLevel.CARD -> if (dark) {
      Quad(
        arrayOf(0f to Color(0xBD211F24), 1f to Color(0xBD211F24)),
        Color(0x2EFFFFFF), Color(0x0FFFFFFF), ZeroStudioVisualTokens.blurCard
      )
    } else {
      Quad(
        arrayOf(0f to Color(0xBDFFFFFF), 1f to Color(0xBDFFFFFF)),
        Color(0xE6FFFFFF), Color(0x80FFFFFF), ZeroStudioVisualTokens.blurCard
      )
    }
    LiquidGlassLevel.CTA -> if (dark) {
      Quad(
        arrayOf(
          0f to Color(0x38FFFFFF),
          0.52f to Color(0x0FFFFFFF),
          1f to Color(0x26FFFFFF)
        ),
        Color(0x4DFFFFFF), Color(0x1FFFFFFF), ZeroStudioVisualTokens.blurCta
      )
    } else {
      Quad(
        arrayOf(
          0f to Color(0xD1FFFFFF),
          0.52f to Color(0x6BFFFFFF),
          1f to Color(0xA8FFFFFF)
        ),
        Color(0xEBFFFFFF), Color(0x99FFFFFF), ZeroStudioVisualTokens.blurCta
      )
    }
    LiquidGlassLevel.SQUIRCLE -> if (dark) {
      Quad(
        arrayOf(0f to Color(0xD12D2A32), 1f to Color(0xB818161C)),
        Color(0x5CFACC15), Color(0x5CFACC15), ZeroStudioVisualTokens.blurSquircle
      )
    } else {
      Quad(
        arrayOf(0f to Color(0xE0FFFFFF), 1f to Color(0x8FFFFFFF)),
        Color(0x6BEAB308), Color(0x6BEAB308), ZeroStudioVisualTokens.blurSquircle
      )
    }
    LiquidGlassLevel.WELL -> if (dark) {
      Quad(
        arrayOf(0f to Color(0xA60F0D13), 1f to Color(0xA60F0D13)),
        Color(0x1FFFFFFF), Color(0x1FFFFFFF), ZeroStudioVisualTokens.blurCard
      )
    } else {
      Quad(
        arrayOf(0f to Color(0x8CE6E0E9), 1f to Color(0x8CE6E0E9)),
        Color(0xB8FFFFFF), Color(0xB8FFFFFF), ZeroStudioVisualTokens.blurCard
      )
    }
  }

  Box(
    modifier = modifier
      .clip(shape)
      .zeroStudioHazeEffect(blur, dark)
      .drawWithCache {
        val fillBrush = Brush.linearGradient(
          colorStops = stops,
          start = Offset.Zero,
          end = Offset(size.width * 0.82f, size.height * 0.57f)
        )
        val borderBrush = Brush.verticalGradient(
          colors = listOf(borderTop, borderBottom)
        )
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind {
          drawOutline(outline, fillBrush)
          drawOutline(outline, borderBrush, style = Stroke(width = 1.dp.toPx()))
        }
      },
    content = {
      CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        content()
      }
    }
  )
}

@Composable
fun LiquidGlassWell(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(24.dp),
  content: @Composable BoxScope.() -> Unit
) {
  val dark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
  val background = if (dark) Color(0xA60F0D13) else Color(0x8CE6E0E9)
  val border = if (dark) Color(0x1FFFFFFF) else Color(0xB8FFFFFF)
  Box(
    modifier = modifier
      .clip(shape)
      .zeroStudioHazeEffect(ZeroStudioVisualTokens.blurCard, dark)
      .drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind {
          drawOutline(outline, background)
          drawOutline(outline, border, style = Stroke(width = 1.dp.toPx()))
        }
      },
    content = {
      CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        content()
      }
    }
  )
}

private data class Quad(
  val stops: Array<Pair<Float, Color>>,
  val borderTop: Color,
  val borderBottom: Color,
  val blur: androidx.compose.ui.unit.Dp
)
