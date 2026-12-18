/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.libcommons.TerminalCommand
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import com.zerostudio.idea.terminal.termux_exec.launchInternalTerminal
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.DebianRootfsCatalog
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private data class OnboardingRootfsDistro(
  val id: String,
  val title: String,
  val subtitle: String,
  val workingMode: Int,
  val rootWorkingMode: Int,
  val versions: List<String> = emptyList()
)

private val onboardingRootfsDistros = listOf(
  OnboardingRootfsDistro(
    id = "ubuntu",
    title = "Ubuntu",
    subtitle = "标准开发环境",
    workingMode = WorkingMode.UBUNTU,
    rootWorkingMode = WorkingMode.UBUNTU_ROOT,
    versions = UbuntuRootfsCatalog.supportedVersions.filterNot { it.startsWith("Debian ") }
  ),
  OnboardingRootfsDistro(
    id = "debian",
    title = "Debian",
    subtitle = "稳定发行版",
    workingMode = WorkingMode.DEBIAN,
    rootWorkingMode = WorkingMode.DEBIAN_ROOT,
    versions = DebianRootfsCatalog.supportedVersions
  ),
  OnboardingRootfsDistro(
    id = "alpine",
    title = "Alpine",
    subtitle = "轻量级环境",
    workingMode = WorkingMode.ALPINE,
    rootWorkingMode = WorkingMode.ALPINE_ROOT
  ),
  OnboardingRootfsDistro(
    id = "arch",
    title = "Arch Linux",
    subtitle = "滚动更新",
    workingMode = WorkingMode.ARCH,
    rootWorkingMode = WorkingMode.ARCH_ROOT
  )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingTerminalScreen(
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onTelemetry: (String) -> Unit
) {
  val context = LocalContext.current
  val haptic = LocalHapticFeedback.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val backends = remember { RootfsRuntimeBackend.available() }
  val initialWorkingMode = remember { TerminalSettings.working_Mode }
  val initialDistroId = remember { distroIdForWorkingMode(initialWorkingMode) }
  var selectedBackend by rememberSaveable { mutableStateOf(TerminalSettings.rootfs_execution_backend) }
  var selectedDistroId by rememberSaveable { mutableStateOf(initialDistroId) }
  var rootMode by rememberSaveable { mutableStateOf(isRootWorkingMode(initialWorkingMode)) }
  var selectedVersion by rememberSaveable {
    mutableStateOf(
      when (initialDistroId) {
        "ubuntu" -> TerminalSettings.linux_distribution_version
        "debian" -> TerminalSettings.debian_distribution_version
        else -> ""
      }
    )
  }
  var showConfiguration by rememberSaveable { mutableStateOf(false) }
  var showVersionOptions by rememberSaveable { mutableStateOf(false) }
  var runtimeReady by rememberSaveable { mutableStateOf(false) }
  var rootfsReady by rememberSaveable { mutableStateOf(false) }
  var sessionRequested by rememberSaveable { mutableStateOf(false) }
  var initializationError by rememberSaveable { mutableStateOf<String?>(null) }

  val distro = onboardingRootfsDistros.first { it.id == selectedDistroId }
  val selectedMode = distro.mode(rootMode)

  suspend fun refreshTerminalReadiness() {
    runCatching {
      withContext(Dispatchers.IO) {
        TerminalRuntimeBootstrap.ensureInitialized(context)
        applyTerminalRootfsSelection(selectedBackend, distro, selectedVersion, rootMode)
        Rootfs.isFilesDownloaded(selectedMode)
      }
    }.onSuccess { installed ->
      runtimeReady = true
      rootfsReady = installed
      if (installed) initializationError = null
    }.onFailure {
      initializationError = it.message ?: "终端运行环境检查失败"
    }
  }

  LaunchedEffect(Unit) {
    runCatching {
      withContext(Dispatchers.IO) { TerminalRuntimeBootstrap.ensureInitialized(context) }
    }.onSuccess {
      runtimeReady = true
      refreshTerminalReadiness()
    }.onFailure {
      initializationError = it.message ?: "终端运行时初始化失败"
    }
  }

  DisposableEffect(lifecycleOwner, selectedBackend, selectedDistroId, selectedVersion) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        // The terminal Activity owns rootfs installation and session startup.
        // Re-check its real filesystem state after the user returns here.
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(lifecycleOwner, selectedBackend, selectedDistroId, selectedVersion) {
    lifecycleOwner.lifecycle.currentState
    while (isActive) {
      if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
        refreshTerminalReadiness()
      }
      delay(2200)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(top = 8.dp, bottom = 8.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(22.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = RoundedCornerShape(16.dp)) {
          Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.padding(12.dp).size(26.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("终端初始化", style = MaterialTheme.typography.headlineMedium)
          Text(
            "准备 Terminal Runtime、Linux RootFS 与交互式终端会话。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("终端运行环境", style = MaterialTheme.typography.titleMedium)
            Text(
              "${distro.title} · ${selectedBackend.uppercase()}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary
            )
          }
          Text(
            if (rootfsReady) "已就绪" else if (runtimeReady) "等待 RootFS" else "初始化中",
            style = MaterialTheme.typography.labelSmall,
            color = if (rootfsReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
          )
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable {
              haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
              onTelemetry("SegmentTick")
              showConfiguration = !showConfiguration
            }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("配置 RootFS 与执行后端", style = MaterialTheme.typography.labelLarge)
          }
          Icon(
            if (showConfiguration) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null
          )
        }

        AnimatedVisibility(
          visible = showConfiguration,
          enter = expandVertically() + fadeIn(),
          exit = shrinkVertically() + fadeOut()
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("运行后端", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
              backends.forEach { backend ->
                SelectionChip(
                  label = when (backend) {
                    RootfsRuntimeBackend.PROOT -> "PRoot · 免 Root"
                    RootfsRuntimeBackend.PROROOT -> "ProRoot · 增强容器"
                  },
                  selected = selectedBackend == backend.id,
                  onClick = {
                    selectedBackend = backend.id
                    rootfsReady = false
                    sessionRequested = false
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onTelemetry("SegmentTick")
                  }
                )
              }
            }

            Text("运行身份", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
              SelectionChip(
                label = "普通用户",
                selected = !rootMode,
                onClick = {
                  rootMode = false
                  rootfsReady = false
                  sessionRequested = false
                  haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
              )
              SelectionChip(
                label = "Root 模式",
                selected = rootMode,
                onClick = {
                  rootMode = true
                  rootfsReady = false
                  sessionRequested = false
                  haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
              )
            }

            Text("Linux 发行版", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
              onboardingRootfsDistros.forEach { option ->
                SelectionChip(
                  label = option.title,
                  selected = selectedDistroId == option.id,
                  onClick = {
                    selectedDistroId = option.id
                    selectedVersion = option.versions.firstOrNull() ?: ""
                    rootfsReady = false
                    sessionRequested = false
                    showVersionOptions = false
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onTelemetry("SegmentTick")
                  }
                )
              }
            }

            if (distro.versions.isNotEmpty()) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    showVersionOptions = !showVersionOptions
                  }
                  .background(MaterialTheme.colorScheme.surfaceContainerLow)
                  .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  Text("发行版本", style = MaterialTheme.typography.labelLarge)
                  Text(selectedVersion, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Icon(if (showVersionOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
              }
              AnimatedVisibility(
                visible = showVersionOptions,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
              ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                  distro.versions.forEach { version ->
                    SelectionChip(
                      label = version,
                      selected = selectedVersion == version,
                      onClick = {
                        selectedVersion = version
                        rootfsReady = false
                        sessionRequested = false
                        showVersionOptions = false
                        haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                        onTelemetry("ToggleOn")
                      }
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text("终端会话", style = MaterialTheme.typography.titleMedium)
          if (rootfsReady) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
              Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
              Text("RootFS 已安装", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
          } else if (!runtimeReady) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          }
        }

        Text(
          when {
            rootfsReady -> "Linux RootFS 已验证。创建一次真实终端会话后即可继续安装工具链。"
            sessionRequested -> "终端应用已打开。请在 Terminal 中完成 RootFS 下载与部署，再返回此页面。"
            runtimeReady -> "Terminal Runtime 已准备。下一步由 terminal:app 负责 RootFS 下载、部署和会话创建。"
            else -> "正在准备终端运行时，请稍候。"
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        LiquidGlassSurface(
          modifier = Modifier.fillMaxWidth(),
          level = LiquidGlassLevel.CTA,
          shape = CircleShape
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(CircleShape)
              .clickable(enabled = runtimeReady) {
                haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                onTelemetry("ToggleOn")
                startTerminalSession(context, selectedBackend, distro, selectedVersion, rootMode)
                sessionRequested = true
              }
              .padding(horizontal = 16.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              if (rootfsReady) "打开终端会话" else "下载并初始化终端",
              style = MaterialTheme.typography.titleMedium
            )
            Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          }
        }

        if (initializationError != null) {
          Text(initializationError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        LiquidGlassSurface(
          level = LiquidGlassLevel.CARD,
          shape = RoundedCornerShape(14.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Text("zerostudio@android:~$ init-terminal", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
              when {
                rootfsReady -> "[ok] Terminal Runtime initialized\n[ok] ${distro.title} RootFS verified\n[ok] session launch available"
                sessionRequested -> "[wait] waiting for terminal installation to complete\n[hint] return here after RootFS deployment"
                runtimeReady -> "[ok] Terminal Runtime initialized\n[wait] RootFS is not installed"
                else -> "[boot] initializing terminal runtime..."
              },
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      SquircleProgressButton(
        currentStep = 2,
        width = 56.dp,
        icon = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescriptionText = "上一页，当前第 3 页",
        onClick = {
          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
          onTelemetry("SegmentTick")
          onPrevious()
        }
      )
      SquircleProgressButton(
        currentStep = 2,
        width = 176.dp,
        text = "继续配置",
        icon = Icons.Rounded.ChevronRight,
        contentDescriptionText = "进入工具链安装，第 3 页共 4 页",
        enabled = rootfsReady,
        onClick = {
          if (rootfsReady) {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry("ToggleOn")
            onNext()
          }
        }
      )
    }
  }
}

@Composable
private fun SelectionChip(label: String, selected: Boolean, onClick: () -> Unit) {
  LiquidGlassSurface(
    level = LiquidGlassLevel.PILL,
    shape = CircleShape
  ) {
    Row(
      modifier = Modifier
        .clip(CircleShape)
        .clickable(onClick = onClick)
        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
      Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}


private fun OnboardingRootfsDistro.mode(rootMode: Boolean): Int =
  if (rootMode) rootWorkingMode else workingMode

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

private suspend fun applyTerminalRootfsSelection(
  backendId: String,
  distro: OnboardingRootfsDistro,
  version: String,
  rootMode: Boolean
) {
  TerminalSettings.rootfs_execution_backend = backendId
  TerminalSettings.working_Mode = distro.mode(rootMode)
  when (distro.id) {
    "ubuntu" -> TerminalSettings.linux_distribution_version = version
    "debian" -> TerminalSettings.debian_distribution_version = version
  }
}

private fun startTerminalSession(
  context: Context,
  backendId: String,
  distro: OnboardingRootfsDistro,
  version: String,
  rootMode: Boolean
) {
  TerminalRuntimeBootstrap.attach(context)
  TerminalSettings.rootfs_execution_backend = backendId
  TerminalSettings.working_Mode = distro.mode(rootMode)
  when (distro.id) {
    "ubuntu" -> TerminalSettings.linux_distribution_version = version
    "debian" -> TerminalSettings.debian_distribution_version = version
  }

  val command = TerminalCommand(
    alpine = distro.id == "alpine",
    shell = "/system/bin/sh",
    args = arrayOf("-c", "true"),
    id = "zerostudio-onboarding-${UUID.randomUUID()}",
    workingMode = distro.mode(rootMode),
    workingDir = context.filesDir.absolutePath,
    rootfsCommand = "printf '%s\\n' '[ZeroStudio] RootFS terminal session is ready'; uname -a; command -v bash"
  )
  launchInternalTerminal(context, command)
}
