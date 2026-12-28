/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Material 3 page scaffold with an independently measured, fixed action dock.
 * The page body scrolls without moving the navigation controls.
 */
@Composable
internal fun OnboardingScrollablePage(
  modifier: Modifier = Modifier,
  contentPadding: PaddingValues = PaddingValues(top = 8.dp, bottom = 8.dp),
  footer: @Composable () -> Unit,
  content: @Composable ColumnScope.() -> Unit
) {
  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onSurface,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    bottomBar = footer
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .fillMaxWidth()
        .padding(innerPadding)
        .verticalScroll(rememberScrollState())
        .padding(contentPadding),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      content = content
    )
  }
}
