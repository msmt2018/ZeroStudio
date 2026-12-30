/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val Context.legacyZeroStudioThemeDataStore by preferencesDataStore(
  name = "zerostudio_compose_theme"
)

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

/**
 * Process-observable preference facade for the shared Compose theme.
 *
 * SharedPreferences remains the durable source so existing theme selections are
 * preserved. The StateFlow mirrors writes immediately, allowing every Compose
 * entry point to update without waiting for an Activity recreation.
 */
object ZeroStudioThemePreferenceStore {
  private const val FILE_NAME = "zerostudio.compose.theme"
  private const val KEY_COLOR_MODE = "color_mode"
  private const val KEY_PRESET = "preset"
  private const val KEY_MONET = "monet"
  private const val KEY_DYNAMIC = "dynamic_color"
  private const val KEY_AMOLED = "amoled_dark"
  private const val KEY_CUSTOM_NAME = "custom_theme_name"
  private const val KEY_CUSTOM_SEED = "custom_theme_seed"
  private const val KEY_LEGACY_MIGRATION_DONE = "legacy_datastore_migration_done"

  private val legacyModeKey = stringPreferencesKey("theme_mode")
  private val legacyDynamicColorKey = stringPreferencesKey("dynamic_color")
  private val migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val lock = Any()
  private val mutableSettings = MutableStateFlow(ZeroStudioThemeSettings())
  private var initialized = false
  private var migrationScheduled = false

  fun observe(context: Context): StateFlow<ZeroStudioThemeSettings> = synchronized(lock) {
    val applicationContext = context.applicationContext
    if (!initialized) {
      mutableSettings.value = readFromPreferences(applicationContext)
      initialized = true
    }
    scheduleLegacyMigration(applicationContext)
    mutableSettings.asStateFlow()
  }

  fun read(context: Context): ZeroStudioThemeSettings = synchronized(lock) {
    readFromPreferences(context.applicationContext).also {
      mutableSettings.value = it
      initialized = true
      scheduleLegacyMigration(context.applicationContext)
    }
  }

  fun write(context: Context, settings: ZeroStudioThemeSettings) {
    synchronized(lock) {
      context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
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
      mutableSettings.value = settings
      initialized = true
    }
  }

  /**
   * Imports the earlier DataStore-backed theme mode and dynamic-color preference exactly once.
   *
   * The current SharedPreferences store remains the sole live source. Existing values in the
   * current store always win; legacy values are used only when their current equivalents are
   * absent. This keeps upgrades from silently resetting the user's appearance choice.
   */
  private fun scheduleLegacyMigration(context: Context) {
    if (migrationScheduled) return
    val currentPreferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    if (currentPreferences.getBoolean(KEY_LEGACY_MIGRATION_DONE, false)) return
    migrationScheduled = true

    migrationScope.launch {
      try {
        val legacy = context.legacyZeroStudioThemeDataStore.data.first()
        synchronized(lock) {
          val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
          if (preferences.getBoolean(KEY_LEGACY_MIGRATION_DONE, false)) return@synchronized

          val legacyModeName = legacy[legacyModeKey]
          val legacyDynamicName = legacy[legacyDynamicColorKey]
          val hasLegacyValues = legacyModeName != null || legacyDynamicName != null
          val current = readFromPreferences(context)
          val legacyMode = when (legacyModeName) {
            "LIGHT" -> ZeroStudioColorMode.LIGHT
            "DARK" -> ZeroStudioColorMode.DARK
            else -> ZeroStudioColorMode.SYSTEM
          }
          val migrated = current.copy(
            colorMode = if (preferences.contains(KEY_COLOR_MODE)) current.colorMode else legacyMode,
            dynamicColor = if (preferences.contains(KEY_DYNAMIC)) {
              current.dynamicColor
            } else {
              when (legacyDynamicName) {
                "ENABLED" -> true
                "DISABLED" -> false
                "FOLLOW_SYSTEM" -> legacyMode == ZeroStudioColorMode.SYSTEM
                else -> current.dynamicColor
              }
            },
          )

          if (hasLegacyValues) {
            preferences.edit()
              .putString(KEY_COLOR_MODE, migrated.colorMode.name)
              .putBoolean(KEY_DYNAMIC, migrated.dynamicColor)
              .apply()
            mutableSettings.value = migrated
          }
          preferences.edit().putBoolean(KEY_LEGACY_MIGRATION_DONE, true).apply()
        }
      } catch (failure: Exception) {
        synchronized(lock) { migrationScheduled = false }
      }
    }
  }

  private fun readFromPreferences(context: Context): ZeroStudioThemeSettings {
    val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    return ZeroStudioThemeSettings(
      colorMode = runCatching {
        ZeroStudioColorMode.valueOf(
          prefs.getString(KEY_COLOR_MODE, null) ?: ZeroStudioColorMode.SYSTEM.name
        )
      }.getOrDefault(ZeroStudioColorMode.SYSTEM),
      preset = runCatching {
        ZeroStudioPresetTheme.valueOf(
          prefs.getString(KEY_PRESET, null) ?: ZeroStudioPresetTheme.CLAUDE.name
        )
      }.getOrDefault(ZeroStudioPresetTheme.CLAUDE),
      monet = prefs.getString(KEY_MONET, null)?.let { name ->
        runCatching { ZeroStudioMonetTheme.valueOf(name) }.getOrNull()
      },
      dynamicColor = prefs.getBoolean(KEY_DYNAMIC, false),
      amoledDark = prefs.getBoolean(KEY_AMOLED, false),
      customThemeName = prefs.getString(KEY_CUSTOM_NAME, "").orEmpty(),
      customSeedArgb = if (prefs.contains(KEY_CUSTOM_SEED)) {
        prefs.getLong(KEY_CUSTOM_SEED, 0L)
      } else {
        null
      }
    )
  }
}

@Composable
fun rememberZeroStudioThemeSettings(): ZeroStudioThemeSettings {
  val context = LocalContext.current
  val settings by ZeroStudioThemePreferenceStore.observe(context)
    .collectAsStateWithLifecycle()
  return settings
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

/**
 * Onboarding uses the shared persistent theme mode while intentionally retaining
 * its own fixed purple semantic palette and ambient visual tokens.
 */
@Composable
fun ZeroStudioOnboardingTheme(content: @Composable () -> Unit) {
  val settings = rememberZeroStudioThemeSettings()
  ZeroStudioTheme(
    colorMode = settings.colorMode,
    preset = ZeroStudioPresetTheme.CLAUDE,
    monet = null,
    dynamicColor = false,
    amoledDark = false,
    seedColor = null,
    content = content
  )
}
