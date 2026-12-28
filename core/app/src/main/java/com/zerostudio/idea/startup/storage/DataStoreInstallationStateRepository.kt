/*
 * Preferences DataStore implementation for installation state.
 * All writes are serialized atomic DataStore transactions.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.storage

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zerostudio.idea.startup.model.InstallationFailure
import com.zerostudio.idea.startup.model.InstallationIntegrity
import com.zerostudio.idea.startup.model.InstallationPhase
import com.zerostudio.idea.startup.model.InstallationState
import com.zerostudio.idea.startup.model.OnboardingProgress
import java.util.UUID
import com.zerostudio.idea.repository.sdkmanager.StartupStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.installationStateDataStore by preferencesDataStore(
  name = "zerostudio_installation_state"
)

class DataStoreInstallationStateRepository(
  context: Context,
  private val appVersionCode: Long
) : InstallationStateRepository {

  private val storeContext = context.applicationContext
  private val store = storeContext.installationStateDataStore

  override val state: Flow<InstallationState> = store.data.map(::decode)

  override suspend fun initializeIfAbsent(): InstallationState {
    val existing = state.first()
    if (existing.installationId.isNotBlank()) return existing

    val legacySetupCompleted = withContext(Dispatchers.IO) {
      runCatching { StartupStateStore.isSetupComplete(storeContext) }.getOrDefault(false)
    }
    store.edit { preferences ->
      if (preferences[Keys.INSTALLATION_ID].isNullOrBlank()) {
        val now = System.currentTimeMillis()
        preferences[Keys.SCHEMA_VERSION] = InstallationState.CURRENT_SCHEMA_VERSION
        preferences[Keys.INSTALLATION_ID] = UUID.randomUUID().toString()
        preferences[Keys.PHASE] = if (legacySetupCompleted) {
          InstallationPhase.ONBOARDING_COMPLETED.name
        } else {
          InstallationPhase.ONBOARDING_REQUIRED.name
        }
        preferences[Keys.APP_VERSION_CODE] = appVersionCode
        preferences[Keys.UPDATED_AT] = now
        preferences[Keys.WORKFLOW_VERSION] = 1
        if (legacySetupCompleted) {
          preferences[Keys.INTEGRITY_METADATA_VALID] = true
          preferences[Keys.INTEGRITY_COMPONENTS_VALID] = true
          preferences[Keys.COMPLETED_AT] = now
          preferences[Keys.COMPLETED_STEPS] = "legacy_migration"
          preferences[Keys.REQUIRED_STEPS] = "legacy_migration"
        }
      }
    }
    return state.first()
  }

  override suspend fun beginOnboarding(
    requiredStepIds: Set<String>,
    workflowVersion: Int
  ): InstallationState {
    store.edit { preferences ->
      val now = System.currentTimeMillis()
      preferences[Keys.PHASE] = InstallationPhase.ONBOARDING_IN_PROGRESS.name
      preferences[Keys.REQUIRED_STEPS] = encodeSet(requiredStepIds)
      preferences[Keys.WORKFLOW_VERSION] = workflowVersion
      preferences[Keys.UPDATED_AT] = now
      preferences[Keys.APP_VERSION_CODE] = appVersionCode
    }
    return state.first()
  }

  override suspend fun updateOnboardingProgress(progress: OnboardingProgress): InstallationState {
    store.edit { preferences ->
      if (preferences[Keys.PHASE] == InstallationPhase.ONBOARDING_COMPLETED.name) return@edit
      preferences[Keys.PHASE] = InstallationPhase.ONBOARDING_IN_PROGRESS.name
      preferences[Keys.CURRENT_STEP] = progress.currentStepId.orEmpty()
      preferences[Keys.COMPLETED_STEPS] = encodeSet(progress.completedStepIds)
      preferences[Keys.REQUIRED_STEPS] = encodeSet(progress.requiredStepIds)
      preferences[Keys.WORKFLOW_VERSION] = progress.workflowVersion
      preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
    }
    return state.first()
  }

  override suspend fun recordOnboardingStep(
    currentStepId: String,
    completedStepId: String?
  ): InstallationState {
    store.edit { preferences ->
      if (preferences[Keys.PHASE] == InstallationPhase.ONBOARDING_COMPLETED.name) return@edit
      val completed = decodeSet(preferences[Keys.COMPLETED_STEPS].orEmpty()).toMutableSet()
      completedStepId?.trim()?.takeIf(String::isNotEmpty)?.let(completed::add)
      preferences[Keys.PHASE] = InstallationPhase.ONBOARDING_IN_PROGRESS.name
      preferences[Keys.CURRENT_STEP] = currentStepId
      preferences[Keys.COMPLETED_STEPS] = encodeSet(completed)
      preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
      preferences[Keys.APP_VERSION_CODE] = appVersionCode
    }
    return state.first()
  }

  override suspend fun markOnboardingInterrupted(
    failure: InstallationFailure
  ): InstallationState {
    store.edit { preferences ->
      preferences[Keys.PHASE] = InstallationPhase.ONBOARDING_INTERRUPTED.name
      writeFailure(preferences, failure)
      preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
    }
    return state.first()
  }

  override suspend fun completeOnboarding(integrity: InstallationIntegrity): Boolean {
    var completed = false
    store.edit { preferences ->
      val required = decodeSet(preferences[Keys.REQUIRED_STEPS].orEmpty())
      val done = decodeSet(preferences[Keys.COMPLETED_STEPS].orEmpty())
      val hasRequiredSteps = required.isNotEmpty() && done.containsAll(required)
      if (hasRequiredSteps && integrity.isValid) {
        val now = System.currentTimeMillis()
        preferences[Keys.PHASE] = InstallationPhase.ONBOARDING_COMPLETED.name
        preferences[Keys.INTEGRITY_METADATA_VALID] = integrity.metadataValid
        preferences[Keys.INTEGRITY_COMPONENTS_VALID] = integrity.requiredComponentsRegistered
        preferences[Keys.INTEGRITY_VERSION] = integrity.integrityVersion
        preferences[Keys.COMPLETED_AT] = now
        preferences[Keys.UPDATED_AT] = now
        preferences[Keys.APP_VERSION_CODE] = appVersionCode
        preferences.remove(Keys.FAILURE_CODE)
        preferences.remove(Keys.FAILURE_MESSAGE)
        preferences.remove(Keys.FAILURE_STEP)
        preferences.remove(Keys.FAILURE_AT)
        completed = true
      }
    }
    return completed
  }

  override suspend fun markRecoveryRequired(
    failure: InstallationFailure
  ): InstallationState {
    store.edit { preferences ->
      preferences[Keys.PHASE] = InstallationPhase.RECOVERY_REQUIRED.name
      writeFailure(preferences, failure)
      preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
    }
    return state.first()
  }

  private fun writeFailure(
    preferences: androidx.datastore.preferences.core.MutablePreferences,
    failure: InstallationFailure
  ) {
    preferences[Keys.FAILURE_CODE] = failure.code
    preferences[Keys.FAILURE_MESSAGE] = failure.message
    preferences[Keys.FAILURE_STEP] = failure.failedStepId.orEmpty()
    preferences[Keys.FAILURE_AT] = failure.occurredAtEpochMillis
  }

  private fun decode(preferences: Preferences): InstallationState {
    val phase = runCatching {
      InstallationPhase.valueOf(preferences[Keys.PHASE] ?: InstallationPhase.NOT_INITIALIZED.name)
    }.getOrDefault(InstallationPhase.RECOVERY_REQUIRED)
    val failureCode = preferences[Keys.FAILURE_CODE]
    val failure = failureCode?.let {
      InstallationFailure(
        code = it,
        message = preferences[Keys.FAILURE_MESSAGE].orEmpty(),
        failedStepId = preferences[Keys.FAILURE_STEP]?.takeIf(String::isNotBlank),
        occurredAtEpochMillis = preferences[Keys.FAILURE_AT] ?: 0L
      )
    }
    return InstallationState(
      schemaVersion = preferences[Keys.SCHEMA_VERSION] ?: 0,
      installationId = preferences[Keys.INSTALLATION_ID].orEmpty(),
      phase = phase,
      onboarding = OnboardingProgress(
        currentStepId = preferences[Keys.CURRENT_STEP]?.takeIf(String::isNotBlank),
        completedStepIds = decodeSet(preferences[Keys.COMPLETED_STEPS].orEmpty()),
        requiredStepIds = decodeSet(preferences[Keys.REQUIRED_STEPS].orEmpty()),
        workflowVersion = preferences[Keys.WORKFLOW_VERSION] ?: 1,
        completedAtEpochMillis = preferences[Keys.COMPLETED_AT]
      ),
      integrity = InstallationIntegrity(
        metadataValid = preferences[Keys.INTEGRITY_METADATA_VALID] ?: false,
        requiredComponentsRegistered = preferences[Keys.INTEGRITY_COMPONENTS_VALID] ?: false,
        integrityVersion = preferences[Keys.INTEGRITY_VERSION] ?: 1
      ),
      lastFailure = failure,
      appVersionCode = preferences[Keys.APP_VERSION_CODE] ?: 0L,
      updatedAtEpochMillis = preferences[Keys.UPDATED_AT] ?: 0L
    )
  }

  private fun encodeSet(values: Set<String>): String =
    values.asSequence().map(String::trim).filter(String::isNotEmpty).sorted().joinToString("\n")

  private fun decodeSet(value: String): Set<String> =
    value.lineSequence().map(String::trim).filter(String::isNotEmpty).toSet()

  private object Keys {
    val SCHEMA_VERSION = intPreferencesKey("schema_version")
    val INSTALLATION_ID = stringPreferencesKey("installation_id")
    val PHASE = stringPreferencesKey("phase")
    val CURRENT_STEP = stringPreferencesKey("current_step")
    val COMPLETED_STEPS = stringPreferencesKey("completed_steps")
    val REQUIRED_STEPS = stringPreferencesKey("required_steps")
    val WORKFLOW_VERSION = intPreferencesKey("workflow_version")
    val INTEGRITY_METADATA_VALID = booleanPreferencesKey("integrity_metadata_valid")
    val INTEGRITY_COMPONENTS_VALID = booleanPreferencesKey("integrity_components_valid")
    val INTEGRITY_VERSION = intPreferencesKey("integrity_version")
    val FAILURE_CODE = stringPreferencesKey("failure_code")
    val FAILURE_MESSAGE = stringPreferencesKey("failure_message")
    val FAILURE_STEP = stringPreferencesKey("failure_step")
    val FAILURE_AT = longPreferencesKey("failure_at")
    val APP_VERSION_CODE = longPreferencesKey("app_version_code")
    val UPDATED_AT = longPreferencesKey("updated_at")
    val COMPLETED_AT = longPreferencesKey("completed_at")
  }
}
