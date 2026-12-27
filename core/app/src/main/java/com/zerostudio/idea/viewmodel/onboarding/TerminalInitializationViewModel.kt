/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.viewmodel.onboarding

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.service.TerminalSessionController
import com.zerostudio.idea.terminal.ui.components.EmbeddedTerminalClient
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.rootfs.RootfsSessionLaunchConfig
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.DebianRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsCatalog
import me.zerostudio.rootfscatalog.RootfsCatalog
import com.zerostudio.idea.terminal.rootfs.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.io.File
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentRequest
import com.zerostudio.idea.terminal.runtime.api.DeploymentTaskId
import com.zerostudio.idea.terminal.runtime.client.TerminalDeploymentClient
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import kotlinx.coroutines.flow.collect

data class OnboardingRootfsDistro(
  val id: String,
  val label: String,
  val description: String,
  val workingMode: Int,
  val rootWorkingMode: Int,
  val versions: List<String> = emptyList(),
  val versionLabels: Map<String, String> = emptyMap(),
  val recommendedVersion: String = versions.firstOrNull().orEmpty()
) {
  fun mode(rootMode: Boolean): Int = if (rootMode) rootWorkingMode else workingMode
  fun versionLabel(version: String): String = versionLabels[version] ?: version
}

data class TerminalInitializationUiState(
  val selectedBackendId: String,
  val selectedDistroId: String,
  val selectedVersion: String,
  val rootMode: Boolean,
  val chrootRootAccessConfirmed: Boolean = false,
  val runtimeReady: Boolean = false,
  val rootfsReady: Boolean = false,
  val isChecking: Boolean = true,
  val sessionRequested: Boolean = false,
  val isPreparingRootfs: Boolean = false,
  val preparationProgress: Float = 0f,
  val preparationLogs: List<String> = emptyList(),
  val error: String? = null,
  val deploymentPhase: DeploymentPhase = DeploymentPhase.IDLE,
  val deploymentMessage: String = ""
)

class TerminalInitializationViewModel(application: Application) : AndroidViewModel(application) {

  val backends: List<RootfsRuntimeBackend> = RootfsRuntimeBackend.available()

  private val applicationContext = application.applicationContext
  private val catalogEntries = runCatching {
    RootfsCatalog.load(applicationContext)
  }.getOrDefault(emptyList())

  private data class VersionOption(
    val value: String,
    val label: String,
    val recommended: Boolean
  )

  private data class ResolvedRootfsArtifact(
    val rootfsId: RootfsId,
    val distribution: String,
    val release: String,
    val architecture: String,
    val archiveUrl: String,
    val archiveFileName: String,
  )

  private fun resolveSelectedArtifact(state: TerminalInitializationUiState): ResolvedRootfsArtifact? {
    val artifact = UbuntuRootfsCatalog.resolve(state.selectedVersion, Build.SUPPORTED_ABIS) ?: return null
    val catalogEntry = catalogEntries.firstOrNull { it.url == state.selectedVersion }
    val rootfsId = runCatching { RootfsId(artifact.rootfsId) }.getOrNull() ?: return null
    return ResolvedRootfsArtifact(
      rootfsId = rootfsId,
      distribution = catalogEntry?.distribution ?: artifact.distribution,
      release = catalogEntry?.release ?: artifact.release,
      architecture = catalogEntry?.architecture ?: artifact.architecture.ubuntuArchiveAbi,
      archiveUrl = catalogEntry?.url ?: artifact.downloadUrl,
      archiveFileName = artifact.localArchiveFileName,
    )
  }
  private fun versionOptions(distribution: String): List<VersionOption> {
    val sourceIds = if (distribution == "ubuntu") {
      listOf(RootfsCatalog.UBUNTU_WSL_STANDARD, RootfsCatalog.UBUNTU_BASE_MINIMAL)
    } else {
      listOf(RootfsCatalog.DEBIAN_LXC_DEFAULT, RootfsCatalog.DEBIAN_LXC_CLOUD)
    }
    val preferredArchitecture = Build.SUPPORTED_ABIS
      .firstNotNullOfOrNull(RootfsCatalog::archiveArchitecture)
    val options = sourceIds.flatMap { sourceId ->
      RootfsCatalog.versions(catalogEntries, sourceId, Build.SUPPORTED_ABIS)
        .filter { preferredArchitecture == null || it.architecture == preferredArchitecture }
        .map { version ->
          val profileLabel = when (version.profile) {
            "standard" -> "WSL 标准版"
            "minimal" -> "Base 最小版"
            "default" -> "LXC Default"
            "cloud" -> "LXC Cloud"
            else -> version.profile
          }
          VersionOption(
            value = version.latest.url,
            label = "${version.releaseLabel} · $profileLabel",
            recommended = version.recommended
          )
        }
    }.distinctBy(VersionOption::value)
    if (options.isNotEmpty()) return options

    return UbuntuRootfsCatalog.supportedVersions
      .filter { value ->
        if (distribution == "debian") value.startsWith("Debian ", ignoreCase = true)
        else !value.startsWith("Debian ", ignoreCase = true)
      }
      .map { value ->
        VersionOption(value, value, UbuntuRootfsCatalog.isRecommended(value))
      }
  }

