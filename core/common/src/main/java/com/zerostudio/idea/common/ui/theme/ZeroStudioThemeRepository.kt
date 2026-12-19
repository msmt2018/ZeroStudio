/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.ui.theme

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.zeroStudioThemeDataStore by preferencesDataStore(
  name = "zerostudio_compose_theme"
)

private object ThemeKeys {
  val mode = stringPreferencesKey("theme_mode")
  val dynamicColor = stringPreferencesKey("dynamic_color")
}

/** Persistent theme settings shared by all Compose entry points. */
class ZeroStudioThemeRepository(private val context: Context) {
  val config = context.zeroStudioThemeDataStore.data.map { preferences ->
    ZeroStudioThemeConfig(
      mode = preferences[ThemeKeys.mode]
        ?.let { value -> ZeroStudioThemeMode.entries.firstOrNull { it.name == value } }
        ?: ZeroStudioThemeMode.SYSTEM,
      dynamicColor = preferences[ThemeKeys.dynamicColor]
        ?.let { value -> DynamicColorMode.entries.firstOrNull { it.name == value } }
        ?: DynamicColorMode.FOLLOW_SYSTEM,
    )
  }

  suspend fun setMode(mode: ZeroStudioThemeMode) {
    context.zeroStudioThemeDataStore.edit { it[ThemeKeys.mode] = mode.name }
  }

  suspend fun setDynamicColor(mode: DynamicColorMode) {
    context.zeroStudioThemeDataStore.edit { it[ThemeKeys.dynamicColor] = mode.name }
  }

  suspend fun update(config: ZeroStudioThemeConfig) {
    context.zeroStudioThemeDataStore.edit {
      it[ThemeKeys.mode] = config.mode.name
      it[ThemeKeys.dynamicColor] = config.dynamicColor.name
    }
  }
}
