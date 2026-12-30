/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.legacy.theme

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import com.zerostudio.idea.ui.themes.old.IDETheme
import com.zerostudio.idea.ui.themes.old.IThemeManager

/**
 * Compatibility boundary for AppCompat's process-wide night-mode runtime.
 *
 * Compose screens must read/write ZeroStudioThemePreferenceStore instead. This bridge exists only
 * while legacy AppCompat Activities and preference screens remain in the application.
 */
object LegacyThemeRuntime {
  /** Initializes the remaining AppCompat compatibility runtime at application startup. */
  fun initialize(application: Application) {
    applyNightMode(GeneralPreferences.uiMode)
    if (IThemeManager.getInstance().getCurrentTheme() == IDETheme.MATERIAL_YOU) {
      DynamicColors.applyToActivitiesIfAvailable(application)
    }
  }

  fun currentNightMode(): Int = AppCompatDelegate.getDefaultNightMode()

  fun applyNightMode(mode: Int) {
    if (AppCompatDelegate.getDefaultNightMode() != mode) {
      AppCompatDelegate.setDefaultNightMode(mode)
    }
  }
}
