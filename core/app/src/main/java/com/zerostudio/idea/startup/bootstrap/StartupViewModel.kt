/*
 * Startup state owner for MainActivity.
 * It performs persistence access asynchronously and exposes a small immutable UI state.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.bootstrap

import android.app.Application
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.startup.model.InstallationPhase
import com.zerostudio.idea.startup.model.InstallationState
import com.zerostudio.idea.startup.integrity.StartupEnvironmentVerifier
import com.zerostudio.idea.onboarding.workflow.OnboardingWorkflowContract
import com.zerostudio.idea.startup.storage.DataStoreInstallationStateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class StartupUiState(
  val destination: StartupDestination = StartupDestination.BOOTSTRAPPING,
  val isChecking: Boolean = true,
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

  private val environmentVerifier = StartupEnvironmentVerifier(application.applicationContext)
  private var skipNextOnboardingVerification = false

  private val _uiState = MutableStateFlow(StartupUiState())
  val uiState: StateFlow<StartupUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      try {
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
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        _uiState.value = StartupUiState(
          destination = StartupDestination.RECOVERY,
          isChecking = false,
          initializationFailure = failure.message ?: failure::class.java.simpleName
        )
        return@launch
      }

      repository.state
        .distinctUntilChangedBy { installation ->
          Triple(installation.schemaVersion, installation.phase, installation.integrity)
        }
        .catch { failure ->
          _uiState.value = StartupUiState(
            destination = StartupDestination.RECOVERY,
            isChecking = false,
            initializationFailure = failure.message ?: failure::class.java.simpleName
          )
        }
        .collect { installation ->
          val destination = installation.toDestination()
          val failureMessage = if (destination == StartupDestination.RECOVERY) {
            installation.lastFailure?.message
          } else {
            null
          }
          val current = _uiState.value
          if (current.destination != destination || current.installationState != installation || current.initializationFailure != failureMessage) {
            _uiState.value = current.copy(
              destination = destination,
              isChecking = false,
              installationState = installation,
              initializationFailure = failureMessage
            )
          }
        }
    }
  }

  fun resumeOnboardingFromRecovery() {
    viewModelScope.launch {
      try {
        val installation = withContext(Dispatchers.IO) {
          repository.beginOnboarding(
            requiredStepIds = OnboardingWorkflowContract.REQUIRED_STEP_IDS,
            workflowVersion = OnboardingWorkflowContract.VERSION
          )
        }
        _uiState.value = StartupUiState(
          destination = StartupDestinationResolver.resolve(installation),
          isChecking = false,
          installationState = installation
        )
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        _uiState.value = _uiState.value.copy(
          destination = StartupDestination.RECOVERY,
          isChecking = false,
          initializationFailure = failure.message ?: failure::class.java.simpleName
        )
      }
    }
  }

  private suspend fun InstallationState.toDestination(): StartupDestination {
    if (phase == InstallationPhase.ONBOARDING_IN_PROGRESS && skipNextOnboardingVerification) {
      skipNextOnboardingVerification = false
      return StartupDestination.ONBOARDING
    }

    val metadataDestination = StartupDestinationResolver.resolve(this)
    if (
      metadataDestination == StartupDestination.MIGRATION ||
      schemaVersion > InstallationState.CURRENT_SCHEMA_VERSION
    ) {
      return metadataDestination
    }

    val environment = withTimeoutOrNull(STARTUP_CHECK_TIMEOUT_MILLIS) {
      environmentVerifier.verify()
    }
    if (environment?.isReady == true) return StartupDestination.IDE_HOME

    Log.w(
      TAG,
      "Startup prerequisites are missing: ${environment?.failureReason ?: "startup verification timed out"}",
    )
    if (
      phase == InstallationPhase.ONBOARDING_COMPLETED ||
      phase == InstallationPhase.RECOVERY_REQUIRED
    ) {
      try {
        skipNextOnboardingVerification = true
        withContext(Dispatchers.IO) {
          repository.beginOnboarding(
            requiredStepIds = OnboardingWorkflowContract.REQUIRED_STEP_IDS,
            workflowVersion = OnboardingWorkflowContract.VERSION
          )
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        skipNextOnboardingVerification = false
        Log.e(TAG, "Unable to restart onboarding after startup verification failed", failure)
        return StartupDestination.RECOVERY
      }
    }
    return StartupDestination.ONBOARDING
  }

  private companion object {
    const val TAG = "StartupViewModel"
    const val STARTUP_CHECK_TIMEOUT_MILLIS = 30_000L
  }
}
