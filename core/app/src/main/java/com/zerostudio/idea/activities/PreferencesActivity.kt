/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.os.Bundle
import androidx.compose.runtime.Composable
import com.zerostudio.idea.app.ComposeBaseActivity
import com.zerostudio.idea.preferences.IDEPreferences
import com.zerostudio.idea.preferences.addRootPreferences
import com.zerostudio.idea.ui.settings.SettingsNavigationHost
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class PreferencesActivity : ComposeBaseActivity() {

  override fun onComposeHostCreated(savedInstanceState: Bundle?) {
    if (IDEPreferences.children.isEmpty()) {
      IDEPreferences.addRootPreferences()
    }
  }

  @Composable
  override fun ScreenContent() {
    SettingsNavigationHost(onExit = { finish() })
  }
}
