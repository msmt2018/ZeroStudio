/*
 * Startup destination policy tests.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.bootstrap

import com.zerostudio.idea.startup.model.InstallationIntegrity
import com.zerostudio.idea.startup.model.InstallationPhase
import com.zerostudio.idea.startup.model.InstallationState
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupDestinationResolverTest {

  @Test
  fun uninitializedStateRemainsInBootstrapUntilMetadataIsCreated() {
    assertEquals(
      StartupDestination.BOOTSTRAPPING,
      StartupDestinationResolver.resolve(
        InstallationState(
          schemaVersion = InstallationState.CURRENT_SCHEMA_VERSION,
          phase = InstallationPhase.NOT_INITIALIZED,
        )
      )
    )
  }

  @Test
  fun requiredInProgressAndInterruptedInstallationsReturnToOnboarding() {
    listOf(
      InstallationPhase.ONBOARDING_REQUIRED,
      InstallationPhase.ONBOARDING_IN_PROGRESS,
      InstallationPhase.ONBOARDING_INTERRUPTED,
    ).forEach { phase ->
      assertEquals(
        "Unexpected route for $phase",
        StartupDestination.ONBOARDING,
        StartupDestinationResolver.resolve(state(phase)),
      )
    }
  }

  @Test
  fun completedInstallationWithValidIntegrityOpensIdeHome() {
    assertEquals(
      StartupDestination.IDE_HOME,
      StartupDestinationResolver.resolve(
        state(
          phase = InstallationPhase.ONBOARDING_COMPLETED,
          integrity = InstallationIntegrity(
            metadataValid = true,
            requiredComponentsRegistered = true,
            integrityVersion = InstallationIntegrity.CURRENT_VERSION,
          ),
        )
      )
    )
  }

  @Test
  fun completedInstallationWithInvalidIntegrityFailsClosed() {
    assertEquals(
      StartupDestination.RECOVERY,
      StartupDestinationResolver.resolve(
        state(
          phase = InstallationPhase.ONBOARDING_COMPLETED,
          integrity = InstallationIntegrity(
            metadataValid = true,
            requiredComponentsRegistered = false,
          ),
        )
      )
    )
  }

  @Test
  fun recoveryAndMigrationPhasesHaveDedicatedDestinations() {
    assertEquals(
      StartupDestination.RECOVERY,
      StartupDestinationResolver.resolve(state(InstallationPhase.RECOVERY_REQUIRED)),
    )
    assertEquals(
      StartupDestination.MIGRATION,
      StartupDestinationResolver.resolve(state(InstallationPhase.MIGRATION_REQUIRED)),
    )
  }

  @Test
  fun schemaVersionTakesPrecedenceOverPersistedPhase() {
    assertEquals(
      StartupDestination.MIGRATION,
      StartupDestinationResolver.resolve(
        state(
          phase = InstallationPhase.ONBOARDING_COMPLETED,
          schemaVersion = InstallationState.CURRENT_SCHEMA_VERSION - 1,
          integrity = InstallationIntegrity(true, true),
        )
      )
    )
    assertEquals(
      StartupDestination.RECOVERY,
      StartupDestinationResolver.resolve(
        state(
          phase = InstallationPhase.ONBOARDING_REQUIRED,
          schemaVersion = InstallationState.CURRENT_SCHEMA_VERSION + 1,
        )
      )
    )
  }

  @Test
  fun unsupportedIntegrityVersionRequiresRecovery() {
    assertEquals(
      StartupDestination.RECOVERY,
      StartupDestinationResolver.resolve(
        state(
          phase = InstallationPhase.ONBOARDING_COMPLETED,
          integrity = InstallationIntegrity(
            metadataValid = true,
            requiredComponentsRegistered = true,
            integrityVersion = InstallationIntegrity.CURRENT_VERSION + 1,
          ),
        )
      )
    )
  }

  private fun state(
    phase: InstallationPhase,
    schemaVersion: Int = InstallationState.CURRENT_SCHEMA_VERSION,
    integrity: InstallationIntegrity = InstallationIntegrity(),
  ) = InstallationState(
    schemaVersion = schemaVersion,
    installationId = "test-installation",
    phase = phase,
    integrity = integrity,
  )
}
