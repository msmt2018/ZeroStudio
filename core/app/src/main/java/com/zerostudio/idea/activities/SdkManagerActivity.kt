/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import com.zerostudio.idea.app.ComposeBaseActivity
import com.zerostudio.idea.repository.sdkmanager.ui.SdkManagerScreen
import com.zerostudio.idea.repository.sdkmanager.viewmodel.SdkManagerViewModel

/**
 * Compose-native SDK manager host.
 *
 * Window, edge-to-edge, theme, insets, locale and Activity lifecycle are owned by
 * ComposeBaseActivity. The screen contains no Fragment or legacy View host.
 */
class SdkManagerActivity : ComposeBaseActivity() {

  private val sdkManagerViewModel by viewModels<SdkManagerViewModel>()

  @Composable
  override fun ScreenContent() {
    SdkManagerScreen(
      onClose = ::finish,
      viewModel = sdkManagerViewModel,
    )
  }
}
