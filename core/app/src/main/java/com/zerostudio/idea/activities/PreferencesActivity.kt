/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.zerostudio.idea.preferences.IDEPreferences
import com.zerostudio.idea.preferences.addRootPreferences
import com.zerostudio.idea.ui.settings.SettingsNavigationHost
import com.zerostudio.idea.ui.theme.ZeroStudioIDETheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class PreferencesActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    if (IDEPreferences.children.isEmpty()) {
      IDEPreferences.addRootPreferences()
    }

    setContent {
      ZeroStudioIDETheme {
        SettingsNavigationHost(onExit = { finish() })
      }
    }
  }
}
