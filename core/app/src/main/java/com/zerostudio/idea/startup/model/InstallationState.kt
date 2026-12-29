/*
 * ZeroStudio installation and onboarding state contracts.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.model

data class InstallationState(
  val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
  val installationId: String = "",
  val phase: InstallationPhase = InstallationPhase.NOT_INITIALIZED,
  val onboarding: OnboardingProgress = OnboardingProgress(),
  val integrity: InstallationIntegrity = InstallationIntegrity(),
  val lastFailure: InstallationFailure? = null,
  val appVersionCode: Long = 0L,
  val updatedAtEpochMillis: Long = 0L
) {
  companion object {
    const val CURRENT_SCHEMA_VERSION = 1
  }
}

enum class InstallationPhase {
  NOT_INITIALIZED,
  ONBOARDING_REQUIRED,
  ONBOARDING_IN_PROGRESS,
  ONBOARDING_INTERRUPTED,
  ONBOARDING_COMPLETED,
  RECOVERY_REQUIRED,
  MIGRATION_REQUIRED
}

data class OnboardingProgress(
  val currentStepId: String? = null,
  val completedStepIds: Set<String> = emptySet(),
  val requiredStepIds: Set<String> = emptySet(),
  val workflowVersion: Int = 1,
  val completedAtEpochMillis: Long? = null,
  val toolchainSelection: OnboardingToolchainSelection? = null
)

data class InstallationIntegrity(
  val metadataValid: Boolean = false,
  val requiredComponentsRegistered: Boolean = false,
  val integrityVersion: Int = CURRENT_VERSION
) {
  val isValid: Boolean
    get() = metadataValid &&
      requiredComponentsRegistered &&
      integrityVersion == CURRENT_VERSION

  companion object {
    const val CURRENT_VERSION = 1
  }
}

data class InstallationFailure(
  val code: String,
  val message: String,
  val failedStepId: String?,
  val occurredAtEpochMillis: Long
)

data class OnboardingToolchainSelection(
  val jdkVersion: String,
  val sdkApi: String,
  val buildTools: String,
  val ndkRevision: String,
  val cmakeRevision: String,
  val installGit: Boolean,
  val installSsh: Boolean,
  val applyNdkFix: Boolean,
  val applyCmakePatch: Boolean
)
