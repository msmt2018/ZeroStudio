/*
 * Persistent installation-state repository contract.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.storage

import com.zerostudio.idea.startup.model.InstallationFailure
import com.zerostudio.idea.startup.model.InstallationIntegrity
import com.zerostudio.idea.startup.model.InstallationState
import com.zerostudio.idea.startup.model.OnboardingProgress
import com.zerostudio.idea.startup.model.OnboardingToolchainSelection
import kotlinx.coroutines.flow.Flow

interface InstallationStateRepository {
  val state: Flow<InstallationState>

  suspend fun initializeIfAbsent(): InstallationState

  suspend fun migrateSchemaToCurrent(): InstallationState

  suspend fun beginOnboarding(requiredStepIds: Set<String>, workflowVersion: Int): InstallationState

  suspend fun updateOnboardingProgress(progress: OnboardingProgress): InstallationState

  suspend fun recordOnboardingStep(currentStepId: String, completedStepId: String? = null): InstallationState

  suspend fun confirmToolchainSelection(selection: OnboardingToolchainSelection): InstallationState

  suspend fun markOnboardingInterrupted(failure: InstallationFailure): InstallationState

  suspend fun completeOnboarding(integrity: InstallationIntegrity): Boolean

  suspend fun markRecoveryRequired(failure: InstallationFailure): InstallationState
}
