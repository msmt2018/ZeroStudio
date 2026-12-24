/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.viewmodel.onboarding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.service.TerminalSessionController
import com.zerostudio.idea.terminal.ui.components.EmbeddedTerminalClient
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.rootfs.RootfsSessionBootstrapper
import com.zerostudio.idea.terminal.rootfs.RootfsSessionLaunchConfig
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.DebianRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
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

data class OnboardingRootfsDistro(
  val id: String,
  val label: String,
  val description: String,
  val workingMode: Int,
  val rootWorkingMode: Int,
  val versions: List<String> = emptyList()
) {
  fun mode(rootMode: Boolean): Int = if (rootMode) rootWorkingMode else workingMode
}

data class TerminalInitializationUiState(
  val selectedBackendId: String,
  val selectedDistroId: String,
  val selectedVersion: String,
  val rootMode: Boolean,
  val runtimeReady: Boolean = false,
  val rootfsReady: Boolean = false,
  val isChecking: Boolean = true,
  val sessionRequested: Boolean = false,
  val isPreparingRootfs: Boolean = false,
  val preparationProgress: Float = 0f,
  val preparationLogs: List<String> = emptyList(),
  val error: String? = null
)

class TerminalInitializationViewModel(application: Application) : AndroidViewModel(application) {

  val backends: List<RootfsRuntimeBackend> = RootfsRuntimeBackend.available()

  val distros: List<OnboardingRootfsDistro> = listOf(
    OnboardingRootfsDistro(
      id = "ubuntu",
      label = "Ubuntu",
      description = "24.04 LTS 推荐 · 完整 Linux 开发工具链。",
      workingMode = WorkingMode.UBUNTU,
      rootWorkingMode = WorkingMode.UBUNTU_ROOT,
      versions = listOf("24.04", "22.04", "20.04")
    ),
    OnboardingRootfsDistro(
      id = "debian",
      label = "Debian",
      description = "12 Bookworm 稳定 · 适合长期开发环境。",
      workingMode = WorkingMode.DEBIAN,
      rootWorkingMode = WorkingMode.DEBIAN_ROOT,
      versions = DebianRootfsCatalog.supportedVersions
    )
  )

  private val applicationContext = application.applicationContext

  // Terminal's legacy settings store reads this process-wide Application reference.
  // Attach before any TerminalSettings property is evaluated.
  init {
    TerminalRuntimeBootstrap.attach(applicationContext)
  }

  private val initialMode = TerminalSettings.working_Mode
  private val initialDistroId = distroIdForWorkingMode(initialMode)
  private val initialDistro = distros.first { it.id == initialDistroId }
  private val availableBackendIds = backends.map { it.id }
  private val initialBackendId = TerminalSettings.rootfs_execution_backend
    .takeIf { it in availableBackendIds }
    ?: backends.firstOrNull()?.id
    ?: RootfsRuntimeBackend.PROOT.id

  private val _uiState = MutableStateFlow(
    TerminalInitializationUiState(
      selectedBackendId = initialBackendId,
      selectedDistroId = initialDistroId,
      selectedVersion = when (initialDistroId) {
        "ubuntu" -> TerminalSettings.linux_distribution_version.takeIf { it in initialDistro.versions }
          ?: initialDistro.versions.firstOrNull().orEmpty()
        "debian" -> TerminalSettings.debian_distribution_version.takeIf { it in initialDistro.versions }
          ?: initialDistro.versions.firstOrNull().orEmpty()
        else -> ""
      },
      rootMode = isRootWorkingMode(initialMode)
    )
  )
  val uiState: StateFlow<TerminalInitializationUiState> = _uiState.asStateFlow()

  private var monitorJob: Job? = null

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


  init {
    TerminalRuntimeBootstrap.attach(applicationContext)
    startMonitoring()
  }

  fun selectBackend(backendId: String) {
    _uiState.update { it.copy(selectedBackendId = backendId, rootfsReady = false, sessionRequested = false) }
    persistSelection()
    refresh()
  }

  fun selectDistro(distroId: String) {
    val distro = distros.firstOrNull { it.id == distroId } ?: return
    _uiState.update {
      it.copy(
        selectedDistroId = distroId,
        selectedVersion = distro.versions.firstOrNull().orEmpty(),
        rootfsReady = false,
        sessionRequested = false,
        error = null
      )
    }
    persistSelection()
    refresh()
  }

  fun selectVersion(version: String) {
    _uiState.update { it.copy(selectedVersion = version, rootfsReady = false, sessionRequested = false) }
    persistSelection()
    refresh()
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
    val session = sessionController.createSession(
      sessionId = sessionId,
      workingMode = workingMode,
      client = terminalClient,
      initialCommand = launch.hostCommand,
      environmentOverrides = launch.environmentOverrides,
      runInitialCommandOnHost = true
    )
    activeSessionId = sessionId
    _terminalPaused.value = false
    _terminalSession.value = session
    _uiState.update {
      it.copy(
        isPreparingRootfs = false,
        preparationProgress = 1f,
        sessionRequested = true,
        error = null
      )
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
    sessionController.close()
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
    val distro = distros.first { it.id == current.selectedDistroId }
    _uiState.update { it.copy(isChecking = true) }
    runCatching {
      val ready = withContext(Dispatchers.IO) {
        Rootfs.isFilesDownloaded(distro.mode(current.rootMode))
      }
      _uiState.update {
        it.copy(
          runtimeReady = true,
          rootfsReady = ready,
          isChecking = false,
          error = null
        )
      }
    }.onFailure { error ->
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
    when (distro.id) {
      "ubuntu" -> TerminalSettings.linux_distribution_version = state.selectedVersion
      "debian" -> TerminalSettings.debian_distribution_version = state.selectedVersion
    }
  }

  private fun distroIdForWorkingMode(mode: Int): String = when (mode) {
    WorkingMode.UBUNTU, WorkingMode.UBUNTU_ROOT -> "ubuntu"
    WorkingMode.DEBIAN, WorkingMode.DEBIAN_ROOT -> "debian"
    WorkingMode.ARCH, WorkingMode.ARCH_ROOT -> "arch"
    else -> "debian"
  }

  private fun isRootWorkingMode(mode: Int): Boolean = mode in setOf(
    WorkingMode.ALPINE_ROOT,
    WorkingMode.ARCH_ROOT,
    WorkingMode.UBUNTU_ROOT,
    WorkingMode.DEBIAN_ROOT
  )
}
