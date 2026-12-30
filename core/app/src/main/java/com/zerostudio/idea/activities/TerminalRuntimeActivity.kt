/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import androidx.compose.runtime.Composable
import com.zerostudio.idea.app.ComposeBaseActivity
import com.zerostudio.idea.terminal.ui.TerminalProductScreen

/**
 * Host entry point for the terminal product.
 *
 * Activity lifecycle and the global Compose theme are owned by ComposeBaseActivity;
 * Linux processes remain owned by Terminal Runtime.
 */
class TerminalRuntimeActivity : ComposeBaseActivity() {

  private val startSessionAfterOnboarding: Boolean
    get() = intent.getBooleanExtra(EXTRA_START_SESSION_AFTER_ONBOARDING, false)

  @Composable
  override fun ScreenContent() {
    TerminalProductScreen(
      onBack = { finish() },
      autoStartSession = startSessionAfterOnboarding,
    )
  }

  companion object {
    const val EXTRA_START_SESSION_AFTER_ONBOARDING =
      "com.zerostudio.idea.extra.START_SESSION_AFTER_ONBOARDING"
  }
}
