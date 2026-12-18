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
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.state.ToggleableState
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.getWorkInfosForUniqueWorkFlow
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.environment.EnvironmentBootstrapWorker
import com.zerostudio.idea.environment.EnvironmentInstallWorker
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.libcommons.TerminalCommand
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import com.zerostudio.idea.terminal.termux_exec.launchInternalTerminal
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.executioncommand.TermuxCommand
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingToolchainScreen(
  setupViewModel: ToolchainInstallViewModel,
  onPrevious: () -> Unit,
  onFinish: () -> Unit,
  onTelemetry: (String) -> Unit
) {
  val context = LocalContext.current
  val haptic = LocalHapticFeedback.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()
  val nodes by setupViewModel.treeNodes.collectAsState()
  val loading by setupViewModel.isLoading.collectAsState()
  val sdkmanVersions by setupViewModel.sdkmanJavaVersions.collectAsState()
  val sdkmanInstalled by setupViewModel.sdkmanInstalled.collectAsState()
  val sdkmanInstalling by setupViewModel.sdkmanInstalling.collectAsState()
  val sdkmanError by setupViewModel.sdkmanError.collectAsState()

  var selectedSdk by rememberSaveable { mutableStateOf("37.1") }
  var selectedBuildTools by rememberSaveable { mutableStateOf("37.0.0") }
  var selectedNdk by rememberSaveable { mutableStateOf("29.0.14206865") }
  var selectedCmake by rememberSaveable { mutableStateOf("3.31.1") }
  var selectedJdk by rememberSaveable { mutableStateOf("21") }
  var installGit by rememberSaveable { mutableStateOf(true) }
  var installSsh by rememberSaveable { mutableStateOf(true) }
  var applyNdkFix by rememberSaveable { mutableStateOf(true) }
  var applyCmakePatch by rememberSaveable { mutableStateOf(true) }
  var advancedOptionsExpanded by rememberSaveable { mutableStateOf(false) }
  var expandedDropdown by rememberSaveable { mutableStateOf<String?>(null) }
  var isInstalling by rememberSaveable { mutableStateOf(false) }
  var installComplete by rememberSaveable { mutableStateOf(false) }
  var installError by rememberSaveable { mutableStateOf<String?>(null) }
  var installProgress by rememberSaveable { mutableStateOf(0f) }
  val logs = remember { mutableStateListOf<String>() }

  val buildToolsGroup = nodes.firstOrNull { it.componentType == "build-tools" || it.name == "Build-Tools" }
  val ndkGroup = nodes.firstOrNull { it.componentType == "ndk" || it.name.startsWith("NDK") }
  val cmakeGroup = nodes.firstOrNull { it.componentType == "cmake" || it.name == "CMake" }
  val buildToolsOptions = buildToolsGroup?.children?.map { it.revision }?.takeIf { it.isNotEmpty() }
    ?: listOf("37.0.0", "36.0.0", "35.0.0")
  val ndkOptions = ndkGroup?.children?.map { it.revision }?.takeIf { it.isNotEmpty() }
    ?: listOf("29.0.14206865", "28.2.13676358", "27.2.12479018")
  val cmakeOptions = cmakeGroup?.children?.map { it.revision }?.takeIf { it.isNotEmpty() }
    ?: listOf("3.31.1", "3.30.5", "3.22.1")

  androidx.compose.runtime.LaunchedEffect(nodes) {
    if (buildToolsGroup?.children?.none { it.revision == selectedBuildTools } == true) {
      selectedBuildTools = buildToolsOptions.first()
    }
    if (ndkGroup?.children?.none { it.revision == selectedNdk } == true) {
      selectedNdk = ndkOptions.first()
    }
    if (cmakeGroup?.children?.none { it.revision == selectedCmake } == true) {
      selectedCmake = cmakeOptions.first()
    }
  }

  androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) setupViewModel.refreshSdkmanState()
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(top = 8.dp, bottom = 8.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = RoundedCornerShape(12.dp)) {
            Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.padding(10.dp).size(22.dp), tint = MaterialTheme.colorScheme.primary)
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("SDK 与工具链", style = MaterialTheme.typography.headlineMedium)
            Text("为每个构建工具选择目标版本与附加环境。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
        Text(
          "默认启用 NDK 与 CMake 兼容性补丁；可在高级安装选项中调整。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text("SDK 与构建工具链", style = MaterialTheme.typography.titleMedium)
          Text(
            if (loading) "正在读取清单…" else "已选 4 项 · 当前构建配置",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
          )
        }
        ToolchainDropdownRow(
          title = "Android SDK Platform",
          subtitle = "必选核心组件",
          currentValue = "API $selectedSdk",
          expanded = expandedDropdown == "sdk",
          options = listOf("37.1", "37.0", "36"),
          onToggle = { expandedDropdown = if (expandedDropdown == "sdk") null else "sdk" },
          onSelect = { selectedSdk = it; installComplete = false; expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "Build-Tools",
          subtitle = "aapt2 / d8 / d8 desugaring",
          currentValue = selectedBuildTools,
          expanded = expandedDropdown == "build-tools",
          options = buildToolsOptions,
          onToggle = { expandedDropdown = if (expandedDropdown == "build-tools") null else "build-tools" },
          onSelect = { selectedBuildTools = it; installComplete = false; expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "Android NDK",
          subtitle = "Side-by-side 原生编译链",
          currentValue = selectedNdk.let { if (it.startsWith("29.")) "r29" else if (it.startsWith("27.2")) "r27c" else it },
          expanded = expandedDropdown == "ndk",
          options = ndkOptions,
          onToggle = { expandedDropdown = if (expandedDropdown == "ndk") null else "ndk" },
          onSelect = { selectedNdk = it; installComplete = false; expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "CMake",
          subtitle = "原生 C/C++ 构建系统",
          currentValue = selectedCmake,
          expanded = expandedDropdown == "cmake",
          options = cmakeOptions,
          onToggle = { expandedDropdown = if (expandedDropdown == "cmake") null else "cmake" },
          onSelect = { selectedCmake = it; installComplete = false; expandedDropdown = null }
        )
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Column(modifier = Modifier.weight(1f)) {
            Text("OpenJDK", style = MaterialTheme.typography.titleMedium)
            Text("由 Terminal Runtime 对应的 Termux 环境安装与校验", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text("JDK $selectedJdk LTS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
          listOf("21", "17").forEach { version ->
            ToolchainChoiceChip(
              label = "JDK $version",
              selected = selectedJdk == version,
              onClick = {
                selectedJdk = version
                installComplete = false
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onTelemetry("SegmentTick")
              }
            )
          }
        }
      }
    }

    ToolchainAdvancedOptions(
      expanded = advancedOptionsExpanded,
      onExpandedChange = { advancedOptionsExpanded = it },
      installGit = installGit,
      onInstallGitChange = { installGit = it; installComplete = false },
      installSsh = installSsh,
      onInstallSshChange = { installSsh = it; installComplete = false },
      applyNdkFix = applyNdkFix,
      onApplyNdkFixChange = { applyNdkFix = it; installComplete = false },
      applyCmakePatch = applyCmakePatch,
      onApplyCmakePatchChange = { applyCmakePatch = it; installComplete = false }
    )

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column {
            Text("SDKMAN · Linux Java 管理", style = MaterialTheme.typography.titleMedium)
            Text("安装到共享 app-private 路径，并挂载到当前 RootFS。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          if (sdkmanInstalled) {
            Icon(Icons.Rounded.Check, contentDescription = "SDKMAN 已安装", tint = MaterialTheme.colorScheme.primary)
          }
        }

        if (!sdkmanInstalled) {
          LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .clickable(enabled = !sdkmanInstalling) {
                  installSdkmanInRootfs(context, setupViewModel)
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(if (sdkmanInstalling) "正在安装 SDKMAN…" else "安装 SDKMAN 并读取 Java 版本", style = MaterialTheme.typography.labelLarge)
              if (sdkmanInstalling) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              else Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
          }
        } else {
          var versionsExpanded by rememberSaveable { mutableStateOf(false) }
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(MaterialTheme.colorScheme.surfaceContainerLow)
              .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).clickable { versionsExpanded = !versionsExpanded }) {
              Text("可用 Java / JDK 版本", style = MaterialTheme.typography.labelLarge)
              Text("${sdkmanVersions.size} 个版本", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { refreshSdkmanJavaVersionsInRootfs(context, setupViewModel) }) {
              Text("刷新")
            }
            Icon(
              if (versionsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = "展开或收起版本列表",
              modifier = Modifier.clickable { versionsExpanded = !versionsExpanded }
            )
          }
          AnimatedVisibility(versionsExpanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              if (sdkmanVersions.isEmpty()) {
                Text("暂无缓存版本列表，请点击“刷新”从当前 RootFS 查询 SDKMAN。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              sdkmanVersions.forEach { version ->
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { installSdkmanJavaInRootfs(context, version, setupViewModel) }
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(version, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                  Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
            }
          }
        }
        if (sdkmanError != null) {
          Text(sdkmanError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
      }
    }

    if (isInstalling || logs.isNotEmpty()) {
      LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(18.dp)) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isInstalling) "正在安装工具链" else if (installComplete) "工具链安装完成" else "安装日志", style = MaterialTheme.typography.titleSmall)
            Text("${(installProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          }
          androidx.compose.material3.LinearProgressIndicator(progress = { installProgress }, modifier = Modifier.fillMaxWidth())
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            logs.takeLast(8).forEach { line ->
              Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }
    }

    if (installError != null) {
      Text(installError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CTA, shape = CircleShape) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(CircleShape)
          .clickable(enabled = !isInstalling && !installComplete) {
            scope.launch {
              isInstalling = true
              installError = null
              installProgress = 0.02f
              logs.clear()
              logs.add("[boot] prepare OpenJDK $selectedJdk and Android SDK components")
              val result = runToolchainInstall(
                context = context,
                setupViewModel = setupViewModel,
                jdkVersion = selectedJdk,
                sdkApi = selectedSdk,
                buildTools = selectedBuildTools,
                ndkRevision = selectedNdk,
                cmakeRevision = selectedCmake,
                installGit = installGit,
                installSsh = installSsh,
                applyNdkFix = applyNdkFix,
                applyCmakePatch = applyCmakePatch,
                onProgress = { installProgress = it },
                onLog = { logs.add(it) }
              )
              isInstalling = false
              if (result.isSuccess) {
                installComplete = true
                installProgress = 1f
                logs.add("[ok] OpenJDK and Android SDK toolchain verified")
              } else {
                installError = result.exceptionOrNull()?.message ?: "工具链安装失败"
                logs.add("[error] ${installError}")
              }
            }
          }
          .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          when {
            isInstalling -> "正在安装…"
            installComplete -> "工具链已安装"
            else -> "开始安装工具链"
          },
          style = MaterialTheme.typography.titleMedium
        )
        if (isInstalling) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      SquircleProgressButton(
        currentStep = 3,
        width = 56.dp,
        icon = androidx.compose.material.icons.automirrored.rounded.ArrowBack,
        contentDescriptionText = "上一页，当前第 4 页",
        onClick = {
          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
          onTelemetry("SegmentTick")
          onPrevious()
        }
      )
      SquircleProgressButton(
        currentStep = 3,
        width = 176.dp,
        text = "进入应用",
        icon = Icons.Rounded.ChevronRight,
        contentDescriptionText = "完成引导并进入应用",
        enabled = installComplete && sdkmanInstalled && sdkmanVersions.isNotEmpty(),
        onClick = {
          if (installComplete && sdkmanInstalled && sdkmanVersions.isNotEmpty()) {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry("ToggleOn")
            onFinish()
          }
        }
      )
    }
  }
}


