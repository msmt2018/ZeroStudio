/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.zerostudio.idea.app.EdgeToEdgeIDEActivity
import com.zerostudio.idea.ui.settings.SettingsScreen

/** Settings is a single Compose destination; About is hosted by its internal navigation. */
class PreferencesActivity : EdgeToEdgeIDEActivity() {
  override fun bindLayout(): View =
    ComposeView(this).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
      setContent { SettingsScreen() }
    }
}
