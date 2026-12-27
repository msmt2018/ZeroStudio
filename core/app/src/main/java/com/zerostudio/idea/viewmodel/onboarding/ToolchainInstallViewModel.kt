/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.viewmodel.onboarding

import android.app.Application
import androidx.compose.ui.state.ToggleableState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.zerostudio.idea.repository.sdkmanager.models.SdkManifest
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallCoordinator
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainDeploymentPhase
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.utils.Environment
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ToolchainInstallUiState(
  val isInstalling: Boolean = false,
  val progress: Float = 0f,
  val phase: ToolchainDeploymentPhase = ToolchainDeploymentPhase.IDLE,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = -1L,
  val logLines: List<String> = emptyList(),
  val isComplete: Boolean = false,
  val error: String? = null
)

class ToolchainInstallViewModel(application: Application) : AndroidViewModel(application) {

  private val _sdkmanJavaVersions = MutableStateFlow<List<String>>(emptyList())
  val sdkmanJavaVersions: StateFlow<List<String>> = _sdkmanJavaVersions.asStateFlow()

  private val _sdkmanInstalled = MutableStateFlow(false)
  val sdkmanInstalled: StateFlow<Boolean> = _sdkmanInstalled.asStateFlow()

  private val _sdkmanError = MutableStateFlow<String?>(null)
  val sdkmanError: StateFlow<String?> = _sdkmanError.asStateFlow()

  private val _sdkmanSelectedJavaVersion = MutableStateFlow<String?>(null)
  val sdkmanSelectedJavaVersion: StateFlow<String?> = _sdkmanSelectedJavaVersion.asStateFlow()

  private val _treeNodes = MutableStateFlow<List<SdkTreeNode>>(emptyList())
  val treeNodes: StateFlow<List<SdkTreeNode>> = _treeNodes.asStateFlow()

  private val _isLoading = MutableStateFlow(true)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

  private val _hasPendingChanges = MutableStateFlow(false)
  val hasPendingChanges: StateFlow<Boolean> = _hasPendingChanges.asStateFlow()

  private val _installState = MutableStateFlow(ToolchainInstallUiState())
  val installState: StateFlow<ToolchainInstallUiState> = _installState.asStateFlow()

  private var currentMirror: String = ""

  init {
    loadData()
    refreshSdkmanState()
  }

  private fun normalizeVersion(rawVersion: String): String {
    val noPrefix = rawVersion.trimStart('_', '-')
    return noPrefix.replace("_", ".").trimStart('.')
  }

  private fun compareVersionDesc(a: String, b: String): Int {
    val ap = a.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
    val bp = b.split('.', '-', '_').mapNotNull { it.toIntOrNull() }
    val max = maxOf(ap.size, bp.size)
    for (i in 0 until max) {
      val av = ap.getOrElse(i) { 0 }
      val bv = bp.getOrElse(i) { 0 }
      if (av != bv) return bv.compareTo(av)
    }
    return b.compareTo(a)
  }

  fun setSdkmanError(message: String?) {
    _sdkmanError.value = message
  }

  fun selectSdkmanJavaVersion(version: String) {
    if (SdkmanJavaCatalog.contains(version)) {
      _sdkmanSelectedJavaVersion.value = version
      _sdkmanError.value = null
    }
  }