  private val ubuntuVersionOptions = versionOptions("ubuntu")
  private val debianVersionOptions = versionOptions("debian")

  val distros: List<OnboardingRootfsDistro> = listOf(
    OnboardingRootfsDistro(
      id = "ubuntu",
      label = "Ubuntu",
      description = "Canonical Ubuntu WSL 标准版与 Ubuntu Base 最小版目录。",
      workingMode = WorkingMode.UBUNTU,
      rootWorkingMode = WorkingMode.UBUNTU_ROOT,
      versions = ubuntuVersionOptions.map(VersionOption::value),
      versionLabels = ubuntuVersionOptions.associate { it.value to it.label },
      recommendedVersion = ubuntuVersionOptions.firstOrNull(VersionOption::recommended)?.value
        ?: ubuntuVersionOptions.firstOrNull()?.value.orEmpty()
    ),
    OnboardingRootfsDistro(
      id = "debian",
      label = "Debian",
      description = "Linux Containers Debian Default 与 Cloud Rootfs 目录。",
      workingMode = WorkingMode.DEBIAN,
      rootWorkingMode = WorkingMode.DEBIAN_ROOT,
      versions = debianVersionOptions.map(VersionOption::value),
      versionLabels = debianVersionOptions.associate { it.value to it.label },
      recommendedVersion = debianVersionOptions.firstOrNull(VersionOption::recommended)?.value
        ?: debianVersionOptions.firstOrNull()?.value.orEmpty()
    )
  )

  // Terminal's legacy settings store reads this process-wide Application reference.
  // Attach before any TerminalSettings property is evaluated.
  init {
    TerminalRuntimeBootstrap.attach(applicationContext)
  }

  private val initialMode = TerminalSettings.working_Mode
  private val initialDistroId = distroIdForWorkingMode(initialMode)
  private val initialDistro = distros.firstOrNull { it.id == initialDistroId } ?: distros.first()
  private val availableBackendIds = backends.map { it.id }
  private val initialBackendId = TerminalSettings.rootfs_execution_backend
    .takeIf { it in availableBackendIds }
    ?: backends.firstOrNull()?.id
    ?: RootfsRuntimeBackend.PROOT.id

  private val _uiState = MutableStateFlow(
    TerminalInitializationUiState(
      selectedBackendId = initialBackendId,
      selectedDistroId = initialDistroId,
      selectedVersion = resolveInitialVersion(initialDistro),
      rootMode = isRootWorkingMode(initialMode)
    )
  )
  val uiState: StateFlow<TerminalInitializationUiState> = _uiState.asStateFlow()

  private var monitorJob: Job? = null
  private var refreshGeneration: Long = 0L

  private val deploymentClient = TerminalDeploymentClient(applicationContext)
  private val runtimeClient = TerminalRuntimeClient(applicationContext)
  private val sessionController = TerminalSessionController(applicationContext)
  private val _terminalSession = MutableStateFlow<TerminalSession?>(null)
  val terminalSession: StateFlow<TerminalSession?> = _terminalSession.asStateFlow()
  private val _terminalPaused = MutableStateFlow(false)
  val terminalPaused: StateFlow<Boolean> = _terminalPaused.asStateFlow()
  val terminalClient = EmbeddedTerminalClient(applicationContext) { exitCode ->
    _terminalPaused.value = false
    if (exitCode != 0) {
      _uiState.update { it.copy(error = "Rootfs Terminal session exited with status $exitCode") }
    }
  }
  private var activeSessionId: String? = null
  @Volatile private var backgroundOperationActive = false


  init {
    TerminalRuntimeBootstrap.attach(applicationContext)
    persistSelection()
    startMonitoring()
  }

  fun selectBackend(backendId: String) {
    _uiState.update { it.copy(selectedBackendId = backendId, rootfsReady = false, sessionRequested = false) }
    persistSelection()
    refresh()
  }

  fun confirmChrootRootAccess(confirmed: Boolean) {
    _uiState.update { it.copy(chrootRootAccessConfirmed = confirmed) }
  }

