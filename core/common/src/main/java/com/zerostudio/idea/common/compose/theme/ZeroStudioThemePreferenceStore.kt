/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

data class ZeroStudioThemeSettings(
  val colorMode: ZeroStudioColorMode = ZeroStudioColorMode.SYSTEM,
  val preset: ZeroStudioPresetTheme = ZeroStudioPresetTheme.CLAUDE,
  val monet: ZeroStudioMonetTheme? = null,
  val dynamicColor: Boolean = false,
  val amoledDark: Boolean = false,
  val customThemeName: String = "",
  val customSeedArgb: Long? = null
) {
  val customSeedColor: Color? get() = customSeedArgb?.let { Color(it) }
}

object ZeroStudioThemePreferenceStore {
  private const val FILE_NAME = "zerostudio.compose.theme"
  private const val KEY_COLOR_MODE = "color_mode"
  private const val KEY_PRESET = "preset"
  private const val KEY_MONET = "monet"
  private const val KEY_DYNAMIC = "dynamic_color"
  private const val KEY_AMOLED = "amoled_dark"
  private const val KEY_CUSTOM_NAME = "custom_theme_name"
  private const val KEY_CUSTOM_SEED = "custom_theme_seed"

  fun read(context: Context): ZeroStudioThemeSettings {
    val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    return ZeroStudioThemeSettings(
      colorMode = runCatching {
        ZeroStudioColorMode.valueOf(prefs.getString(KEY_COLOR_MODE, null) ?: ZeroStudioColorMode.SYSTEM.name)
      }.getOrDefault(ZeroStudioColorMode.SYSTEM),
      preset = runCatching {
        ZeroStudioPresetTheme.valueOf(prefs.getString(KEY_PRESET, null) ?: ZeroStudioPresetTheme.CLAUDE.name)
      }.getOrDefault(ZeroStudioPresetTheme.CLAUDE),
      monet = prefs.getString(KEY_MONET, null)?.let { name ->
        runCatching { ZeroStudioMonetTheme.valueOf(name) }.getOrNull()
      },
      dynamicColor = prefs.getBoolean(KEY_DYNAMIC, false),
      amoledDark = prefs.getBoolean(KEY_AMOLED, false),
      customThemeName = prefs.getString(KEY_CUSTOM_NAME, "").orEmpty(),
      customSeedArgb = if (prefs.contains(KEY_CUSTOM_SEED)) prefs.getLong(KEY_CUSTOM_SEED, 0L) else null
    )
  }

  fun write(context: Context, settings: ZeroStudioThemeSettings) {
    context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(KEY_COLOR_MODE, settings.colorMode.name)
      .putString(KEY_PRESET, settings.preset.name)
      .putString(KEY_MONET, settings.monet?.name)
      .putBoolean(KEY_DYNAMIC, settings.dynamicColor)
      .putBoolean(KEY_AMOLED, settings.amoledDark)
      .putString(KEY_CUSTOM_NAME, settings.customThemeName)
      .apply {
        if (settings.customSeedArgb == null) remove(KEY_CUSTOM_SEED)
        else putLong(KEY_CUSTOM_SEED, settings.customSeedArgb)
      }
      .apply()
  }
}

@Composable
fun rememberZeroStudioThemeSettings(): ZeroStudioThemeSettings {
  val context = LocalContext.current
  return remember(context) { ZeroStudioThemePreferenceStore.read(context) }
}

@Composable
fun ZeroStudioAppTheme(content: @Composable () -> Unit) {
  val settings = rememberZeroStudioThemeSettings()
  ZeroStudioTheme(
    colorMode = settings.colorMode,
    preset = settings.preset,
    monet = settings.monet,
    dynamicColor = settings.dynamicColor,
    amoledDark = settings.amoledDark,
    seedColor = settings.customSeedColor,
    content = content
  )
}
