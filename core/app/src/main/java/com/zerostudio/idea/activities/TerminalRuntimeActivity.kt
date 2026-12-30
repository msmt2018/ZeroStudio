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

  @Composable
  override fun ScreenContent() {
    TerminalProductScreen(onBack = { finish() })
  }
}