  fun selectDistro(distroId: String) {
    val distro = distros.firstOrNull { it.id == distroId } ?: return
    _uiState.update {
      it.copy(
        selectedDistroId = distroId,
        selectedVersion = distro.recommendedVersion,
        rootfsReady = false,
        sessionRequested = false,
        error = null
      )
    }
    persistSelection()
    refresh()
  }

  fun selectVersion(version: String) {
    val selectedDistro = distros.firstOrNull { it.id == _uiState.value.selectedDistroId } ?: return
    if (version !in selectedDistro.versions) return
    _uiState.update {
      it.copy(
        selectedVersion = version,
        rootfsReady = false,
        sessionRequested = false,
        error = null
      )
    }
    persistSelection()
    refresh()
  }

  fun versionLabel(distroId: String, version: String): String =
    distros.firstOrNull { it.id == distroId }?.versionLabel(version) ?: version

  private fun resolveInitialVersion(distro: OnboardingRootfsDistro): String {
    val stored = if (distro.id == "debian") {
      TerminalSettings.linux_distribution_version.takeIf {
        it.startsWith("https://", ignoreCase = true)
      } ?: TerminalSettings.debian_distribution_version
    } else {
      TerminalSettings.linux_distribution_version
    }
    if (stored in distro.versions) return stored
    return distro.versions.firstOrNull { value ->
      distro.versionLabel(value).contains(stored, ignoreCase = true) ||
        value.contains(stored, ignoreCase = true)
    } ?: distro.recommendedVersion
  }

  fun setRootMode(enabled: Boolean) {
    _uiState.update { it.copy(rootMode = enabled, rootfsReady = false, sessionRequested = false) }
    persistSelection()
    refresh()
  }

  fun clearError() {
    _uiState.update { it.copy(error = null) }
  }

  fun refresh() {
    viewModelScope.launch {
      refreshOnce()
    }
  }

  fun selectedWorkingMode(): Int {
    val state = _uiState.value
    persistSelection()
    return distros.first { it.id == state.selectedDistroId }.mode(state.rootMode)
  }

  fun selectedBackendId(): String = _uiState.value.selectedBackendId

  suspend fun createOnboardingSession(launch: RootfsSessionLaunchConfig): TerminalSession {
    val workingMode = selectedWorkingMode()
    activeSessionId?.let { previousId ->
      runCatching { sessionController.terminateSession(previousId) }
    }
    val sessionId = "onboarding-install-${UUID.randomUUID()}"
    // prepare() has already extracted and validated the Rootfs. Publish that
    // durable state before the PTY bind so a service-start failure does not
    // incorrectly mark an installed Rootfs as missing.
    _uiState.update {
      it.copy(
        isPreparingRootfs = false,
        preparationProgress = 1f,
        rootfsReady = true,
        sessionRequested = false,
        error = null
      )
    }
    val session = sessionController.createSession(
      sessionId = sessionId,
      workingMode = workingMode,
      client = terminalClient,
      // Use terminal:app's unified PRoot/ProRoot launcher and keep the
      // guest shell alive after any one-shot Rootfs command has completed.
      initialCommand = null,
      environmentOverrides = launch.environmentOverrides,
      runInitialCommandOnHost = false,
      forceRootfsLauncher = true
    )
    activeSessionId = sessionId
    _terminalPaused.value = false
    _terminalSession.value = session
    _uiState.update {
      it.copy(sessionRequested = true, error = null)
    }
    return session
  }

  fun openTerminalSession() {
    val state = _uiState.value
    if (state.isPreparingRootfs || (state.sessionRequested && !state.rootfsReady)) return
    if (_terminalSession.value?.isRunning == true) return

    val distro = distros.first { it.id == state.selectedDistroId }
    val workingMode = distro.mode(state.rootMode)
    persistSelection()
    _uiState.update {
      it.copy(
        isPreparingRootfs = true,
        preparationProgress = 0f,
        preparationLogs = emptyList(),
        sessionRequested = false,
        error = null
      )
    }

    viewModelScope.launch {
      runCatching {
        val launch = RootfsSessionBootstrapper(applicationContext).prepare(
          workingMode = workingMode,
          backendId = state.selectedBackendId,
          onProgress = { progress ->
            _uiState.update { current ->
              current.copy(preparationProgress = progress.coerceIn(0f, 1f))
            }
          },
          onLog = { line ->
            _uiState.update { current ->
              current.copy(preparationLogs = (current.preparationLogs + line).takeLast(40))
            }
          }
        )
        createOnboardingSession(launch)
      }.onSuccess {
        _uiState.update {
          it.copy(
            isPreparingRootfs = false,
            preparationProgress = 1f,
            sessionRequested = true,
            error = null
          )
        }
      }.onFailure { error ->
        _uiState.update {
          it.copy(
            isPreparingRootfs = false,
            sessionRequested = false,
            error = error.message ?: "Unable to start the Rootfs terminal installation session"
          )
        }
      }
    }
  }

