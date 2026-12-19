/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.theme

import androidx.compose.runtime.Composable
import com.zerostudio.idea.common.compose.theme.ZeroStudioAppTheme

/**
 * Compatibility entry point for existing Compose hosts.
 *
 * The active theme source is the Compose-only preference store in core/common.
 * This wrapper intentionally does not read IDETheme, IThemeManager or AppCompat night mode.
 */
@Composable
fun ZeroStudioIDETheme(content: @Composable () -> Unit) {
  ZeroStudioAppTheme(content)
}
