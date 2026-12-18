/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.ui.onboarding.OnboardingFlowScreen
import com.zerostudio.idea.viewmodel.onboarding.OnboardingHostViewModel
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class OnboardingActivity : ComponentActivity() {

  private val setupViewModel: ToolchainInstallViewModel by viewModels()
  private val terminalViewModel: TerminalInitializationViewModel by viewModels()
  private val hostViewModel: OnboardingHostViewModel by viewModels()

  private var navigatedToMain = false
  private var firstResume = true

  companion object {
    const val EXTRA_SHOW_ENVIRONMENT_SETUP = "startup.show_environment_setup"
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    TerminalRuntimeBootstrap.attach(this)
    hostViewModel.validateDeviceAndInstallLocation()

    setContent {
      val hostState by hostViewModel.uiState.collectAsStateWithLifecycle()
      LaunchedEffect(hostState.navigateToMain) {
        if (hostState.navigateToMain) navigateToMain()
      }
      OnboardingFlowScreen(
        setupViewModel = setupViewModel,
        terminalViewModel = terminalViewModel,
        hostState = hostState,
        onFinish = hostViewModel::completeSetup,
        onExit = ::finish,
        onClearCompletionError = hostViewModel::clearCompletionError
      )
    }
  }

  override fun onResume() {
    super.onResume()
    if (firstResume) {
      firstResume = false
    } else {
      hostViewModel.validateAndNavigateIfReady()
    }
  }

  private fun navigateToMain() {
    if (navigatedToMain || isFinishing || isDestroyed) return
    navigatedToMain = true
    startActivity(Intent(this, MainActivity::class.java))
    finish()
  }
}
