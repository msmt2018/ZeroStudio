/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.fragments.onboarding

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.appintro.SlidePolicy
import com.google.gson.Gson
import com.zerostudio.idea.R
import com.zerostudio.idea.common.ui.theme.ZeroStudioTheme
import com.zerostudio.idea.activities.OnboardingActivity
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.flow.event.android.lifecycle.LifecycleEventCollector
import com.zerostudio.idea.flow.event.android.lifecycle.LifecycleSubscription
import com.zerostudio.idea.flow.event.contracts.network.ConnectivityChanged
import com.zerostudio.idea.flow.event.contracts.network.NetworkTransportType
import com.zerostudio.idea.flow.event.network.ConnectivityEventBridge
import com.zerostudio.idea.repository.sdkmanager.models.SdkManifest
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.environment.EnvironmentBootstrapWorker
import com.zerostudio.idea.environment.EnvironmentInstallWorker
import com.zerostudio.idea.utils.ConnectionInfo
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.flashError
import com.zerostudio.idea.utils.getConnectionInfo
import com.zerostudio.idea.terminal.libcommons.TerminalCommand
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.termux_exec.launchInternalTerminal
import kotlinx.coroutines.delay
import java.net.HttpURLConnection
import java.net.URL
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** 专门针对引导页的精简版 ViewModel (支持 GitHub 镜像参数) */
class OdSdkSetupViewModel(application: Application) : AndroidViewModel(application) {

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

  init {
    loadData()
    refreshSdkmanState()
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
          versionsFile.readLines().map(String::trim)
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

          fun applyMirror(url: String): String {
            return if (mirrorUrl.isNotEmpty() && url.startsWith("https://github.com"))
                mirrorUrl + url
            else url
          }

          // Android SDK (强制)
          val sdkUrl = manifest.androidSdk
          if (!sdkUrl.isNullOrBlank() && sdkUrl.lowercase() != "x") {
            rootNodes.add(
                SdkTreeNode(
                    name = "Android SDK Platform",
                    revision = "Latest",
                    downloadUrl = applyMirror(sdkUrl),
                    componentType = "android-sdk",
                    checkedState = ToggleableState.On,
                )
            )
          }

          // Cmdline Tools (强制)
          val cmdUrl = manifest.cmdlineTools
          if (!cmdUrl.isNullOrBlank() && cmdUrl.lowercase() != "x") {
            rootNodes.add(
                SdkTreeNode(
                    name = "Command-line Tools",
                    revision = "Latest",
                    downloadUrl = applyMirror(cmdUrl),
                    componentType = "cmdline-tools",
                    checkedState = ToggleableState.On,
                )
            )
          }

          // Build Tools
          manifest.buildTools?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "Build-Tools", isGroup = true, isExpanded = false)
            map.forEach { (k, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val ver = normalizeVersion(k)
                group.children.add(
                    SdkTreeNode(
                        name = "Build-Tools $ver",
                        revision = ver,
                        downloadUrl = applyMirror(url),
                        componentType = "build-tools",
                        parent = group,
                    )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            // 默认勾选最新
            group.children.firstOrNull()?.let { it.checkedState = ToggleableState.On }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }

          // Platform Tools (特定推荐 35.0.2)
          manifest.platformTools?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "Platform-Tools", isGroup = true, isExpanded = false)
            map.forEach { (k, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val ver = normalizeVersion(k)
                group.children.add(
                    SdkTreeNode(
                        name = "Platform-Tools $ver",
                        revision = ver,
                        downloadUrl = applyMirror(url),
                        componentType = "platform-tools",
                        parent = group,
                    )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            val targetNode =
                group.children.find { it.revision == "35.0.2" } ?: group.children.firstOrNull()
            targetNode?.let { it.checkedState = ToggleableState.On }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }

          // NDK
          manifest.androidNdk?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "NDK (Side by side)", isGroup = true, isExpanded = false)
            map.forEach { (k, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val ver = normalizeVersion(k)
                group.children.add(
                    SdkTreeNode(
                        name = "NDK $ver",
                        revision = ver,
                        downloadUrl = applyMirror(url),
                        componentType = "ndk",
                        parent = group,
                    )
                )
              }
            }
            group.children.sortWith { a, b -> compareVersionDesc(a.revision, b.revision) }
            group.updateParentState()
            if (group.children.isNotEmpty()) rootNodes.add(group)
          }

          // CMake
          manifest.androidCmake?.get(queryArch)?.let { map ->
            val group = SdkTreeNode(name = "CMake", isGroup = true, isExpanded = false)
            map.forEach { (k, url) ->
              if (url.isNotBlank() && url.lowercase() != "x") {
                val ver = normalizeVersion(k)
                group.children.add(
                    SdkTreeNode(
                        name = "CMake $ver",
                        revision = ver,
                        downloadUrl = applyMirror(url),
                        componentType = "cmake",
                        parent = group,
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
      } catch (e: Exception) {
        e.printStackTrace()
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
              if (mirrorUrl.isNotEmpty() && baseUrl.startsWith("https://github.com"))
                  mirrorUrl + baseUrl
              else baseUrl

          val url = URL(targetUrl)
          val connection = url.openConnection() as HttpURLConnection
          connection.connectTimeout = 10000
          connection.readTimeout = 10000
          if (connection.responseCode == 200) {
            val json = connection.inputStream.bufferedReader().readText()
            Gson().fromJson(json, SdkManifest::class.java)
          } else null
        } catch (e: Exception) {
          null
        }
      }

  private fun getArch(): String = IDEBuildConfigProvider.getInstance().cpuArch.name.lowercase()

  fun triggerPendingChangesCheck() {
    var hasChanges = false
    fun checkNode(node: SdkTreeNode) {
      if (!node.isGroup) {
        if (node.checkedState == ToggleableState.On) {
          hasChanges = true
        }
      }
      node.children.forEach { checkNode(it) }
    }
    _treeNodes.value.forEach { checkNode(it) }
    _hasPendingChanges.value = hasChanges
  }

  private fun checkPendingChanges() {
    triggerPendingChangesCheck()
  }

  fun getInstallTasks(): List<SdkTreeNode> {
    val toInstall = mutableListOf<SdkTreeNode>()
    fun collect(node: SdkTreeNode) {
      if (!node.isGroup && node.checkedState == ToggleableState.On) {
        toInstall.add(node)
      }
      node.children.forEach { collect(it) }
    }
    _treeNodes.value.forEach { collect(it) }
    return toInstall
  }
}

