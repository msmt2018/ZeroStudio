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
import com.zerostudio.idea.startup.model.OnboardingToolchainSelection
import com.zerostudio.idea.onboarding.workflow.OnboardingWorkflowContract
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
    if (existing.schemaVersion > InstallationState.CURRENT_SCHEMA_VERSION) {
      throw IllegalStateException(
        "Installation metadata schema ${existing.schemaVersion} is newer than this app supports"
      )
    }
    if (existing.installationId.isNotBlank()) {
      if (existing.schemaVersion <= InstallationState.CURRENT_SCHEMA_VERSION &&
        existing.appVersionCode != appVersionCode) {
        store.edit { preferences ->
          preferences[Keys.APP_VERSION_CODE] = appVersionCode
          preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
        }
        return state.first()
      }
      return existing
    }

    val partialMetadata =
      existing.schemaVersion > 0 ||
        existing.phase != InstallationPhase.NOT_INITIALIZED ||
        existing.onboarding.currentStepId != null ||
        existing.onboarding.requiredStepIds.isNotEmpty() ||
        existing.onboarding.completedStepIds.isNotEmpty() ||
        existing.onboarding.toolchainSelection != null ||
        existing.integrity.metadataValid ||
        existing.integrity.requiredComponentsRegistered ||
        existing.integrity.integrityVersion != InstallationIntegrity.CURRENT_VERSION ||
        existing.lastFailure != null

    val legacyState = if (partialMetadata) {
      false to false
    } else {
      withContext(Dispatchers.IO) {
        runCatching {
          val completionMarked = StartupStateStore.wasSetupMarkedComplete(storeContext)
          val integrityValid = completionMarked && StartupStateStore.isSetupComplete(storeContext)
          completionMarked to integrityValid
        }.getOrDefault(true to false)
      }
    }
    store.edit { preferences ->
      if (preferences[Keys.INSTALLATION_ID].isNullOrBlank()) {
        val now = System.currentTimeMillis()
        val (completionMarked, legacySetupCompleted) = legacyState
        preferences[Keys.SCHEMA_VERSION] = InstallationState.CURRENT_SCHEMA_VERSION
        preferences[Keys.INSTALLATION_ID] = UUID.randomUUID().toString()
        preferences[Keys.PHASE] = when {
          partialMetadata -> InstallationPhase.RECOVERY_REQUIRED.name
          legacySetupCompleted -> InstallationPhase.ONBOARDING_COMPLETED.name
          completionMarked -> InstallationPhase.RECOVERY_REQUIRED.name
          else -> InstallationPhase.ONBOARDING_REQUIRED.name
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
        } else if (partialMetadata) {
          preferences[Keys.FAILURE_CODE] = "INSTALLATION_METADATA_INCOMPLETE"
          preferences[Keys.FAILURE_MESSAGE] = "安装状态记录不完整，无法安全判断是否已完成引导。"
          preferences[Keys.FAILURE_STEP] = "metadata_migration"
          preferences[Keys.FAILURE_AT] = now
        } else if (completionMarked) {
          preferences[Keys.FAILURE_CODE] = "LEGACY_INSTALLATION_INTEGRITY_FAILED"
          preferences[Keys.FAILURE_MESSAGE] = "旧版安装完成标记存在，但关键 JDK 或 Android SDK 完整性锚点已失效。"
          preferences[Keys.FAILURE_STEP] = "legacy_migration"
          preferences[Keys.FAILURE_AT] = now
        }
      }
    }
    return state.first()
  }

  override suspend fun migrateSchemaToCurrent(): InstallationState {
    store.edit { preferences ->
      val storedVersion = preferences[Keys.SCHEMA_VERSION] ?: 0
      val currentVersion = InstallationState.CURRENT_SCHEMA_VERSION
      if (storedVersion > currentVersion) {
        throw IllegalStateException(
          "Installation metadata schema $storedVersion is newer than supported schema $currentVersion"
        )
      }
      if (storedVersion < currentVersion) {
        val phase = runCatching {
          InstallationPhase.valueOf(
            preferences[Keys.PHASE] ?: InstallationPhase.ONBOARDING_REQUIRED.name
          )
        }.getOrDefault(InstallationPhase.RECOVERY_REQUIRED)
        val integrityValid =
          (preferences[Keys.INTEGRITY_METADATA_VALID] ?: false) &&
            (preferences[Keys.INTEGRITY_COMPONENTS_VALID] ?: false)

        if (phase == InstallationPhase.ONBOARDING_COMPLETED && !integrityValid) {
          preferences[Keys.PHASE] = InstallationPhase.RECOVERY_REQUIRED.name
          preferences[Keys.FAILURE_CODE] = "INSTALLATION_SCHEMA_MIGRATION_INTEGRITY_FAILED"
          preferences[Keys.FAILURE_MESSAGE] =
            "旧版安装状态缺少有效的完整性记录，需要重新验证关键组件。"
          preferences[Keys.FAILURE_STEP] = "schema_migration"
          preferences[Keys.FAILURE_AT] = System.currentTimeMillis()
        }
        preferences[Keys.SCHEMA_VERSION] = currentVersion
        preferences[Keys.INTEGRITY_VERSION] = preferences[Keys.INTEGRITY_VERSION] ?: InstallationIntegrity.CURRENT_VERSION
        preferences[Keys.WORKFLOW_VERSION] = preferences[Keys.WORKFLOW_VERSION] ?: 1
        preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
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
      val previousWorkflowVersion = preferences[Keys.WORKFLOW_VERSION] ?: workflowVersion
      val currentPhase = preferences[Keys.PHASE]
      val recovering = currentPhase == InstallationPhase.RECOVERY_REQUIRED.name ||
        currentPhase == InstallationPhase.MIGRATION_REQUIRED.name
      val restartingCompletedInstallation =
        currentPhase == InstallationPhase.ONBOARDING_COMPLETED.name
      if (previousWorkflowVersion != workflowVersion || recovering || restartingCompletedInstallation) {
        preferences.remove(Keys.CURRENT_STEP)
        preferences.remove(Keys.COMPLETED_STEPS)
        preferences.remove(Keys.COMPLETED_AT)
      }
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
      progress.toolchainSelection?.let { writeToolchainSelection(preferences, it) }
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

  override suspend fun confirmToolchainSelection(
    selection: OnboardingToolchainSelection
  ): InstallationState {
    store.edit { preferences ->
      if (preferences[Keys.PHASE] == InstallationPhase.ONBOARDING_COMPLETED.name) return@edit
      writeToolchainSelection(preferences, selection)
      val completed = decodeSet(preferences[Keys.COMPLETED_STEPS].orEmpty()).toMutableSet()
      completed.add(OnboardingWorkflowContract.STEP_TOOLCHAIN)
      preferences[Keys.COMPLETED_STEPS] = encodeSet(completed)
      preferences[Keys.CURRENT_STEP] = OnboardingWorkflowContract.STEP_INSTALLATION
      preferences[Keys.PHASE] = InstallationPhase.ONBOARDING_IN_PROGRESS.name
      preferences[Keys.UPDATED_AT] = System.currentTimeMillis()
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

  private fun writeToolchainSelection(
    preferences: androidx.datastore.preferences.core.MutablePreferences,
    selection: OnboardingToolchainSelection
  ) {
    preferences[Keys.TOOLCHAIN_JDK] = selection.jdkVersion
    preferences[Keys.TOOLCHAIN_SDK_API] = selection.sdkApi
    preferences[Keys.TOOLCHAIN_BUILD_TOOLS] = selection.buildTools
    preferences[Keys.TOOLCHAIN_NDK] = selection.ndkRevision
    preferences[Keys.TOOLCHAIN_CMAKE] = selection.cmakeRevision
    preferences[Keys.TOOLCHAIN_GIT] = selection.installGit
    preferences[Keys.TOOLCHAIN_SSH] = selection.installSsh
    preferences[Keys.TOOLCHAIN_NDK_FIX] = selection.applyNdkFix
    preferences[Keys.TOOLCHAIN_CMAKE_PATCH] = selection.applyCmakePatch
  }

  private fun decodeToolchainSelection(preferences: Preferences): OnboardingToolchainSelection? {
    val jdkVersion = preferences[Keys.TOOLCHAIN_JDK] ?: return null
    val sdkApi = preferences[Keys.TOOLCHAIN_SDK_API] ?: return null
    return OnboardingToolchainSelection(
      jdkVersion = jdkVersion,
      sdkApi = sdkApi,
      buildTools = preferences[Keys.TOOLCHAIN_BUILD_TOOLS].orEmpty(),
      ndkRevision = preferences[Keys.TOOLCHAIN_NDK].orEmpty(),
      cmakeRevision = preferences[Keys.TOOLCHAIN_CMAKE].orEmpty(),
      installGit = preferences[Keys.TOOLCHAIN_GIT] ?: true,
      installSsh = preferences[Keys.TOOLCHAIN_SSH] ?: true,
      applyNdkFix = preferences[Keys.TOOLCHAIN_NDK_FIX] ?: false,
      applyCmakePatch = preferences[Keys.TOOLCHAIN_CMAKE_PATCH] ?: false
    )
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
        completedAtEpochMillis = preferences[Keys.COMPLETED_AT],
        toolchainSelection = decodeToolchainSelection(preferences)
      ),
      integrity = InstallationIntegrity(
        metadataValid = preferences[Keys.INTEGRITY_METADATA_VALID] ?: false,
        requiredComponentsRegistered = preferences[Keys.INTEGRITY_COMPONENTS_VALID] ?: false,
        integrityVersion = preferences[Keys.INTEGRITY_VERSION] ?: InstallationIntegrity.CURRENT_VERSION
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
    val TOOLCHAIN_JDK = stringPreferencesKey("toolchain_jdk")
    val TOOLCHAIN_SDK_API = stringPreferencesKey("toolchain_sdk_api")
    val TOOLCHAIN_BUILD_TOOLS = stringPreferencesKey("toolchain_build_tools")
    val TOOLCHAIN_NDK = stringPreferencesKey("toolchain_ndk")
    val TOOLCHAIN_CMAKE = stringPreferencesKey("toolchain_cmake")
    val TOOLCHAIN_GIT = booleanPreferencesKey("toolchain_git")
    val TOOLCHAIN_SSH = booleanPreferencesKey("toolchain_ssh")
    val TOOLCHAIN_NDK_FIX = booleanPreferencesKey("toolchain_ndk_fix")
    val TOOLCHAIN_CMAKE_PATCH = booleanPreferencesKey("toolchain_cmake_patch")
  }
}
