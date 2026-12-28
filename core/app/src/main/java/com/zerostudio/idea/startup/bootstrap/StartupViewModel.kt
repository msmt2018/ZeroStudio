/*
 * Startup state owner for MainActivity.
 * It performs persistence access asynchronously and exposes a small immutable UI state.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.bootstrap

import android.app.Application
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.startup.model.InstallationPhase
import com.zerostudio.idea.startup.model.InstallationState
import com.zerostudio.idea.startup.storage.DataStoreInstallationStateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

data class StartupUiState(
  val destination: StartupDestination = StartupDestination.BOOTSTRAPPING,
  val installationState: InstallationState? = null,
  val initializationFailure: String? = null
)

class StartupViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = DataStoreInstallationStateRepository(
    context = application.applicationContext,
    appVersionCode = runCatching {
      val info = application.packageManager.getPackageInfo(application.packageName, 0)
      PackageInfoCompat.getLongVersionCode(info)
    }.getOrDefault(0L)
  )

  private val _uiState = MutableStateFlow(StartupUiState())
  val uiState: StateFlow<StartupUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      runCatching { repository.initializeIfAbsent() }
        .onFailure { failure ->
          _uiState.value = StartupUiState(
            destination = StartupDestination.RECOVERY,
            initializationFailure = failure.message ?: failure::class.java.simpleName
          )
          return@launch
        }

      repository.state
        .catch { failure ->
          _uiState.value = StartupUiState(
            destination = StartupDestination.RECOVERY,
            initializationFailure = failure.message ?: failure::class.java.simpleName
          )
        }
        .collect { installation ->
          _uiState.value = StartupUiState(
            destination = installation.toDestination(),
            installationState = installation
          )
        }
    }
  }

  private fun InstallationState.toDestination(): StartupDestination {
    if (schemaVersion != InstallationState.CURRENT_SCHEMA_VERSION) {
      return StartupDestination.MIGRATION
    }
    return when (phase) {
      InstallationPhase.NOT_INITIALIZED -> StartupDestination.BOOTSTRAPPING
      InstallationPhase.ONBOARDING_REQUIRED,
      InstallationPhase.ONBOARDING_IN_PROGRESS,
      InstallationPhase.ONBOARDING_INTERRUPTED -> StartupDestination.ONBOARDING
      InstallationPhase.ONBOARDING_COMPLETED ->
        if (integrity.isValid) StartupDestination.IDE_HOME else StartupDestination.RECOVERY
      InstallationPhase.RECOVERY_REQUIRED -> StartupDestination.RECOVERY
      InstallationPhase.MIGRATION_REQUIRED -> StartupDestination.MIGRATION
    }
  }
}
