/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.theme

import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class ZeroStudioAmbientOrb(
  val alignment: Alignment,
  val diameter: Dp,
  val color: Color,
  val offsetX: Dp = 0.dp,
  val offsetY: Dp = 0.dp
)

data class ZeroStudioAmbientPalette(
  val surface: Color,
  val orbs: List<ZeroStudioAmbientOrb>
)

/**
 * Pixel-reference tokens from docs/Development-Plan/Jetpack-compose-UI-screens/zerostudio.md.
 * Page indices follow the implemented flow: welcome, permissions, terminal, toolchain.
 */
object ZeroStudioVisualTokens {
  val blurCard = 16.dp
  val blurPill = 18.dp
  val blurCta = 24.dp
  val blurSquircle = 20.dp
  val arcInset = 5.5.dp
  val arcStrokeWidth = 3.2.dp
  val arcGapHalf = 3.5.dp
  val arcActive = Color(0xFFEAB308)
  val arcDone = Color(0x57EAB308)
  val arcIdleLight = Color(0x2E787880)
  val arcIdleDark = Color(0x29FFFFFF)
  val sheenHighlight = Color(0x6BFFFFFF)
  const val sheenDurationMs = 4200
  const val maxParallaxPx = 24f
  const val permissionCascadeDelayMs = 90L

  fun onboardingPalette(pageIndex: Int, dark: Boolean): ZeroStudioAmbientPalette {
    val surface = if (dark) Color(0xFF141218) else Color(0xFFFDF7FF)
    val orbs = when (pageIndex.coerceIn(0, 3)) {
      0 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 320.dp, Color(0x596750A4)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x332A8C82)),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 288.dp, Color(0x4D4D4465))
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 320.dp, Color(0xB3E1D4FD)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x4D56CFE1)),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 288.dp, Color(0x59F2B8C6))
      )
      1 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x4D6750A4)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x332A8C82))
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0xA6E1D4FD)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x334378A2))
      )
      2 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x4D6750A4)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x403B4CCA))
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x4DF2B8C6)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x99E1D4FD))
      )
      else -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x332A8C82)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x4D6750A4))
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x402A8C82)),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x99E1D4FD))
      )
    }
    return ZeroStudioAmbientPalette(surface, orbs)
  }
}
