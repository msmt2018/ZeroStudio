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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StartupUiState(
  val destination: StartupDestination = StartupDestination.BOOTSTRAPPING,
  val installationState: InstallationState? = null,
  val initializationFailure: String? = null
)

class StartupViewModel(application: Application) : AndroidViewModel(application) {

  private companion object {
    const val ONBOARDING_WORKFLOW_VERSION = 1
    val REQUIRED_ONBOARDING_STEPS = setOf("permissions", "rootfs", "toolchain", "installation")
  }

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
      runCatching {
        val initial = repository.initializeIfAbsent()
        when {
          initial.schemaVersion < InstallationState.CURRENT_SCHEMA_VERSION ->
            repository.migrateSchemaToCurrent()
          initial.schemaVersion > InstallationState.CURRENT_SCHEMA_VERSION ->
            throw IllegalStateException(
              "Installation metadata schema ${initial.schemaVersion} is newer than this app supports"
            )
          else -> initial
        }
      }.onFailure { failure ->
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

  fun resumeOnboardingFromRecovery() {
    viewModelScope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          repository.beginOnboarding(
            requiredStepIds = REQUIRED_ONBOARDING_STEPS,
            workflowVersion = ONBOARDING_WORKFLOW_VERSION
          )
          repository.recordOnboardingStep(currentStepId = "permissions")
        }
      }.onSuccess { installation ->
        _uiState.value = StartupUiState(
          destination = StartupDestinationResolver.resolve(installation),
          installationState = installation
        )
      }.onFailure { failure ->
        _uiState.value = _uiState.value.copy(
          destination = StartupDestination.RECOVERY,
          initializationFailure = failure.message ?: failure::class.java.simpleName
        )
      }
    }
  }

  private fun InstallationState.toDestination(): StartupDestination =
    StartupDestinationResolver.resolve(this)
}
