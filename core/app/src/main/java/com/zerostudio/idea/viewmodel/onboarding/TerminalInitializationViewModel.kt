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
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.DebianRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import com.zerostudio.idea.terminal.termux_exec.launchInternalTerminal
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.terminal.libcommons.TerminalCommand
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
  val error: String? = null
)

class TerminalInitializationViewModel(application: Application) : AndroidViewModel(application) {

  val backends: List<RootfsRuntimeBackend> = RootfsRuntimeBackend.available()

  val distros: List<OnboardingRootfsDistro> = listOf(
    OnboardingRootfsDistro(
      id = "ubuntu",
      label = "Ubuntu",
      description = "通用开发环境，适合完整 Linux 工具链。",
      workingMode = WorkingMode.UBUNTU,
      rootWorkingMode = WorkingMode.UBUNTU_ROOT,
      versions = listOf("24.04", "22.04", "20.04")
    ),
    OnboardingRootfsDistro(
      id = "debian",
      label = "Debian",
      description = "稳定、精简的 Debian RootFS。",
      workingMode = WorkingMode.DEBIAN,
      rootWorkingMode = WorkingMode.DEBIAN_ROOT,
      versions = DebianRootfsCatalog.supportedVersions
    ),
    OnboardingRootfsDistro(
      id = "alpine",
      label = "Alpine",
      description = "轻量级 RootFS，适合快速启动终端。",
      workingMode = WorkingMode.ALPINE,
      rootWorkingMode = WorkingMode.ALPINE_ROOT
    ),
    OnboardingRootfsDistro(
      id = "arch",
      label = "Arch Linux",
      description = "滚动更新发行版，适合高级用户。",
      workingMode = WorkingMode.ARCH,
      rootWorkingMode = WorkingMode.ARCH_ROOT
    )
  )

  private val applicationContext = application.applicationContext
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

  fun openTerminalSession() {
    val state = _uiState.value
    val distro = distros.first { it.id == state.selectedDistroId }
    persistSelection()
    TerminalRuntimeBootstrap.attach(applicationContext)
    launchInternalTerminal(
      applicationContext,
      TerminalCommand(
        alpine = distro.id == "alpine",
        shell = "/system/bin/sh",
        args = arrayOf("-c", "true"),
        id = "onboarding-terminal-${System.currentTimeMillis()}",
        workingMode = distro.mode(state.rootMode),
        workingDir = applicationContext.filesDir.absolutePath,
        rootfsCommand = "printf '%s\\n' 'ZeroStudio Terminal RootFS is ready'"
      )
    )
    _uiState.update { it.copy(sessionRequested = true, error = null) }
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
    else -> "alpine"
  }

  private fun isRootWorkingMode(mode: Int): Boolean = mode in setOf(
    WorkingMode.ALPINE_ROOT,
    WorkingMode.ARCH_ROOT,
    WorkingMode.UBUNTU_ROOT,
    WorkingMode.DEBIAN_ROOT
  )
}
