/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.components.rememberZeroStudioHazeState
import com.zerostudio.idea.app.ComposeActivitySpecialAccessCoordinator
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioContentWidth
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioOnboardingTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemePreferenceStore
import com.zerostudio.idea.common.compose.theme.rememberZeroStudioThemeSettings
import com.zerostudio.idea.viewmodel.onboarding.OnboardingHostUiState
import com.zerostudio.idea.startup.model.OnboardingToolchainSelection
import com.zerostudio.idea.onboarding.workflow.OnboardingWorkflowContract
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@Composable
fun OnboardingFlowScreen(
  setupViewModel: ToolchainInstallViewModel,
  terminalViewModel: TerminalInitializationViewModel,
  hostState: OnboardingHostUiState,
  onFinish: () -> Unit,
  onExit: () -> Unit,
  onClearCompletionError: () -> Unit,
  onStepChanged: (String) -> Unit,
  onStepCompleted: (String) -> Unit,
  onToolchainOptionsConfirmed: suspend (ToolchainInstallOptions) -> Boolean,
  specialAccess: ComposeActivitySpecialAccessCoordinator,
) {
  val context = LocalContext.current
  val themeSettings = rememberZeroStudioThemeSettings()
  val initialPage = OnboardingWorkflowContract.pageForStep(hostState.currentStepId)
  val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 5 })
  LaunchedEffect(initialPage) {
    if (pagerState.currentPage != initialPage) {
      pagerState.scrollToPage(initialPage)
    }
  }
  LaunchedEffect(pagerState.currentPage) {
    val stepId = OnboardingWorkflowContract.stepForPage(pagerState.currentPage)
    onStepChanged(stepId)
  }
  val rootfsState by terminalViewModel.uiState.collectAsStateWithLifecycle()
  val sdkmanError by setupViewModel.sdkmanError.collectAsStateWithLifecycle()
  val rootfsDistro = terminalViewModel.distros.firstOrNull { it.id == rootfsState.selectedDistroId }
  val rootfsSummary = rootfsDistro?.let { distro ->
    "${rootfsState.selectedBackendId} · ${distro.label} ${distro.versionLabel(rootfsState.selectedVersion)}"
  } ?: "尚未选择 Linux Rootfs"
  val hazeState = rememberZeroStudioHazeState()
  val scope = rememberCoroutineScope()
  BackHandler(enabled = pagerState.currentPage > 0) {
    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
  }
  var selectedToolchainOptions by remember {
    mutableStateOf(
      hostState.toolchainSelection?.toToolchainInstallOptions()
        ?: ToolchainInstallOptions(
          jdkVersion = SdkmanJavaCatalog.DEFAULT_IDENTIFIER,
          sdkApi = "35",
          buildTools = "35.0.0",
          ndkRevision = "27.2.12479018",
          cmakeRevision = "3.30.5",
          installGit = true,
          installSsh = true,
          applyNdkFix = false,
          applyCmakePatch = false
        )
    )
  }
  LaunchedEffect(hostState.toolchainSelection) {
    hostState.toolchainSelection?.let { selection ->
      selectedToolchainOptions = selection.toToolchainInstallOptions()
    }
  }
  var telemetryLabel by rememberSaveable { mutableStateOf("Haptic Ready") }
  LaunchedEffect(telemetryLabel) {
    if (telemetryLabel != "Haptic Ready") {
      delay(1500L)
      telemetryLabel = "Haptic Ready"
    }
  }
  var capabilityCaption by rememberSaveable {
    mutableStateOf("轻触上方胶囊体验触觉反馈与环境说明")
  }
  val isDark = when (themeSettings.colorMode) {
    ZeroStudioColorMode.SYSTEM -> isSystemInDarkTheme()
    ZeroStudioColorMode.LIGHT -> false
    ZeroStudioColorMode.DARK -> true
  }

  ZeroStudioOnboardingTheme {
    val blockingError = hostState.blockingError
    if (blockingError != null) {
      OnboardingAmbientBackground(
        pageIndex = pagerState.currentPage,
        darkTheme = isDark,
        hazeState = hazeState
      ) {
        OnboardingBlockingErrorScreen(error = blockingError, onExit = onExit)
      }
    } else {
      OnboardingAmbientBackground(
        pageIndex = pagerState.currentPage,
        darkTheme = isDark,
        hazeState = hazeState
      ) {
        ZeroStudioContentWidth(maxWidth = 448.dp) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .windowInsetsPadding(WindowInsets.systemBars)
              .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            OnboardingHeader(
              stepText = "${(pagerState.currentPage + 1).toString().padStart(2, '0')} / 05",
              hapticLabel = telemetryLabel,
              darkTheme = isDark,
              onThemeToggle = {
                val nextMode = if (isDark) ZeroStudioColorMode.LIGHT else ZeroStudioColorMode.DARK
                ZeroStudioThemePreferenceStore.write(
                  context,
                  themeSettings.copy(colorMode = nextMode)
                )
              },
              onTelemetry = { telemetryLabel = it }
            )

            hostState.warningMessage?.let { warning ->
              LiquidGlassSurface(level = LiquidGlassLevel.WELL, shape = RoundedCornerShape(14.dp)) {
                Text(
                  warning,
                  modifier = Modifier.padding(12.dp),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.tertiary
                )
              }
            }

            HorizontalPager(
              state = pagerState,
              modifier = Modifier.weight(1f),
              userScrollEnabled = false
            ) { page ->
              when (page) {
                0 -> OnboardingWelcomeScreen(
                  activeCapabilityCaption = capabilityCaption,
                  onSelectCapability = { capabilityCaption = it },
                  onTelemetry = { telemetryLabel = it },
                  onNext = { scope.launch { pagerState.animateScrollToPage(1) } }
                )
                1 -> OnboardingPermissionsScreen(
                  onPrevious = { scope.launch { pagerState.animateScrollToPage(0) } },
                  onNext = { onStepCompleted(OnboardingWorkflowContract.STEP_PERMISSIONS); scope.launch { pagerState.animateScrollToPage(2) } },
                  onTelemetry = { telemetryLabel = it },
                  specialAccess = specialAccess
                )
                2 -> OnboardingTerminalScreen(
                  viewModel = terminalViewModel,
                  onPrevious = { scope.launch { pagerState.animateScrollToPage(1) } },
                  onNext = { onStepCompleted(OnboardingWorkflowContract.STEP_ROOTFS); scope.launch { pagerState.animateScrollToPage(3) } },
                  onTelemetry = { telemetryLabel = it }
                )
                3 -> OnboardingToolchainScreen(
                  setupViewModel = setupViewModel,
                  initialOptions = selectedToolchainOptions,
                  errorMessage = sdkmanError,
                  onPrevious = { scope.launch { pagerState.animateScrollToPage(2) } },
                  onNext = { options ->
                    selectedToolchainOptions = options
                    scope.launch {
                      if (onToolchainOptionsConfirmed(options)) {
                        pagerState.animateScrollToPage(4)
                      }
                    }
                  },
                  onTelemetry = { telemetryLabel = it }
                )
                else -> OnboardingInstallScreen(
                  setupViewModel = setupViewModel,
                  options = selectedToolchainOptions,
                  rootfsSummary = rootfsSummary,
                  rootfsReady = rootfsState.rootfsReady,
                  terminalViewModel = terminalViewModel,
                  onPrevious = { scope.launch { pagerState.animateScrollToPage(3) } },
                  onFinish = onFinish,
                  completionError = hostState.completionError,
                  isCompleting = hostState.isCompleting,
                  onClearCompletionError = onClearCompletionError,
                  onTelemetry = { telemetryLabel = it }
                )
              }
            }
          }
        }
      }
    }
  }
}
private fun OnboardingToolchainSelection.toToolchainInstallOptions() =
  ToolchainInstallOptions(
    jdkVersion = jdkVersion,
    sdkApi = sdkApi,
    buildTools = buildTools,
    ndkRevision = ndkRevision,
    cmakeRevision = cmakeRevision,
    installGit = installGit,
    installSsh = installSsh,
    applyNdkFix = applyNdkFix,
    applyCmakePatch = applyCmakePatch
  )
