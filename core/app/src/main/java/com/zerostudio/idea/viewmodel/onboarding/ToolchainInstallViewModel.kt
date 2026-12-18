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
import com.zerostudio.idea.environment.EnvironmentBootstrapWorker
import com.zerostudio.idea.environment.EnvironmentInstallWorker
import com.zerostudio.idea.repository.sdkmanager.models.SdkManifest
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.utils.Environment
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ToolchainInstallViewModel(application: Application) : AndroidViewModel(application) {

  private val _sdkmanJavaVersions = MutableStateFlow<List<String>>(emptyList())
  val sdkmanJavaVersions: StateFlow<List<String>> = _sdkmanJavaVersions.asStateFlow()

  private val _sdkmanInstalled = MutableStateFlow(false)
  val sdkmanInstalled: StateFlow<Boolean> = _sdkmanInstalled.asStateFlow()

  private val _sdkmanInstalling = MutableStateFlow(false)
  val sdkmanInstalling: StateFlow<Boolean> = _sdkmanInstalling.asStateFlow()

  private val _sdkmanError = MutableStateFlow<String?>(null)
  val sdkmanError: StateFlow<String?> = _sdkmanError.asStateFlow()

  private val _treeNodes = MutableStateFlow<List<SdkTreeNode>>(emptyList())
  val treeNodes: StateFlow<List<SdkTreeNode>> = _treeNodes.asStateFlow()

  private val _isLoading = MutableStateFlow(true)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

  private val _hasPendingChanges = MutableStateFlow(false)
  val hasPendingChanges: StateFlow<Boolean> = _hasPendingChanges.asStateFlow()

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
        _sdkmanError.value = null
      }.onFailure { error ->
        _sdkmanError.value = error.message ?: "Unable to read SDKMAN state"
      }
    }
  }

  fun beginSdkmanInstall() {
    Environment.init(getApplication())
    Environment.SDKMAN_INSTALL_MARKER.delete()
    Environment.SDKMAN_INSTALL_ERROR.delete()
    _sdkmanInstalling.value = true
    _sdkmanError.value = null
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + 20 * 60 * 1000L
        while (System.currentTimeMillis() < deadline) {
          if (Environment.SDKMAN_INSTALL_MARKER.isFile) return@withContext null
          if (Environment.SDKMAN_INSTALL_ERROR.isFile) {
            return@withContext Environment.SDKMAN_INSTALL_ERROR.readText().trim()
              .ifBlank { "SDKMAN installation failed" }
          }
          delay(1000)
        }
        "SDKMAN installation timed out. Check the Terminal RootFS session."
      }
      _sdkmanInstalling.value = false
      if (result != null) _sdkmanError.value = result
      refreshSdkmanState()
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
