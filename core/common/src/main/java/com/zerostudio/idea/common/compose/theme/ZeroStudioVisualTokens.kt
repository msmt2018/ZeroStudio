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
  val offsetY: Dp = 0.dp,
  val centerXFraction: Float? = null,
  val centerYFraction: Float? = null
)

data class ZeroStudioAmbientPalette(
  val surface: Color,
  val orbs: List<ZeroStudioAmbientOrb>
)

/**
 * Five-page onboarding design tokens. Values and placement are taken from
 * docs/Development-Plan/Jetpack-compose-UI-screens/onboarding.
 */
object ZeroStudioVisualTokens {
  const val totalOnboardingPages = 5

  val blurCard = 16.dp
  val blurPill = 18.dp
  val blurCta = 24.dp
  val blurSquircle = 20.dp
  val arcInset = 5.5.dp
  val arcStrokeWidth = 3.2.dp
  const val arcGapFraction = 0.032f
  val arcActive = Color(0xFFEAB308)
  val arcDone = Color(0x57EAB308)
  val arcIdleLight = Color(0x2E787880)
  val arcIdleDark = Color(0x29FFFFFF)
  val recommendedGreen = Color(0xFF627F55)
  val sheenHighlight = Color(0x6BFFFFFF)
  const val sheenDurationMs = 4200
  const val maxParallaxPx = 24f
  const val permissionCascadeDelayMs = 90L

  fun onboardingPalette(pageIndex: Int, dark: Boolean): ZeroStudioAmbientPalette {
    val surface = if (dark) Color(0xFF141218) else Color(0xFFFDF7FF)
    val orbs = when (pageIndex.coerceIn(0, totalOnboardingPages - 1)) {
      0 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 320.dp, Color(0x596750A4), (-16).dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x332A8C82), 24.dp, 0.dp, centerYFraction = 0.33f),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 288.dp, Color(0x4D4D4465), 0.dp, 24.dp, centerXFraction = 0.25f)
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 320.dp, Color(0xB3E1D4FD), (-16).dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.CenterEnd, 320.dp, Color(0x4D56CFE1), 24.dp, 0.dp, centerYFraction = 0.33f),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 288.dp, Color(0x59F2B8C6), 0.dp, 24.dp, centerXFraction = 0.25f)
      )
      1 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopEnd, 288.dp, Color(0x4D6750A4), 0.dp, (-20).dp),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 320.dp, Color(0x332A8C82), (-20).dp, (-12).dp)
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopEnd, 288.dp, Color(0xA6E1D4FD), 0.dp, (-20).dp),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 320.dp, Color(0x334378A2), (-20).dp, (-12).dp)
      )
      2 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopEnd, 288.dp, Color(0x406750A4), (-12).dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 320.dp, Color(0x332A8C82), (-20).dp, (-12).dp)
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopEnd, 288.dp, Color(0x404378A2), (-12).dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 320.dp, Color(0x99E1D4FD), (-20).dp, (-12).dp)
      )
      3 -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x332A8C82), (-12).dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.BottomEnd, 320.dp, Color(0x4D6750A4), 20.dp, (-16).dp)
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopStart, 288.dp, Color(0x402A8C82), (-12).dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.BottomEnd, 320.dp, Color(0x99E1D4FD), 20.dp, (-16).dp)
      )
      else -> if (dark) listOf(
        ZeroStudioAmbientOrb(Alignment.TopEnd, 288.dp, Color(0x4D6750A4), 0.dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 320.dp, Color(0x403B4CCA), (-20).dp, (-10).dp)
      ) else listOf(
        ZeroStudioAmbientOrb(Alignment.TopEnd, 288.dp, Color(0x4DF2B8C6), 0.dp, (-24).dp),
        ZeroStudioAmbientOrb(Alignment.BottomStart, 320.dp, Color(0x99E1D4FD), (-20).dp, (-10).dp)
      )
    }
    return ZeroStudioAmbientPalette(surface, orbs)
  }
}