@Composable
private fun ToolchainAdvancedOptions(
  expanded: Boolean,
  onExpandedChange: (Boolean) -> Unit,
  installGit: Boolean,
  onInstallGitChange: (Boolean) -> Unit,
  installSsh: Boolean,
  onInstallSshChange: (Boolean) -> Unit,
  applyNdkFix: Boolean,
  onApplyNdkFixChange: (Boolean) -> Unit,
  applyCmakePatch: Boolean,
  onApplyCmakePatchChange: (Boolean) -> Unit
) {
  LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onExpandedChange(!expanded) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("高级安装选项", style = MaterialTheme.typography.titleMedium)
          Text("Git / SSH 与 NDK、CMake 兼容补丁", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
      }
      AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          ToolchainToggleRow("安装 Git", "为版本控制和源码获取准备 Git", installGit, onInstallGitChange)
          ToolchainToggleRow("安装 OpenSSH", "为远程开发和 SSH 连接准备客户端", installSsh, onInstallSshChange)
          ToolchainToggleRow("应用 NDK 兼容补丁", "修复 Android NDK 在当前运行环境中的兼容问题", applyNdkFix, onApplyNdkFixChange)
          ToolchainToggleRow("应用 CMake 兼容补丁", "修复 CMake 工具链和路径兼容问题", applyCmakePatch, onApplyCmakePatchChange)
        }
      }
    }
  }
}