  fun refreshSdkmanState() {
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        Environment.init(getApplication())
        _sdkmanJavaVersions.value = SdkmanJavaCatalog.releases.map { it.identifier }
        _sdkmanInstalled.value = Environment.SDKMAN_INIT_SCRIPT.isFile
        _sdkmanSelectedJavaVersion.value =
          java.io.File(Environment.SDKMAN_DIR, "java-selected.txt")
            .takeIf { it.isFile }
            ?.readText()?.trim()?.takeIf { SdkmanJavaCatalog.contains(it) }
            ?: _sdkmanSelectedJavaVersion.value
            ?: SdkmanJavaCatalog.DEFAULT_IDENTIFIER
        _sdkmanError.value = null
      }.onFailure { error ->
        _sdkmanError.value = error.message ?: "Unable to read SDKMAN state"
      }
    }
  }

  fun loadData(mirrorUrl: String = currentMirror) {
    currentMirror = mirrorUrl
    viewModelScope.launch {
      _isLoading.value = true
      try {
        val rootNodes = mutableListOf<SdkTreeNode>()
        val manifest = fetchManifest(mirrorUrl)

        if (manifest != null) {
          val arch = getArch()
          val queryArch = if (arch == "armv7l" || arch == "armv8l") "arm" else arch

          fun applyMirror(url: String): String =
            if (mirrorUrl.isNotEmpty() && url.startsWith("https://github.com")) mirrorUrl + url else url

          val sdkUrl = manifest.androidSdk
          if (!sdkUrl.isNullOrBlank() && sdkUrl.lowercase() != "x") {
            rootNodes.add(
              SdkTreeNode(
                name = "Android SDK Platform",
                revision = "Latest",
                downloadUrl = applyMirror(sdkUrl),
                componentType = "android-sdk",
                checkedState = ToggleableState.On
              )
            )
          }

          val cmdUrl = manifest.cmdlineTools
          if (!cmdUrl.isNullOrBlank() && cmdUrl.lowercase() != "x") {
            rootNodes.add(
              SdkTreeNode(
                name = "Command-line Tools",
                revision = "Latest",
                downloadUrl = applyMirror(cmdUrl),
                componentType = "cmdline-tools",
                checkedState = ToggleableState.On
              )
            )
          }

          manifest.buildTools?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "Build-Tools", isGroup = true, isExpanded = false)
            map.forEach { (key, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val revision = normalizeVersion(key)
                group.children.add(
                  SdkTreeNode(
                    name = "Build-Tools $revision",
                    revision = revision,
                    downloadUrl = applyMirror(url),
                    componentType = "build-tools",
                    parent = group
                  )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            group.children.firstOrNull()?.let { it.checkedState = ToggleableState.On }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }

          manifest.platformTools?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "Platform-Tools", isGroup = true, isExpanded = false)
            map.forEach { (key, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val revision = normalizeVersion(key)
                group.children.add(
                  SdkTreeNode(
                    name = "Platform-Tools $revision",
                    revision = revision,
                    downloadUrl = applyMirror(url),
                    componentType = "platform-tools",
                    parent = group
                  )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            (group.children.find { it.revision == "35.0.2" } ?: group.children.firstOrNull())
              ?.let { it.checkedState = ToggleableState.On }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }

          manifest.androidNdk?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "NDK (Side by side)", isGroup = true, isExpanded = false)
            map.forEach { (key, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val revision = normalizeVersion(key)
                group.children.add(
                  SdkTreeNode(
                    name = "NDK $revision",
                    revision = revision,
                    downloadUrl = applyMirror(url),
                    componentType = "ndk",
                    parent = group
                  )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }

          manifest.androidCmake?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "CMake", isGroup = true, isExpanded = false)
            map.forEach { (key, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val revision = normalizeVersion(key)
                group.children.add(
                  SdkTreeNode(
                    name = "CMake $revision",
                    revision = revision,
                    downloadUrl = applyMirror(url),
                    componentType = "cmake",
                    parent = group
                  )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }
        }

        _treeNodes.value = rootNodes
        checkPendingChanges()
      } catch (error: Exception) {
        error.printStackTrace()
      } finally {
        _isLoading.value = false
      }
    }
  }

  private suspend fun fetchManifest(mirrorUrl: String): SdkManifest? =
    withContext(Dispatchers.IO) {
      try {
        val baseUrl =
          "https://github.com/msmt2018/SDK-tool-for-Android-platform/releases/download/IDESdkDownJson2.3/manifest.json"
        val targetUrl =
          if (mirrorUrl.isNotEmpty() && baseUrl.startsWith("https://github.com")) mirrorUrl + baseUrl
          else baseUrl
        val connection = URL(targetUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        if (connection.responseCode == 200) {
          connection.inputStream.bufferedReader().use { reader ->
            Gson().fromJson(reader.readText(), SdkManifest::class.java)
          }
        } else null
      } catch (_: Exception) {
        null
      }
    }

  private fun getArch(): String =
    IDEBuildConfigProvider.getInstance().cpuArch.name.lowercase()

  fun triggerPendingChangesCheck() {
    var hasChanges = false
    fun checkNode(node: SdkTreeNode) {
      if (!node.isGroup && node.checkedState == ToggleableState.On) hasChanges = true
      node.children.forEach(::checkNode)
    }
    _treeNodes.value.forEach(::checkNode)
    _hasPendingChanges.value = hasChanges
  }

  private fun checkPendingChanges() {
    triggerPendingChangesCheck()
  }


  fun resetInstallState() {
    if (_installState.value.isInstalling) return
    _installState.value = ToolchainInstallUiState()
  }

  fun installToolchain(
    options: ToolchainInstallOptions,
    terminalViewModel: TerminalInitializationViewModel
  ) {
    if (_installState.value.isInstalling) return

    selectSdkNode("build-tools", options.buildTools)
    selectSdkNode("ndk", options.ndkRevision)
    selectSdkNode("cmake", options.cmakeRevision)
    triggerPendingChangesCheck()
    val tasks = getInstallTasks()
    if (tasks.isEmpty()) {
      _installState.value = ToolchainInstallUiState(error = "SDK manifest returned no installable components.")
      return
    }

    _installState.value = ToolchainInstallUiState(
      isInstalling = true,
      progress = 0f,
      phase = ToolchainDeploymentPhase.PREPARING_RUNTIME
    )
    viewModelScope.launch {
      try {
        terminalViewModel.launchBackgroundOperation(
          title = "ZeroStudio 环境部署",
          initialText = ToolchainDeploymentPhase.PREPARING_RUNTIME.label
        ) { reportNotification ->
          try {
            ToolchainInstallCoordinator(getApplication()).install(
              tasks = tasks,
              options = options,
              backendId = terminalViewModel.selectedBackendId(),
              rootAccessConfirmed = terminalViewModel.isChrootRootAccessConfirmed(),
              prepareRootfs = { command, environment, progress, stage, download, log ->
                terminalViewModel.prepareRootfs(
                  rootfsCommand = command,
                  extraEnvironmentOverrides = environment,
                  onProgress = progress,
                  onStage = stage,
                  onDownloadProgress = download,
                  onLog = log,
                )
              },
              isRootfsInstalled = terminalViewModel::isSelectedRootfsInstalled,
              createBuildSession = terminalViewModel::createOnboardingBuildSession,
              onProgress = { progress ->
                _installState.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
              },
              onPhase = { phase ->
                _installState.update {
                  it.copy(
                    phase = phase,
                    downloadedBytes = 0L,
                    totalBytes = -1L
                  )
                }
                reportNotification(phase.label, null)
              },
              onDownloadProgress = { downloaded, total ->
                _installState.update {
                  it.copy(downloadedBytes = downloaded, totalBytes = total)
                }
                val phaseLabel = _installState.value.phase.label
                val detail = if (total > 0L) {
                  "$phaseLabel · ${formatBytes(downloaded)} / ${formatBytes(total)}"
                } else {
                  "$phaseLabel · 已下载 ${formatBytes(downloaded)}"
                }
                val percent = if (total > 0L) {
                  ((downloaded.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                } else {
                  null
                }
                reportNotification(detail, percent)
              },
              onLog = { line ->
                _installState.update { current ->
                  current.copy(logLines = (current.logLines + line).takeLast(100))
                }
              }
            )
            _installState.update {
              it.copy(
                isInstalling = false,
                progress = 1f,
                phase = ToolchainDeploymentPhase.READY,
                isComplete = true,
                error = null
              )
            }
            refreshSdkmanState()
          } catch (cancelled: CancellationException) {
            _installState.update {
              it.copy(
                isInstalling = false,
                phase = ToolchainDeploymentPhase.CANCELLED,
                error = "后台部署任务已暂停"
              )
            }
            throw cancelled
          } catch (error: Exception) {
            _installState.update {
              it.copy(
                isInstalling = false,
                phase = ToolchainDeploymentPhase.FAILED,
                isComplete = false,
                error = error.message ?: "Toolchain installation failed"
              )
            }
            throw error
          }
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        _installState.update {
          it.copy(
            isInstalling = false,
            phase = ToolchainDeploymentPhase.FAILED,
            isComplete = false,
            error = error.message ?: "Unable to start background deployment"
          )
        }
      }
    }
  }

  private fun formatBytes(bytes: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
      value /= 1024.0
      unit++
    }
    return String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit])
  }

  private fun selectSdkNode(component: String, revision: String) {
    fun update(node: SdkTreeNode) {
      if (node.isGroup) {
        node.children.forEach { child ->
          if (child.componentType == component) {
            child.checkedState = if (child.revision == revision) ToggleableState.On else ToggleableState.Off
          }
        }
        node.updateParentState()
      } else if (node.componentType == component) {
        node.checkedState = if (node.revision == revision) ToggleableState.On else ToggleableState.Off
      }
      node.children.forEach(::update)
    }
    _treeNodes.value.forEach(::update)
  }

  fun getInstallTasks(): List<SdkTreeNode> {
    val toInstall = mutableListOf<SdkTreeNode>()
    fun collect(node: SdkTreeNode) {
      if (!node.isGroup && node.checkedState == ToggleableState.On) toInstall.add(node)
      node.children.forEach(::collect)
    }
    _treeNodes.value.forEach(::collect)
    return toInstall
  }
}
