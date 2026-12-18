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
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanRootfsCoordinator
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.utils.Environment
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ToolchainInstallUiState(
  val isInstalling: Boolean = false,
  val progress: Float = 0f,
  val logLines: List<String> = emptyList(),
  val isComplete: Boolean = false,
  val error: String? = null
)

class ToolchainInstallViewModel(application: Application) : AndroidViewModel(application) {

  private val _sdkmanJavaVersions = MutableStateFlow<List<String>>(emptyList())
  val sdkmanJavaVersions: StateFlow<List<String>> = _sdkmanJavaVersions.asStateFlow()

  private val _sdkmanInstalled = MutableStateFlow(false)
  val sdkmanInstalled: StateFlow<Boolean> = _sdkmanInstalled.asStateFlow()

  private val _sdkmanInstalling = MutableStateFlow(false)
  val sdkmanInstalling: StateFlow<Boolean> = _sdkmanInstalling.asStateFlow()

  private val _sdkmanError = MutableStateFlow<String?>(null)
  val sdkmanError: StateFlow<String?> = _sdkmanError.asStateFlow()

  private val _sdkmanJavaInstallingVersion = MutableStateFlow<String?>(null)
  val sdkmanJavaInstallingVersion: StateFlow<String?> = _sdkmanJavaInstallingVersion.asStateFlow()

  private val _sdkmanSelectedJavaVersion = MutableStateFlow<String?>(null)
  val sdkmanSelectedJavaVersion: StateFlow<String?> = _sdkmanSelectedJavaVersion.asStateFlow()

  private val sdkmanCoordinator by lazy { SdkmanRootfsCoordinator(getApplication()) }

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

  fun refreshSdkmanState() {
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        Environment.init(getApplication())
        val versionsFile = Environment.SDKMAN_JAVA_VERSIONS_FILE
        val versions = if (versionsFile.isFile) {
          versionsFile.readLines()
            .map(String::trim)
            .filter { it.matches(Regex("[0-9][A-Za-z0-9._+\\-]*")) }
            .distinct()
        } else emptyList()
        _sdkmanJavaVersions.value = versions
        _sdkmanInstalled.value = Environment.SDKMAN_INIT_SCRIPT.isFile
        _sdkmanSelectedJavaVersion.value = java.io.File(Environment.SDKMAN_DIR, "java-selected.txt")
          .takeIf { it.isFile }
          ?.readText()?.trim()?.takeIf { it.isNotBlank() }
        _sdkmanError.value = null
      }.onFailure { error ->
        _sdkmanError.value = error.message ?: "Unable to read SDKMAN state"
      }
    }
  }

  fun installSdkman() {
    if (_sdkmanInstalling.value) return
    Environment.init(getApplication())
    Environment.SDKMAN_INSTALL_MARKER.delete()
    Environment.SDKMAN_INSTALL_ERROR.delete()

    val launchError = sdkmanCoordinator.installSdkman()
    if (launchError != null) {
      _sdkmanError.value = launchError
      return
    }

    _sdkmanInstalling.value = true
    _sdkmanError.value = null
    viewModelScope.launch {
      val result = awaitSdkmanMarkers(
        done = Environment.SDKMAN_INSTALL_MARKER,
        error = Environment.SDKMAN_INSTALL_ERROR,
        timeoutMillis = 20 * 60 * 1000L
      )
      _sdkmanInstalling.value = false
      if (result != null) _sdkmanError.value = result
      refreshSdkmanState()
    }
  }

  fun refreshSdkmanJavaVersions() {
    Environment.init(getApplication())
    val marker = sdkmanCoordinator.javaListRefreshMarker()
    marker.delete()
    val launchError = sdkmanCoordinator.refreshJavaVersions()
    if (launchError != null) {
      _sdkmanError.value = launchError
      return
    }
    viewModelScope.launch {
      val result = awaitSdkmanMarkers(
        done = marker,
        timeoutMillis = 3 * 60 * 1000L
      )
      if (result != null) _sdkmanError.value = result
      refreshSdkmanState()
    }
  }

  fun installSdkmanJava(version: String) {
    if (_sdkmanJavaInstallingVersion.value != null) return
    val launchError = sdkmanCoordinator.installJava(version)
    if (launchError != null) {
      _sdkmanError.value = launchError
      return
    }

    Environment.init(getApplication())
    val done = sdkmanCoordinator.javaDoneMarker(version)
    val error = sdkmanCoordinator.javaErrorMarker(version)
    _sdkmanJavaInstallingVersion.value = version
    _sdkmanError.value = null
    viewModelScope.launch {
      val result = awaitSdkmanMarkers(done = done, error = error, timeoutMillis = 30 * 60 * 1000L)
      _sdkmanJavaInstallingVersion.value = null
      if (result != null) _sdkmanError.value = result
      refreshSdkmanState()
    }
  }

  private suspend fun awaitSdkmanMarkers(
    done: java.io.File,
    error: java.io.File? = null,
    timeoutMillis: Long
  ): String? = withContext(Dispatchers.IO) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
      if (done.isFile) return@withContext null
      if (error?.isFile == true) {
        return@withContext error.readText().trim().ifBlank { "SDKMAN operation failed" }
      }
      delay(1000)
    }
    "SDKMAN operation timed out. Check the Terminal RootFS session."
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

  fun installToolchain(options: ToolchainInstallOptions) {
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

    _installState.value = ToolchainInstallUiState(isInstalling = true, progress = 0f)
    viewModelScope.launch {
      runCatching {
        ToolchainInstallCoordinator(getApplication()).install(
          tasks = tasks,
          options = options,
          onProgress = { progress ->
            _installState.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
          },
          onLog = { line ->
            _installState.update { current ->
              current.copy(logLines = (current.logLines + line).takeLast(100))
            }
          }
        )
      }.onSuccess {
        _installState.update { it.copy(isInstalling = false, progress = 1f, isComplete = true, error = null) }
      }.onFailure { error ->
        _installState.update {
          it.copy(
            isInstalling = false,
            isComplete = false,
            error = error.message ?: "Toolchain installation failed"
          )
        }
      }
    }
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