@Composable
private fun ToolchainToggleRow(
  title: String,
  summary: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@Composable
private fun ToolchainDropdownRow(
  title: String,
  subtitle: String,
  currentValue: String,
  expanded: Boolean,
  options: List<String>,
  onToggle: () -> Unit,
  onSelect: (String) -> Unit
) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Row(
        modifier = Modifier
          .clip(RoundedCornerShape(14.dp))
          .clickable(onClick = onToggle)
          .background(MaterialTheme.colorScheme.surfaceContainerLow)
          .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
      ) {
        Text(currentValue, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(17.dp))
      }
    }
    AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(MaterialTheme.colorScheme.surfaceContainerLow)
          .padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        options.forEach { option ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(9.dp))
              .clickable { onSelect(option) }
              .background(if (option == currentValue || currentValue.endsWith(option)) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
              .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(option, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            if (option == currentValue || currentValue.endsWith(option)) {
              Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ToolchainChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
  LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
    Text(
      label,
      modifier = Modifier
        .clip(CircleShape)
        .clickable(onClick = onClick)
        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
        .padding(horizontal = 12.dp, vertical = 8.dp),
      style = MaterialTheme.typography.labelSmall,
      color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}

private suspend fun runToolchainInstall(
  context: Context,
  setupViewModel: ToolchainInstallViewModel,
  jdkVersion: String,
  sdkApi: String,
  buildTools: String,
  ndkRevision: String,
  cmakeRevision: String,
  installGit: Boolean,
  installSsh: Boolean,
  applyNdkFix: Boolean,
  applyCmakePatch: Boolean,
  onProgress: (Float) -> Unit,
  onLog: (String) -> Unit
): Result<Unit> = runCatching {
  withContext(Dispatchers.IO) {
    Environment.init(context)
    Environment.prepareBaseDirectoriesAsync().join()
  }

  onLog("[jdk] installing OpenJDK $jdkVersion through Terminal Runtime package environment")
  val bootstrapName = "environment-bootstrap-jdk-$jdkVersion"
  EnvironmentBootstrapWorker.enqueue(context, jdkVersion, installGit = installGit, installSsh = installSsh)
  val bootstrapOk = awaitOnboardingEnvironmentWork(
    context,
    bootstrapName,
    null,
    EnvironmentBootstrapWorker.KEY_LOG,
    onProgress,
    onLog
  )
  check(bootstrapOk) { "OpenJDK $jdkVersion bootstrap failed. See the terminal environment log." }
  onProgress(0.28f)

  selectSdkNode(setupViewModel, "build-tools", buildTools)
  selectSdkNode(setupViewModel, "ndk", ndkRevision)
  selectSdkNode(setupViewModel, "cmake", cmakeRevision)
  setupViewModel.triggerPendingChangesCheck()

  val installTasks = setupViewModel.getInstallTasks()
  check(installTasks.isNotEmpty()) { "SDK manifest returned no installable components." }
  val taskCount = installTasks.size
  installTasks.forEachIndexed { index, node ->
    val uniqueId = "${node.componentType}-${node.revision}"
    onLog("[sdk] installing ${node.name} (${index + 1}/$taskCount)")
    EnvironmentInstallWorker.enqueue(
      context = context,
      name = node.name,
      revision = node.revision,
      url = node.downloadUrl,
      component = node.componentType,
      applyNdkFix = applyNdkFix,
      applyCmakePatch = applyCmakePatch,
      uniqueId = uniqueId
    )
    val success = awaitOnboardingEnvironmentWork(
      context,
      "environment-install-$uniqueId",
      EnvironmentInstallWorker.KEY_PROGRESS,
      EnvironmentInstallWorker.KEY_LOG,
      onProgress = { onProgress(0.28f + (index + it) / taskCount.coerceAtLeast(1) * 0.62f) },
      onLog = onLog
    )
    check(success) { "Installation failed for ${node.name}." }
  }

  Environment.init(context)
  val sdkRootDirectory = Environment.ANDROID_HOME
  val sdkManager = listOf(
    java.io.File(sdkRootDirectory, "cmdline-tools/latest/bin/sdkmanager"),
    java.io.File(sdkRootDirectory, "cmdline-tools/bin/sdkmanager")
  ).firstOrNull { it.isFile }
    ?: error("Android SDK command-line tools are missing: sdkmanager was not found.")

  val sdkRoot = sdkRootDirectory.absolutePath
  val script = """
    set -eu
    yes | "$sdkManager" --sdk_root="$sdkRoot" --licenses
    yes | "$sdkManager" --sdk_root="$sdkRoot" --install "platforms;android-$sdkApi"
  """.trimIndent()
  onLog("[sdk] installing Android Platform API $sdkApi")
  val result = TermuxCommand.run(context) {
    label("Install Android Platform API $sdkApi")
    executable("sh")
    args("-c", script)
  }
  check(result.isSuccess) {
    "Android SDK Platform API $sdkApi installation failed: ${result.stderr}"
  }

  check(java.io.File(sdkRootDirectory, "platforms/android-$sdkApi/android.jar").isFile) {
    "Android SDK Platform API $sdkApi was not installed correctly."
  }
  check(java.io.File(sdkRootDirectory, "build-tools/$buildTools").isDirectory) {
    "Android Build-Tools $buildTools was not installed correctly."
  }
  check(java.io.File(sdkRootDirectory, "ndk/$ndkRevision").isDirectory) {
    "Android NDK $ndkRevision was not installed correctly."
  }
  check(java.io.File(sdkRootDirectory, "cmake/$cmakeRevision").isDirectory) {
    "CMake $cmakeRevision was not installed correctly."
  }

  val valid = SdkChecker.verifyRequired()
  check(valid) { "Toolchain verification failed. JDK or Android SDK anchor is missing." }
  onProgress(1f)
}

private fun selectSdkNode(viewModel: ToolchainInstallViewModel, component: String, revision: String) {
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
  viewModel.treeNodes.value.forEach(::update)
}

private suspend fun awaitOnboardingEnvironmentWork(
  context: Context,
  uniqueName: String,
  progressKey: String?,
  logKey: String,
  onProgress: (Float) -> Unit,
  onLog: (String) -> Unit
): Boolean {
  var lastLog = ""
  val info = WorkManager.getInstance(context.applicationContext)
    .getWorkInfosForUniqueWorkFlow(uniqueName)
    .first { infos ->
      val current = infos.firstOrNull() ?: return@first false
      val progress = progressKey?.let { current.progress.getFloat(it, 0f) }
      val log = current.progress.getString(logKey).orEmpty()
      withContext(Dispatchers.Main.immediate) {
        progress?.let(onProgress)
        if (log.isNotBlank() && log != lastLog) {
          lastLog = log
          onLog(log)
        }
      }
      current.state.isFinished
    }
    .firstOrNull()
  info?.outputData?.getString(logKey)?.takeIf { it.isNotBlank() && it != lastLog }?.let {
    withContext(Dispatchers.Main.immediate) { onLog(it) }
  }
  return info?.state == WorkInfo.State.SUCCEEDED
}


private fun refreshSdkmanJavaVersionsInRootfs(
  context: Context,
  setupViewModel: ToolchainInstallViewModel
) {
  val mode = TerminalSettings.working_Mode
  if (mode == WorkingMode.ANDROID) {
    setupViewModel.setSdkmanError("当前未选择 Linux RootFS。")
    return
  }
  TerminalRuntimeBootstrap.attach(context)
  if (!Rootfs.isFilesDownloaded(mode)) {
    setupViewModel.setSdkmanError("当前 Linux RootFS 尚未安装完成。")
    return
  }
  launchInternalTerminal(
    context,
    TerminalCommand(
      shell = "/system/bin/sh",
      args = emptyArray(),
      id = "sdkman-refresh-${System.currentTimeMillis()}",
      workingMode = mode,
      workingDir = context.filesDir.absolutePath,
      rootfsCommand = buildSdkmanRefreshCommand()
    )
  )
}

private fun buildSdkmanRefreshCommand(): String = """
set -euo pipefail
export SDKMAN_DIR=/opt/zerostudio/sdkman
source "$SDKMAN_DIR/bin/sdkman-init.sh"
sdk list java | tee "$SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "$SDKMAN_DIR/java-versions.txt"
test -s "$SDKMAN_DIR/java-versions.txt"
""".trimIndent()

private fun installSdkmanInRootfs(context: Context, setupViewModel: ToolchainInstallViewModel) {
  val mode = TerminalSettings.working_Mode
  if (mode == WorkingMode.ANDROID) {
    setupViewModel.setSdkmanError("请先在 Terminal 中选择并安装一个 Linux RootFS。")
    return
  }
  TerminalRuntimeBootstrap.attach(context)
  if (!Rootfs.isFilesDownloaded(mode)) {
    setupViewModel.setSdkmanError("当前 Linux RootFS 尚未安装完成，请先完成终端初始化。")
    return
  }
  setupViewModel.beginSdkmanInstall()
  launchInternalTerminal(
    context,
    TerminalCommand(
      shell = "/system/bin/sh",
      args = emptyArray(),
      id = "sdkman-bootstrap-${System.currentTimeMillis()}",
      workingMode = mode,
      workingDir = context.filesDir.absolutePath,
      rootfsCommand = buildSdkmanBootstrapCommand()
    )
  )
}

private fun installSdkmanJavaInRootfs(
  context: Context,
  version: String,
  setupViewModel: ToolchainInstallViewModel
) {
  val mode = TerminalSettings.working_Mode
  if (mode == WorkingMode.ANDROID) {
    setupViewModel.setSdkmanError("请先在 Terminal 中选择并安装一个 Linux RootFS。")
    return
  }
  if (!version.matches(Regex("[0-9][A-Za-z0-9._+\\-]*"))) return
  TerminalRuntimeBootstrap.attach(context)
  if (!Rootfs.isFilesDownloaded(mode)) {
    setupViewModel.setSdkmanError("当前 Linux RootFS 尚未安装完成，请先完成终端初始化。")
    return
  }
  launchInternalTerminal(
    context,
    TerminalCommand(
      shell = "/system/bin/sh",
      args = emptyArray(),
      id = "sdkman-java-$version-${System.currentTimeMillis()}",
      workingMode = mode,
      workingDir = context.filesDir.absolutePath,
      rootfsCommand = "export SDKMAN_DIR=/opt/zerostudio/sdkman && source \"\$SDKMAN_DIR/bin/sdkman-init.sh\" && sdk i java $version"
    )
  )
}

private fun buildSdkmanBootstrapCommand(): String = """
set -Eeuo pipefail
export SDKMAN_DIR=/opt/zerostudio/sdkman
mkdir -p /opt/zerostudio/sdkman
rm -f /opt/zerostudio/sdkman/.zerostudio-install.done /opt/zerostudio/sdkman/.zerostudio-install.error
trap 'echo SDKMAN bootstrap failed > /opt/zerostudio/sdkman/.zerostudio-install.error' ERR

if command -v apt-get >/dev/null 2>&1; then
    apt-get update
    DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
elif command -v apk >/dev/null 2>&1; then
    apk add --no-cache curl zip unzip ca-certificates bash
elif command -v pacman >/dev/null 2>&1; then
    pacman -Sy --noconfirm curl zip unzip ca-certificates bash
else
    echo 'Unsupported Linux package manager: install curl, zip, unzip and bash manually.' >&2
    exit 127
fi

if [ ! -s /opt/zerostudio/sdkman/bin/sdkman-init.sh ]; then
    curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
fi

test -s /opt/zerostudio/sdkman/bin/sdkman-init.sh
source /opt/zerostudio/sdkman/bin/sdkman-init.sh
sdk list java | tee /opt/zerostudio/sdkman/java-list.txt | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > /opt/zerostudio/sdkman/java-versions.txt
test -s /opt/zerostudio/sdkman/java-versions.txt
rm -f /opt/zerostudio/sdkman/.zerostudio-install.error
touch /opt/zerostudio/sdkman/.zerostudio-install.done
echo 'SDKMAN is ready. Java versions were written to /opt/zerostudio/sdkman/java-versions.txt'
""".trimIndent()