  fun pauseTerminalSession(): Boolean {
    val paused = activeSessionId?.let(sessionController::pauseSession) ?: false
    if (paused) _terminalPaused.value = true
    return paused
  }

  fun resumeTerminalSession(): Boolean {
    val resumed = activeSessionId?.let(sessionController::resumeSession) ?: false
    if (resumed) _terminalPaused.value = false
    return resumed
  }

  suspend fun launchBackgroundOperation(
    title: String,
    initialText: String,
    operation: suspend ((String, Int?) -> Unit) -> Unit
  ) {
    backgroundOperationActive = true
    try {
      sessionController.launchBackgroundOperation(title, initialText) { report ->
        try {
          operation(report)
        } finally {
          backgroundOperationActive = false
        }
      }
    } catch (error: Exception) {
      backgroundOperationActive = false
      throw error
    }
  }

  fun sendTerminalInput(text: String): Boolean {
    if (text.isEmpty()) return false
    val sessionId = activeSessionId ?: return false
    return runCatching {
      sessionController.writeToSession(sessionId, text)
      true
    }.getOrElse { error ->
      _uiState.update {
        it.copy(error = error.message ?: "Unable to send terminal input")
      }
      false
    }
  }

  override fun onCleared() {
    if (backgroundOperationActive) {
      sessionController.detach()
    } else {
      sessionController.close()
    }
    super.onCleared()
  }

  private fun startMonitoring() {
    if (monitorJob?.isActive == true) return
    monitorJob = viewModelScope.launch {
      runCatching { TerminalRuntimeBootstrap.ensureInitialized(applicationContext) }
        .onSuccess { _uiState.update { it.copy(runtimeReady = true, error = null) } }
        .onFailure { error ->
          _uiState.update { it.copy(runtimeReady = false, error = error.message ?: "Terminal Runtime 初始化失败") }
        }

      while (isActive) {
        refreshOnce()
        delay(2200)
      }
    }
  }

  private suspend fun refreshOnce() {
    val current = _uiState.value
    val generation = ++refreshGeneration
    val distro = distros.firstOrNull { it.id == current.selectedDistroId } ?: return
    runCatching {
      val ready = withContext(Dispatchers.IO) {
        Rootfs.isFilesDownloaded(distro.mode(current.rootMode))
      }
      if (generation != refreshGeneration) return
      val latest = _uiState.value
      if (latest.selectedDistroId != current.selectedDistroId ||
        latest.selectedVersion != current.selectedVersion ||
        latest.rootMode != current.rootMode ||
        latest.selectedBackendId != current.selectedBackendId
      ) return
      _uiState.update {
        it.copy(
          runtimeReady = true,
          rootfsReady = ready,
          isChecking = false,
          error = null
        )
      }
    }.onFailure { error ->
      if (generation != refreshGeneration) return
      val latest = _uiState.value
      if (latest.selectedDistroId != current.selectedDistroId ||
        latest.selectedVersion != current.selectedVersion ||
        latest.rootMode != current.rootMode
      ) return
      _uiState.update {
        it.copy(
          rootfsReady = false,
          isChecking = false,
          error = error.message ?: "RootFS 状态检查失败"
        )
      }
    }
  }

  private fun persistSelection() {
    val state = _uiState.value
    val distro = distros.first { it.id == state.selectedDistroId }
    TerminalSettings.rootfs_execution_backend = state.selectedBackendId
    TerminalSettings.rootfs_backend_confirmed = true
    TerminalSettings.working_Mode = distro.mode(state.rootMode)
    TerminalSettings.use_custom_rootfs_url = false
    TerminalSettings.linux_distribution_version = state.selectedVersion
    if (distro.id == "debian") {
      TerminalSettings.debian_distribution_version = state.selectedVersion
    }
  }

  private fun distroIdForWorkingMode(mode: Int): String = when (mode) {
    WorkingMode.UBUNTU, WorkingMode.UBUNTU_ROOT -> "ubuntu"
    WorkingMode.DEBIAN, WorkingMode.DEBIAN_ROOT -> "debian"
    else -> "ubuntu"
  }

  private fun isRootWorkingMode(mode: Int): Boolean = mode in setOf(
    WorkingMode.ALPINE_ROOT,
    WorkingMode.ARCH_ROOT,
    WorkingMode.UBUNTU_ROOT,
    WorkingMode.DEBIAN_ROOT
  )
}
