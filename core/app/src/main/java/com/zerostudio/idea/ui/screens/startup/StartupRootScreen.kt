/*
 * State-driven application root destination host.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.startup

import androidx.compose.runtime.Composable
import com.zerostudio.idea.startup.bootstrap.StartupDestination

/**
 * Keeps application bootstrap routing separate from feature navigation.
 * Feature navigation stacks must never decide whether installation is complete.
 */
@Composable
fun StartupRootScreen(
  destination: StartupDestination,
  loading: @Composable () -> Unit,
  onboarding: @Composable () -> Unit,
  ideHome: @Composable () -> Unit,
  recovery: @Composable () -> Unit,
  migration: @Composable () -> Unit
) {
  when (destination) {
    StartupDestination.BOOTSTRAPPING -> loading()
    StartupDestination.ONBOARDING -> onboarding()
    StartupDestination.IDE_HOME -> ideHome()
    StartupDestination.RECOVERY -> recovery()
    StartupDestination.MIGRATION -> migration()
  }
}
