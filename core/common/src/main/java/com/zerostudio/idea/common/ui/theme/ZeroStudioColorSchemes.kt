/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Brand seed and semantic colors for ZeroStudio's Material 3 surfaces. */
object ZeroStudioColors {
  val Blue = Color(0xFF315DA8)
  val BlueDark = Color(0xFFB3C7FF)
  val Teal = Color(0xFF426B68)
  val TealDark = Color(0xFFA5D0C9)
  val Error = Color(0xFFBA1A1A)
  val ErrorDark = Color(0xFFFFB4AB)

  val Light = lightColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E2FF),
    onPrimaryContainer = Color(0xFF001945),
    secondary = Teal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCBE8E1),
    onSecondaryContainer = Color(0xFF00201D),
    tertiary = Color(0xFF76546F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFD7F2),
    onTertiaryContainer = Color(0xFF2D102A),
    error = Error,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF8F9FF),
    onBackground = Color(0xFF191B20),
    surface = Color(0xFFF8F9FF),
    onSurface = Color(0xFF191B20),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF444650),
    outline = Color(0xFF747783),
    outlineVariant = Color(0xFFC4C6D0),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2E3036),
    inverseOnSurface = Color(0xFFF0F0F7),
    inversePrimary = BlueDark,
  )

  val Dark = darkColorScheme(
    primary = BlueDark,
    onPrimary = Color(0xFF002D6D),
    primaryContainer = Color(0xFF174487),
    onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = TealDark,
    onSecondary = Color(0xFF003733),
    secondaryContainer = Color(0xFF294F4B),
    onSecondaryContainer = Color(0xFFCBE8E1),
    tertiary = Color(0xFFE7B9D9),
    onTertiary = Color(0xFF44263F),
    tertiaryContainer = Color(0xFF5D3C57),
    onTertiaryContainer = Color(0xFFFFD7F2),
    error = ErrorDark,
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF444650),
    onSurfaceVariant = Color(0xFFC4C6D0),
    outline = Color(0xFF8E909A),
    outlineVariant = Color(0xFF444650),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE2E2E9),
    inverseOnSurface = Color(0xFF2E3036),
    inversePrimary = Blue,
  )
}
