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
  fun incompleteInstallationResumesOnboarding() {
    val state = InstallationState(phase = InstallationPhase.ONBOARDING_INTERRUPTED)
    assertEquals(StartupDestination.ONBOARDING, StartupDestinationResolver.resolve(state))
  }

  @Test
  fun completedInstallationWithValidIntegrityOpensIdeHome() {
    val state = InstallationState(
      phase = InstallationPhase.ONBOARDING_COMPLETED,
      integrity = InstallationIntegrity(
        metadataValid = true,
        requiredComponentsRegistered = true
      )
    )
    assertEquals(StartupDestination.IDE_HOME, StartupDestinationResolver.resolve(state))
  }

  @Test
  fun completedInstallationWithInvalidIntegrityFailsClosed() {
    val state = InstallationState(
      phase = InstallationPhase.ONBOARDING_COMPLETED,
      integrity = InstallationIntegrity(
        metadataValid = true,
        requiredComponentsRegistered = false
      )
    )
    assertEquals(StartupDestination.RECOVERY, StartupDestinationResolver.resolve(state))
  }

  @Test
  fun futureSchemaFailsClosedToRecovery() {
    val state = InstallationState(
      schemaVersion = InstallationState.CURRENT_SCHEMA_VERSION + 1,
      phase = InstallationPhase.ONBOARDING_COMPLETED,
      integrity = InstallationIntegrity(true, true)
    )
    assertEquals(StartupDestination.RECOVERY, StartupDestinationResolver.resolve(state))
  }
  @Test
  fun unsupportedIntegrityVersionRequiresRecovery() {
    val state = InstallationState(
      phase = InstallationPhase.ONBOARDING_COMPLETED,
      integrity = InstallationIntegrity(
        metadataValid = true,
        requiredComponentsRegistered = true,
        integrityVersion = InstallationIntegrity.CURRENT_VERSION + 1
      )
    )
    assertEquals(StartupDestination.RECOVERY, StartupDestinationResolver.resolve(state))
  }

  @Test
  fun olderSchemaRequiresMigration() {
    val state = InstallationState(
      schemaVersion = InstallationState.CURRENT_SCHEMA_VERSION - 1,
      phase = InstallationPhase.ONBOARDING_COMPLETED,
      integrity = InstallationIntegrity(true, true)
    )
    assertEquals(StartupDestination.MIGRATION, StartupDestinationResolver.resolve(state))
  }
}
