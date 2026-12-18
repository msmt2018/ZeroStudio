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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawOutline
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
  val (stops, borderColor, blur, elevation) = when (level) {
    LiquidGlassLevel.PILL -> if (dark) {
      Quad(
        arrayOf(0f to Color(0x29CFBCFF), 1f to Color(0x8C211F24)),
        Color(0x2EFFFFFF),
        ZeroStudioVisualTokens.blurPill,
        4.dp
      )
    } else {
      Quad(
        arrayOf(0f to Color(0x9EFFFFFF), 1f to Color(0x47FFFFFF)),
        Color(0xA6FFFFFF),
        ZeroStudioVisualTokens.blurPill,
        4.dp
      )
    }
    LiquidGlassLevel.CARD -> if (dark) {
      Quad(
        arrayOf(0f to Color(0xBD211F24), 1f to Color(0xBD211F24)),
        Color(0x24FFFFFF),
        ZeroStudioVisualTokens.blurCard,
        8.dp
      )
    } else {
      Quad(
        arrayOf(0f to Color(0xBDFFFFFF), 1f to Color(0xBDFFFFFF)),
        Color(0xC7FFFFFF),
        ZeroStudioVisualTokens.blurCard,
        8.dp
      )
    }
    LiquidGlassLevel.CTA -> if (dark) {
      Quad(
        arrayOf(
          0f to Color(0x38FFFFFF),
          0.52f to Color(0x0FFFFFFF),
          1f to Color(0x26FFFFFF)
        ),
        Color(0x47FFFFFF),
        ZeroStudioVisualTokens.blurCta,
        12.dp
      )
    } else {
      Quad(
        arrayOf(
          0f to Color(0xC2FFFFFF),
          0.52f to Color(0x4DFFFFFF),
          1f to Color(0x8FFFFFFF)
        ),
        Color(0xE0FFFFFF),
        ZeroStudioVisualTokens.blurCta,
        12.dp
      )
    }
    LiquidGlassLevel.SQUIRCLE -> if (dark) {
      Quad(
        arrayOf(0f to Color(0xD12D2A32), 1f to Color(0xB818161C)),
        Color(0x5CFACC15),
        ZeroStudioVisualTokens.blurSquircle,
        12.dp
      )
    } else {
      Quad(
        arrayOf(0f to Color(0xE0FFFFFF), 1f to Color(0x8FFFFFFF)),
        Color(0x6BEAB308),
        ZeroStudioVisualTokens.blurSquircle,
        12.dp
      )
    }
    LiquidGlassLevel.WELL -> if (dark) {
      Quad(
        arrayOf(0f to Color(0xA60F0D13), 1f to Color(0xA60F0D13)),
        Color(0x1FFFFFFF),
        ZeroStudioVisualTokens.blurCard,
        0.dp
      )
    } else {
      Quad(
        arrayOf(0f to Color(0x8CE6E0E9), 1f to Color(0x8CE6E0E9)),
        Color(0xB8FFFFFF),
        ZeroStudioVisualTokens.blurCard,
        0.dp
      )
    }
  }

  Box(
    modifier = modifier
      .shadow(elevation, shape, clip = false)
      .clip(shape)
      .zeroStudioHazeEffect(blur, dark)
      .drawWithCache {
        val brush = Brush.linearGradient(
          colorStops = stops,
          start = Offset.Zero,
          end = Offset(size.width * 0.82f, size.height * 0.57f)
        )
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind {
          drawOutline(outline, brush)
        }
      }
      .border(1.dp, borderColor, shape),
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
  val background = if (dark) Color(0xA60F0D13) else Color(0x8CE6E0E9)
  val border = if (dark) Color(0x1FFFFFFF) else Color(0xB8FFFFFF)
  Box(
    modifier = modifier
      .clip(shape)
      .zeroStudioHazeEffect(ZeroStudioVisualTokens.blurCard, dark)
      .border(1.dp, border, shape)
      .then(Modifier)
      .drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { drawOutline(outline, background) }
      },
    content = content
  )
}

private data class Quad(
  val stops: Array<Pair<Float, Color>>,
  val border: Color,
  val blur: androidx.compose.ui.unit.Dp,
  val elevation: androidx.compose.ui.unit.Dp
)

private fun Color.luminance(): Float =
  0.2126f * red + 0.7152f * green + 0.0722f * blue
