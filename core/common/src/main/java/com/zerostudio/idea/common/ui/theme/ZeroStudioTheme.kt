/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalContext

enum class ZeroStudioThemeMode { SYSTEM, LIGHT, DARK }
enum class DynamicColorMode { FOLLOW_SYSTEM, ENABLED, DISABLED }

@Immutable
data class ZeroStudioThemeConfig(
  val mode: ZeroStudioThemeMode = ZeroStudioThemeMode.SYSTEM,
  val dynamicColor: DynamicColorMode = DynamicColorMode.FOLLOW_SYSTEM,
)

@Composable
fun ZeroStudioTheme(
  config: ZeroStudioThemeConfig? = null,
  content: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val themeRepository = remember(context) { ZeroStudioThemeRepository(context) }
  val persistedConfig by themeRepository.config.collectAsState(
    initial = ZeroStudioThemeConfig()
  )
  val effectiveConfig = config ?: persistedConfig
  val systemDark = isSystemInDarkTheme()
  val darkTheme = when (effectiveConfig.mode) {
    ZeroStudioThemeMode.SYSTEM -> systemDark
    ZeroStudioThemeMode.LIGHT -> false
    ZeroStudioThemeMode.DARK -> true
  }
  val useDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
    when (effectiveConfig.dynamicColor) {
      DynamicColorMode.ENABLED -> true
      DynamicColorMode.DISABLED -> false
      DynamicColorMode.FOLLOW_SYSTEM -> effectiveConfig.mode == ZeroStudioThemeMode.SYSTEM
    }
  val colorScheme = when {
    useDynamicColor && darkTheme -> dynamicDarkColorScheme(context)
    useDynamicColor -> dynamicLightColorScheme(context)
    darkTheme -> ZeroStudioColors.Dark
    else -> ZeroStudioColors.Light
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = ZeroStudioTypography,
    shapes = ZeroStudioShapes,
    content = content,
  )
}
