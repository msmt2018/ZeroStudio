/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.viewmodel.onboarding

import android.Manifest
import android.app.Application
import android.util.Log
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.R
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.preferences.internal.prefManager
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.StartupStateStore
import com.zerostudio.idea.startup.model.InstallationFailure
import com.zerostudio.idea.startup.model.InstallationIntegrity
import com.zerostudio.idea.startup.model.InstallationPhase
import com.zerostudio.idea.startup.model.OnboardingToolchainSelection
import com.zerostudio.idea.onboarding.workflow.OnboardingWorkflowContract
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.startup.storage.DataStoreInstallationStateRepository
import com.zerostudio.idea.startup.integrity.StartupEnvironmentVerifier
import kotlinx.coroutines.flow.first
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import me.zerostudio.rootfscatalog.RootfsCatalog
import me.zerostudio.rootfscatalog.catalog.RootfsArchiveResolver
import com.zerostudio.idea.terminal.shared.android.PackageUtils
import com.zerostudio.idea.terminal.shared.markdown.MarkdownUtils
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OnboardingBlockingError(
  val title: String,
  val message: String
)

data class OnboardingHostUiState(
  val blockingError: OnboardingBlockingError? = null,
  val completionError: String? = null,
  val warningMessage: String? = null,
  val isCompleting: Boolean = false,
  val navigateToMain: Boolean = false,
  val currentStepId: String? = null,
  val toolchainSelection: OnboardingToolchainSelection? = null
)

/**
 * Owns onboarding validation and completion. The Activity only attaches the
 * Terminal runtime, hosts Compose, forwards lifecycle events and navigates.
 */
class OnboardingHostViewModel(application: Application) : AndroidViewModel(application) {

