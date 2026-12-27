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
import com.zerostudio.idea.ui.onboarding.RuntimeEmbeddedTerminalClient
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.domain.usecase.toolchain.OnboardingRootfsLaunchConfig
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.DebianRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsCatalog
import me.zerostudio.rootfscatalog.RootfsCatalog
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
import com.zerostudio.idea.terminal.runtime.client.TerminalDeploymentClient
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import kotlinx.coroutines.flow.collect

data class OnboardingRuntimeBackend(val id: String)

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

  val backends: List<OnboardingRuntimeBackend> = listOf(
    OnboardingRuntimeBackend("proot"),
    OnboardingRuntimeBackend("proroot"),
    OnboardingRuntimeBackend("chroot"),
  )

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
    ?: "proot"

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
  private val sessionController = TerminalSessionController(applicationContext)
  private val _terminalSession = MutableStateFlow<TerminalSession?>(null)
  val terminalSession: StateFlow<TerminalSession?> = _terminalSession.asStateFlow()
  private val _terminalPaused = MutableStateFlow(false)
  val terminalPaused: StateFlow<Boolean> = _terminalPaused.asStateFlow()
  val terminalClient = RuntimeEmbeddedTerminalClient(applicationContext) { exitCode ->
    _terminalPaused.value = false
    if (exitCode != 0) {
      _uiState.update { it.copy(error = "Rootfs Terminal session exited with status $exitCode") }
    }
  }
  @Volatile private var backgroundOperationActive = false
  @Volatile private var viewModelCleared = false


  init {
    TerminalRuntimeBootstrap.attach(applicationContext)
    persistSelection()
    startMonitoring()
  }

  fun selectBackend(backendId: String) {
    if (backendId !in backends.map { it.id }) return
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

  suspend fun isSelectedRootfsInstalled(): Boolean {
    val artifact = resolveSelectedArtifact(_uiState.value) ?: return false
    return withContext(Dispatchers.IO) { RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null }
  }

  suspend fun createOnboardingSession(launch: OnboardingRootfsLaunchConfig): TerminalSession {
    val state = _uiState.value
    check(_terminalSession.value?.isRunning != true) { "An onboarding Runtime PTY session is already active" }
    _uiState.update {
      it.copy(
        isPreparingRootfs = false,
        preparationProgress = 1f,
        rootfsReady = true,
        sessionRequested = false,
        error = null,
      )
    }
    val session = terminalClient.startSession(
      rootfsId = launch.rootfsId,
      backendId = state.selectedBackendId,
      rootAccessConfirmed = state.selectedBackendId == "chroot" && state.chrootRootAccessConfirmed,
      environment = launch.environmentOverrides,
      workingDirectory = if (state.selectedBackendId == "chroot") "/root" else launch.environmentOverrides["TERMIX_ROOTFS_HOME"] ?: "/root",
    )
    _terminalPaused.value = false
    _terminalSession.value = session
    _uiState.update { it.copy(sessionRequested = true, error = null) }
    return session
  }
  private fun createOnboardingLaunchConfig(
    artifact: ResolvedRootfsArtifact,
    rootMode: Boolean,
    backendId: String,
  ): OnboardingRootfsLaunchConfig {
    val filesDir = applicationContext.filesDir
    val prefix = filesDir.parentFile ?: error("Unable to resolve Terminal PREFIX directory")
    val localBin = File(prefix, "local/bin").apply { mkdirs() }
    val localLib = File(prefix, "local/lib").apply { mkdirs() }
    val tempDir = File(prefix, "tmp/onboarding-rootfs").apply { mkdirs() }
    val linker = if (File("/system/bin/linker64").isFile) "/system/bin/linker64" else "/system/bin/linker"
    val environment = linkedMapOf(
      "TERMIX_PREFIX" to prefix.absolutePath,
      "TERMIX_ROOTFS_ID" to artifact.rootfsId.value,
      "TERMIX_ROOTFS_DISTRIBUTION" to artifact.distribution,
      "TERMIX_ROOTFS_ARCHIVE" to artifact.archiveFileName,
      "TERMIX_ROOTFS_RUNTIME" to backendId,
      "TERMIX_ROOTFS_ROOT" to if (rootMode) "1" else "0",
      "TERMIX_ROOTFS_HOME" to if (rootMode) "/root" else "/home/zerostudio",
      "PROOT_TMP_DIR" to tempDir.absolutePath,
      "LD_LIBRARY_PATH" to "${'$'}{filesDir.absolutePath}:${'$'}{localLib.absolutePath}",
      "LINKER" to linker,
      "PATH" to "/system/bin:/system/xbin:${'$'}{localBin.absolutePath}:${'$'}{System.getenv("PATH").orEmpty()}",
    )
    return OnboardingRootfsLaunchConfig(
      rootfsId = artifact.rootfsId.value,
      distribution = artifact.distribution,
      archiveFileName = artifact.archiveFileName,
      environmentOverrides = environment,
    )
  }

  suspend fun prepareRootfs(
    rootfsCommand: String? = null,
    extraEnvironmentOverrides: Map<String, String> = emptyMap(),
    onProgress: (Float) -> Unit = {},
    onStage: (String) -> Unit = {},
    onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
    onLog: (String) -> Unit = {},
  ): OnboardingRootfsLaunchConfig {
    val state = _uiState.value
    val artifact = resolveSelectedArtifact(state)
      ?: error("当前 Rootfs 版本没有可用的官方安装条目或设备架构不匹配。")
    require(state.selectedBackendId != "chroot" || state.chrootRootAccessConfirmed) {
      "使用 Chroot 前必须明确确认 Root 权限授权。"
    }
    persistSelection()
    _uiState.update {
      it.copy(
        isPreparingRootfs = true,
        preparationProgress = 0f,
        preparationLogs = emptyList(),
        sessionRequested = false,
        deploymentPhase = DeploymentPhase.PREPARING,
        deploymentMessage = "正在准备 Runtime Rootfs 部署",
        error = null,
      )
    }
    onStage("PREPARING_RUNTIME")
    onLog("[runtime] Preparing ${artifact.distribution} ${artifact.release} using ${state.selectedBackendId}")
    try {
      val alreadyInstalled = withContext(Dispatchers.IO) {
        RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null
      }
      if (alreadyInstalled) {
        val existingLaunch = createOnboardingLaunchConfig(
          artifact,
          state.rootMode || state.selectedBackendId == "chroot",
          state.selectedBackendId,
        )
        val environment = existingLaunch.environmentOverrides.toMutableMap()
        if (!rootfsCommand.isNullOrBlank()) environment["TERMIX_ROOTFS_COMMAND"] = rootfsCommand
        environment.putAll(extraEnvironmentOverrides)
        onProgress(1f)
        onStage("ROOTFS_READY")
        onLog("[runtime] Reusing verified Rootfs registration; no archive download is required")
        _uiState.update {
          it.copy(
            isPreparingRootfs = false,
            preparationProgress = 1f,
            rootfsReady = true,
            deploymentPhase = DeploymentPhase.COMPLETED,
            deploymentMessage = "复用已验证的 Rootfs 安装",
            error = null,
          )
        }
        return existingLaunch.copy(environmentOverrides = environment)
      }
      val request = RuntimeDeploymentRequest(
        rootfsId = artifact.rootfsId,
        distribution = artifact.distribution,
        release = artifact.release,
        architecture = artifact.architecture,
        archiveUrl = artifact.archiveUrl,
        expectedSha256 = null,
        backendId = state.selectedBackendId,
        rootAccessConfirmed = state.selectedBackendId == "chroot" && state.chrootRootAccessConfirmed,
        labels = mapOf("owner" to "onboarding", "profile" to "rootfs-initialization"),
      )
      val taskId = deploymentClient.start(request)
      deploymentClient.observe(taskId).collect { snapshot ->
        val percent = snapshot.progress?.percentage
        val stage = when (snapshot.phase) {
          DeploymentPhase.DOWNLOADING_ROOTFS -> "DOWNLOADING_ROOTFS"
          DeploymentPhase.VERIFYING_ARCHIVE -> "VERIFYING_ROOTFS"
          DeploymentPhase.EXTRACTING_ROOTFS -> "EXTRACTING_ROOTFS"
          DeploymentPhase.INSTALLING_ROOTFS -> "ACTIVATING_ROOTFS"
          DeploymentPhase.INITIALIZING_ENVIRONMENT -> "INITIALIZING_ROOTFS"
          DeploymentPhase.VERIFYING_ROOTFS -> "VERIFYING_ROOTFS_RUNTIME"
          DeploymentPhase.REGISTERING_ROOTFS -> "REGISTERING_ENVIRONMENT"
          DeploymentPhase.COMPLETED -> "ROOTFS_READY"
          DeploymentPhase.FAILED -> "FAILED"
          DeploymentPhase.CANCELLED -> "CANCELLED"
          else -> "PREPARING_RUNTIME"
        }
        onStage(stage)
        if (percent != null) onProgress((percent / 100f).coerceIn(0f, 1f))
        if (snapshot.phase == DeploymentPhase.DOWNLOADING_ROOTFS) {
          val progress = snapshot.progress
          onDownloadProgress(progress?.completedBytes ?: 0L, progress?.totalBytes ?: -1L)
        }
        _uiState.update { current ->
          val nextLog = snapshot.message.takeIf { it.isNotBlank() && it != current.deploymentMessage }
          current.copy(
            deploymentPhase = snapshot.phase,
            deploymentMessage = snapshot.message,
            preparationProgress = percent?.div(100f) ?: current.preparationProgress,
            preparationLogs = if (nextLog == null) current.preparationLogs
              else (current.preparationLogs + nextLog).takeLast(100),
          )
        }
        if (snapshot.phase == DeploymentPhase.FAILED) error(snapshot.errorMessage ?: snapshot.message.ifBlank { "Rootfs 部署失败" })
        if (snapshot.phase == DeploymentPhase.CANCELLED) error("Rootfs 部署已取消")
      }
      check(withContext(Dispatchers.IO) { RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null }) {
        "Runtime 部署结束，但 Rootfs 注册表中没有找到已验证的安装记录。"
      }
      val launch = createOnboardingLaunchConfig(artifact, state.rootMode || state.selectedBackendId == "chroot", state.selectedBackendId)
      val environment = launch.environmentOverrides.toMutableMap()
      if (!rootfsCommand.isNullOrBlank()) environment["TERMIX_ROOTFS_COMMAND"] = rootfsCommand
      environment.putAll(extraEnvironmentOverrides)
      val result = launch.copy(environmentOverrides = environment)
      onProgress(1f)
      onStage("ROOTFS_READY")
      onLog("[runtime] Rootfs installed, initialized, integrity-checked and registered")
      _uiState.update {
        it.copy(
          isPreparingRootfs = false,
          preparationProgress = 1f,
          rootfsReady = true,
          deploymentPhase = DeploymentPhase.COMPLETED,
          deploymentMessage = "Rootfs 已安装、初始化并通过 Runtime 校验",
          error = null,
        )
      }
      return result
    } catch (failure: Throwable) {
      _uiState.update {
        it.copy(
          isPreparingRootfs = false,
          rootfsReady = false,
          deploymentMessage = it.deploymentMessage,
          error = failure.message ?: "Runtime Rootfs 部署失败",
        )
      }
      throw failure
    }
  }

  fun openTerminalSession() {
    val state = _uiState.value
    if (state.isPreparingRootfs || (state.sessionRequested && !state.rootfsReady)) return
    if (_terminalSession.value?.isRunning == true) return
    viewModelScope.launch {
      runCatching {
        val launch = prepareRootfs()
        createOnboardingSession(launch)
      }.onSuccess {
        _uiState.update { it.copy(sessionRequested = true, error = null) }
      }.onFailure { failure ->
        _uiState.update { it.copy(isPreparingRootfs = false, sessionRequested = false, error = failure.message ?: "Unable to start onboarding terminal session") }
      }
    }
  }
  fun pauseTerminalSession(): Boolean {
    if (_terminalSession.value?.isRunning != true) return false
    viewModelScope.launch { runCatching { terminalClient.pauseSession() } }
    _terminalPaused.value = true
    return true
  }

  fun resumeTerminalSession(): Boolean {
    if (_terminalSession.value?.isRunning != true) return false
    viewModelScope.launch { runCatching { terminalClient.resumeSession() } }
    _terminalPaused.value = false
    return true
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
          if (viewModelCleared) sessionController.close()
        }
      }
    } catch (error: Exception) {
      backgroundOperationActive = false
      if (viewModelCleared) sessionController.close()
      throw error
    }
  }

  fun sendTerminalInput(text: String): Boolean {
    if (text.isEmpty()) return false
    return runCatching {
      terminalClient.writeInput(text)
    }.getOrElse { error ->
      _uiState.update {
        it.copy(error = error.message ?: "Unable to send terminal input")
      }
      false
    }
  }

  override fun onCleared() {
    viewModelCleared = true
    deploymentClient.close()
    terminalClient.close()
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
      runCatching {
        withContext(Dispatchers.IO) { RootfsRegistry(applicationContext).listInstalled() }
      }.onSuccess {
        _uiState.update { it.copy(runtimeReady = true, error = null) }
      }.onFailure { failure ->
        _uiState.update { it.copy(runtimeReady = false, error = failure.message ?: "Terminal Runtime 初始化失败") }
      }
      while (isActive) {
        refreshOnce()
        delay(2200)
      }
    }
  }

  private suspend fun refreshOnce() {
    val current = _uiState.value
    if (current.isPreparingRootfs) return
    val generation = ++refreshGeneration
    val artifact = resolveSelectedArtifact(current)
    if (artifact == null) {
      _uiState.update { it.copy(rootfsReady = false, isChecking = false) }
      return
    }
    runCatching {
      val ready = withContext(Dispatchers.IO) {
        RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null
      }
      if (generation != refreshGeneration) return
      val latest = _uiState.value
      if (latest.selectedDistroId != current.selectedDistroId ||
        latest.selectedVersion != current.selectedVersion ||
        latest.rootMode != current.rootMode ||
        latest.selectedBackendId != current.selectedBackendId
      ) return
      _uiState.update {
        it.copy(runtimeReady = true, rootfsReady = ready, isChecking = false, error = null)
      }
    }.onFailure { failure ->
      if (generation != refreshGeneration) return
      val latest = _uiState.value
      if (latest.selectedDistroId != current.selectedDistroId ||
        latest.selectedVersion != current.selectedVersion ||
        latest.rootMode != current.rootMode ||
        latest.selectedBackendId != current.selectedBackendId
      ) return
      _uiState.update {
        it.copy(rootfsReady = false, isChecking = false, error = failure.message ?: "Runtime Rootfs 状态检查失败")
      }
    }
  }

  private fun persistSelection() {
    val state = _uiState.value
    val distro = distros.first { it.id == state.selectedDistroId }
    TerminalSettings.rootfs_execution_backend = state.selectedBackendId
    TerminalSettings.rootfs_backend_confirmed = true
    TerminalSettings.working_Mode = distro.mode(state.rootMode || state.selectedBackendId == "chroot")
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
