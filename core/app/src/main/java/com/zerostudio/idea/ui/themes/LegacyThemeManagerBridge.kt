/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.themes

import android.app.Activity
import com.google.auto.service.AutoService
import com.zerostudio.idea.preferences.internal.GeneralPreferences

/**
 * Runtime compatibility provider for old View-based activities.
 *
 * Compose screens must use ZeroStudioAppTheme and ZeroStudioThemePreferenceStore.
 * The previous AppCompat theme application implementation is archived at
 * core/common/old/themes/LegacyThemeManagerBridge.kt and is intentionally not
 * part of the Compose UI path.
 */
@AutoService(IThemeManager::class)
class LegacyThemeManagerBridge : IThemeManager {
  override fun applyTheme(activity: Activity) = Unit

  override fun getCurrentTheme(): IDETheme =
    IDETheme.safeValueOf(GeneralPreferences.selectedTheme)
}