  private val appContext = application.applicationContext
  private val installationRepository = DataStoreInstallationStateRepository(
    appContext,
    runCatching {
      PackageInfoCompat.getLongVersionCode(
        application.packageManager.getPackageInfo(application.packageName, 0)
      )
    }.getOrDefault(0L)
  )
  private val _uiState = MutableStateFlow(OnboardingHostUiState())
  private var validationJob: Job? = null
  val uiState: StateFlow<OnboardingHostUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val installation = installationRepository.initializeIfAbsent()
        val activeInstallation = if (installation.phase != InstallationPhase.ONBOARDING_COMPLETED) {
          installationRepository.beginOnboarding(
            requiredStepIds = OnboardingWorkflowContract.REQUIRED_STEP_IDS,
            workflowVersion = OnboardingWorkflowContract.VERSION
          )
        } else {
          installation
        }
        _uiState.update {
          it.copy(
            currentStepId = activeInstallation.onboarding.currentStepId,
            toolchainSelection = activeInstallation.onboarding.toolchainSelection,
            completionError = activeInstallation.lastFailure?.message
          )
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        Log.e(TAG, "Unable to initialize onboarding state", failure)
        _uiState.update {
          it.copy(
            completionError = failure.message ?: "无法读取安装状态，请进入恢复流程重试。"
          )
        }
      }
    }
    validateDeviceAndInstallLocation()
  }

  fun validateDeviceAndInstallLocation() {
    viewModelScope.launch(Dispatchers.IO) {
      val error = resolveBlockingError()
      val warning = resolveArchitectureWarning()
      _uiState.update { it.copy(blockingError = error, warningMessage = warning) }
    }
  }

  fun validateAndNavigateIfReady() {
    if (
      _uiState.value.navigateToMain ||
      _uiState.value.isCompleting ||
      _uiState.value.blockingError != null ||
      validationJob?.isActive == true
    ) return

    validationJob = viewModelScope.launch {
      val ready = runCatchingCancellable {
        checkAllPermissionsGranted() && verifySetupReady()
      }.onFailure { Log.e(TAG, "Unable to validate onboarding readiness", it) }
        .getOrDefault(false)
      if (!ready) return@launch
      val persisted = persistCompletedInstallationSafely()
      if (persisted) {
        _uiState.update { it.copy(navigateToMain = true) }
      } else {
        _uiState.update {
          it.copy(completionError = "环境已就绪，但无法持久化安装完成状态。请重试。")
        }
      }
    }
  }

  fun completeSetup() {
    if (_uiState.value.isCompleting || _uiState.value.navigateToMain) return
    _uiState.update { it.copy(isCompleting = true, completionError = null) }
    viewModelScope.launch {
      val error = runCatchingCancellable {
        when {
          !checkAllPermissionsGranted() -> "请完成全部系统权限授权。"
          !verifySetupReady() -> "RootFS、SDKMAN JDK 或 Android SDK 工具链尚未通过完整校验。"
          else -> null
        }
      }.onFailure { Log.e(TAG, "Onboarding completion validation failed", it) }
        .getOrElse { it.message ?: "安装环境校验发生异常，请检查日志后重试。" }

      if (error != null) {
        persistOnboardingFailure("ONBOARDING_VALIDATION_FAILED", error)
        _uiState.update { it.copy(isCompleting = false, completionError = error) }
        return@launch
      }

      val persisted = persistCompletedInstallationSafely()
      if (!persisted) {
        val message = "无法保存环境完成状态，请检查 JDK 与 Android SDK。"
        persistOnboardingFailure("ONBOARDING_COMMIT_FAILED", message)
        _uiState.update {
          it.copy(isCompleting = false, completionError = message)
        }
        return@launch
      }
      _uiState.update { it.copy(isCompleting = false, completionError = null, navigateToMain = true) }
    }
  }

  private suspend fun persistOnboardingFailure(code: String, message: String) {
    runCatchingCancellable {
      withContext(Dispatchers.IO) {
        val current = installationRepository.state.first()
        installationRepository.markOnboardingInterrupted(
          InstallationFailure(
            code = code,
            message = message,
            failedStepId = current.onboarding.currentStepId,
            occurredAtEpochMillis = System.currentTimeMillis()
          )
        )
      }
    }.onFailure {
      Log.e(TAG, "Unable to persist onboarding failure $code", it)
    }
  }

  private suspend fun persistCompletedInstallationSafely(): Boolean =
    runCatchingCancellable { persistCompletedInstallation() }
      .onFailure { Log.e(TAG, "Unable to persist completed installation", it) }
      .getOrDefault(false)

  private suspend fun persistCompletedInstallation(): Boolean = withContext(Dispatchers.IO) {
    var current = installationRepository.state.first()
    if (current.onboarding.requiredStepIds.isEmpty()) {
      current = installationRepository.beginOnboarding(
        requiredStepIds = OnboardingWorkflowContract.REQUIRED_STEP_IDS,
        workflowVersion = OnboardingWorkflowContract.VERSION
      )
    }
    installationRepository.updateOnboardingProgress(
      current.onboarding.copy(
        currentStepId = null,
        completedStepIds = current.onboarding.requiredStepIds
      )
    )
    val committed = installationRepository.completeOnboarding(
      InstallationIntegrity(
        metadataValid = true,
        requiredComponentsRegistered = true,
        integrityVersion = InstallationIntegrity.CURRENT_VERSION
      )
    )
    if (committed) {
      runCatching { StartupStateStore.markSetupComplete(appContext) }
        .onFailure { Log.w(TAG, "Unable to update the legacy setup marker", it) }
    }
    committed
  }

  fun updateStepProgress(currentStepId: String, completedStepId: String? = null) {
    viewModelScope.launch(Dispatchers.IO) {
      runCatchingCancellable {
        installationRepository.recordOnboardingStep(
          currentStepId = currentStepId,
          completedStepId = completedStepId
        )
      }.onSuccess { updated ->
        _uiState.update { it.copy(currentStepId = updated.onboarding.currentStepId) }
      }.onFailure { failure ->
        Log.e(TAG, "Unable to persist onboarding step progress", failure)
        _uiState.update {
          it.copy(completionError = failure.message ?: "无法保存引导进度，请重试。")
        }
      }
    }
  }

  suspend fun confirmToolchainSelection(options: ToolchainInstallOptions): Boolean {
    val selection = OnboardingToolchainSelection(
      jdkVersion = options.jdkVersion,
      sdkApi = options.sdkApi,
      buildTools = options.buildTools,
      ndkRevision = options.ndkRevision,
      cmakeRevision = options.cmakeRevision,
      installGit = options.installGit,
      installSsh = options.installSsh,
      applyNdkFix = options.applyNdkFix,
      applyCmakePatch = options.applyCmakePatch
    )
    return runCatchingCancellable {
      withContext(Dispatchers.IO) {
        installationRepository.confirmToolchainSelection(selection)
      }
    }.onSuccess { updated ->
      _uiState.update {
        it.copy(
          currentStepId = updated.onboarding.currentStepId,
          toolchainSelection = updated.onboarding.toolchainSelection,
          completionError = null
        )
      }
    }.onFailure { failure ->
      _uiState.update {
        it.copy(
          completionError = failure.message ?: "无法保存工具链配置，请重试。"
        )
      }
    }.isSuccess
  }

  fun clearCompletionError() {
    _uiState.update { it.copy(completionError = null) }
  }

  private suspend fun verifySetupReady(): Boolean = withContext(Dispatchers.IO) {
    val requiredEnvironment = StartupEnvironmentVerifier(appContext).verify()
    if (!requiredEnvironment.isReady) return@withContext false

    Environment.init(appContext)
    val terminalPreferences = appContext.getSharedPreferences("Settings", android.content.Context.MODE_PRIVATE)
    val workingMode = terminalPreferences.getInt("workingMode", OnboardingWorkingMode.ALPINE)
    val rootfsReady = if (workingMode == OnboardingWorkingMode.ANDROID) {
      true
    } else {
      val isDebian = workingMode == OnboardingWorkingMode.DEBIAN ||
        workingMode == OnboardingWorkingMode.DEBIAN_ROOT
      val selectedVersion = if (
        isDebian &&
        !terminalPreferences.getString("linux_distribution_version", "24.04")
          .orEmpty().startsWith("https://", ignoreCase = true)
      ) {
        terminalPreferences.getString("debian_distribution_version", "bookworm").orEmpty()
      } else {
        terminalPreferences.getString("linux_distribution_version", "24.04").orEmpty()
      }
      val selectedEntry = RootfsCatalog.load(appContext).firstOrNull { it.url == selectedVersion }
        ?: return@withContext false
      val descriptor = RootfsArchiveResolver.resolve(selectedEntry.url, Build.SUPPORTED_ABIS)
        ?: return@withContext false
      if (
        selectedEntry.distribution != descriptor.distribution ||
        selectedEntry.release != descriptor.release ||
        selectedEntry.architecture != descriptor.architecture ||
        selectedEntry.profile != descriptor.profile
      ) return@withContext false

      RootfsRegistry(appContext).findInstalled(descriptor.rootfsId) != null
    }
    rootfsReady &&
      SdkChecker.verifyRequired() &&
      Environment.SDKMAN_INIT_SCRIPT.isFile &&
      java.io.File(Environment.SDKMAN_DIR, "java-selected.txt").let { selected ->
        selected.isFile && SdkmanJavaCatalog.contains(selected.readText().trim())
      }
  }

  private fun checkAllPermissionsGranted(): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) return false
    if (Build.VERSION.SDK_INT >= 26 && !appContext.packageManager.canRequestPackageInstalls()) return false

    if (Build.VERSION.SDK_INT >= 30) {
      if (!android.os.Environment.isExternalStorageManager()) return false
    } else if (Build.VERSION.SDK_INT >= 23) {
      val legacyPermissions = listOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
      )
      if (legacyPermissions.any {
        ContextCompat.checkSelfPermission(appContext, it) != PackageManager.PERMISSION_GRANTED
      }) return false
    }
    return true
  }

  private fun resolveBlockingError(): OnboardingBlockingError? {
    if (!PackageUtils.isCurrentUserThePrimaryUser(appContext)) {
      return OnboardingBlockingError(
        title = appContext.getString(R.string.title_unsupported_user),
        message = appContext.getString(
          com.zerostudio.idea.resources.R.string.bootstrap_error_not_primary_user_message,
          MarkdownUtils.getMarkdownCodeForString(java.io.File(appContext.filesDir, "usr").absolutePath, false)
        )
      )
    }

    val runtimeFilesDir = appContext.filesDir
    if (!runtimeFilesDir.isDirectory || !runtimeFilesDir.canRead() || !runtimeFilesDir.canWrite()) {
      return OnboardingBlockingError(
        title = appContext.getString(com.zerostudio.idea.resources.R.string.title_install_location_error),
        message = appContext.getString(
          com.zerostudio.idea.resources.R.string.bootstrap_error_installed_on_portable_sd,
          MarkdownUtils.getMarkdownCodeForString(runtimeFilesDir.absolutePath, false)
        )
      )
    }

    val configProvider = IDEBuildConfigProvider.getInstance()
    if (!configProvider.supportsCpuAbi()) {
      return OnboardingBlockingError(
        title = appContext.getString(com.zerostudio.idea.resources.R.string.title_unsupported_device),
        message = appContext.getString(
          com.zerostudio.idea.resources.R.string.msg_unsupported_device,
          configProvider.cpuArch.abi,
          configProvider.deviceArch.abi
        )
      )
    }

    return null
  }

  private fun resolveArchitectureWarning(): String? {
    val configProvider = IDEBuildConfigProvider.getInstance()
    if (
      configProvider.cpuArch == configProvider.deviceArch ||
      prefManager.getBoolean(KEY_ARCHCONFIG_WARNING_IS_SHOWN, false)
    ) return null

    prefManager.putBoolean(KEY_ARCHCONFIG_WARNING_IS_SHOWN, true)
    return appContext.getString(
      com.zerostudio.idea.resources.R.string.msg_experimental_flavor,
      configProvider.cpuArch.abi,
      configProvider.deviceArch.abi
    )
  }

  private suspend fun <T> runCatchingCancellable(
    block: suspend () -> T
  ): Result<T> = try {
    Result.success(block())
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (failure: Exception) {
    Result.failure(failure)
  }

  private companion object {
    const val TAG = "OnboardingHostViewModel"
    const val KEY_ARCHCONFIG_WARNING_IS_SHOWN = "ide.archConfig.experimentalWarning.isShown"
  }
}
