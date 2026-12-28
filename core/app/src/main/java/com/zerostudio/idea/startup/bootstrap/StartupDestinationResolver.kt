/*
 * Deterministic startup destination policy.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.bootstrap

import com.zerostudio.idea.startup.model.InstallationPhase
import com.zerostudio.idea.startup.model.InstallationState

object StartupDestinationResolver {

  fun resolve(state: InstallationState): StartupDestination {
    if (state.schemaVersion < InstallationState.CURRENT_SCHEMA_VERSION) {
      return StartupDestination.MIGRATION
    }
    if (state.schemaVersion > InstallationState.CURRENT_SCHEMA_VERSION) {
      return StartupDestination.RECOVERY
    }
    return when (state.phase) {
      InstallationPhase.NOT_INITIALIZED -> StartupDestination.BOOTSTRAPPING
      InstallationPhase.ONBOARDING_REQUIRED,
      InstallationPhase.ONBOARDING_IN_PROGRESS,
      InstallationPhase.ONBOARDING_INTERRUPTED -> StartupDestination.ONBOARDING
      InstallationPhase.ONBOARDING_COMPLETED ->
        if (state.integrity.isValid) StartupDestination.IDE_HOME else StartupDestination.RECOVERY
      InstallationPhase.RECOVERY_REQUIRED -> StartupDestination.RECOVERY
      InstallationPhase.MIGRATION_REQUIRED -> StartupDestination.MIGRATION
    }
  }
}
