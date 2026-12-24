/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun OnboardingToolchainScreen(
  setupViewModel: ToolchainInstallViewModel,
  onPrevious: () -> Unit,
  onNext: (ToolchainInstallOptions) -> Unit,
  onTelemetry: (String) -> Unit
) {
  val haptic = LocalHapticFeedback.current
  val nodes by setupViewModel.treeNodes.collectAsStateWithLifecycle()
  val loading by setupViewModel.isLoading.collectAsStateWithLifecycle()
  val sdkmanInstalled by setupViewModel.sdkmanInstalled.collectAsStateWithLifecycle()
  val sdkmanSelectedJavaVersion by setupViewModel.sdkmanSelectedJavaVersion.collectAsStateWithLifecycle()
  val sdkmanJavaVersions by setupViewModel.sdkmanJavaVersions.collectAsStateWithLifecycle()
  val sdkmanInstalling by setupViewModel.sdkmanInstalling.collectAsStateWithLifecycle()
  val sdkmanJavaInstallingVersion by setupViewModel.sdkmanJavaInstallingVersion.collectAsStateWithLifecycle()
  val sdkmanError by setupViewModel.sdkmanError.collectAsStateWithLifecycle()

  var selectedSdk by rememberSaveable { mutableStateOf("35") }
  var selectedBuildTools by rememberSaveable { mutableStateOf("35.0.0") }
  var selectedNdk by rememberSaveable { mutableStateOf("27.2.12479018") }
  var selectedCmake by rememberSaveable { mutableStateOf("3.30.5") }
  var selectedJdk by rememberSaveable { mutableStateOf("17") }
  var installGit by rememberSaveable { mutableStateOf(true) }
  var installSsh by rememberSaveable { mutableStateOf(true) }
  var applyNdkFix by rememberSaveable { mutableStateOf(true) }
  var applyCmakePatch by rememberSaveable { mutableStateOf(true) }
  var advancedOptionsExpanded by rememberSaveable { mutableStateOf(false) }
  var expandedDropdown by rememberSaveable { mutableStateOf<String?>(null) }
  var sdkmanSearchQuery by rememberSaveable { mutableStateOf("") }
  val buildToolsGroup = nodes.firstOrNull { it.componentType == "build-tools" || it.name == "Build-Tools" }
  val ndkGroup = nodes.firstOrNull { it.componentType == "ndk" || it.name.startsWith("NDK") }
  val cmakeGroup = nodes.firstOrNull { it.componentType == "cmake" || it.name == "CMake" }
  val buildToolsOptions = buildToolsGroup?.children?.map { it.revision }?.takeIf { it.isNotEmpty() }
    ?: listOf("35.0.0", "34.0.0", "33.0.3")
  val ndkOptions = ndkGroup?.children?.map { it.revision }?.takeIf { it.isNotEmpty() }
    ?: listOf("27.2.12479018", "26.3.11579264", "25.2.9519653")
  val cmakeOptions = cmakeGroup?.children?.map { it.revision }?.takeIf { it.isNotEmpty() }
    ?: listOf("3.30.5", "3.22.1")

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
          options = listOf("35", "34", "33"),
          onToggle = { expandedDropdown = if (expandedDropdown == "sdk") null else "sdk" },
          onSelect = { selectedSdk = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "Build-Tools",
          subtitle = "aapt2 / d8 / d8 desugaring",
          currentValue = selectedBuildTools,
          expanded = expandedDropdown == "build-tools",
          options = buildToolsOptions,
          onToggle = { expandedDropdown = if (expandedDropdown == "build-tools") null else "build-tools" },
          onSelect = { selectedBuildTools = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "Android NDK",
          subtitle = "Side-by-side 原生编译链",
          currentValue = selectedNdk.let { if (it.startsWith("29.")) "r29" else if (it.startsWith("27.2")) "r27c" else it },
          expanded = expandedDropdown == "ndk",
          options = ndkOptions,
          onToggle = { expandedDropdown = if (expandedDropdown == "ndk") null else "ndk" },
          onSelect = { selectedNdk = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "CMake",
          subtitle = "原生 C/C++ 构建系统",
          currentValue = selectedCmake,
          expanded = expandedDropdown == "cmake",
          options = cmakeOptions,
          onToggle = { expandedDropdown = if (expandedDropdown == "cmake") null else "cmake" },
          onSelect = { selectedCmake = it; setupViewModel.resetInstallState(); expandedDropdown = null }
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
            Text("OpenJDK · 构建运行时", style = MaterialTheme.typography.titleMedium)
            Text("安装到 ZeroStudio 构建环境；Linux RootFS 的 Java 版本已在上一页通过 SDKMAN 安装。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("RootFS JDK：${sdkmanSelectedJavaVersion ?: "未选择"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          }
          Text("JDK $selectedJdk LTS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
          listOf("17", "21").forEach { version ->
            ToolchainChoiceChip(
              label = "JDK $version",
              selected = selectedJdk == version,
              onClick = {
                selectedJdk = version
                setupViewModel.resetInstallState()
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onTelemetry("SegmentTick")
              }
            )
          }
        }
      }
    }


    SdkmanJdkSelectionCard(
      installed = sdkmanInstalled,
      installing = sdkmanInstalling,
      installingVersion = sdkmanJavaInstallingVersion,
      selectedVersion = sdkmanSelectedJavaVersion,
      error = sdkmanError,
      searchQuery = sdkmanSearchQuery,
      onSearchQueryChange = { sdkmanSearchQuery = it },
      onInstallSdkman = setupViewModel::installSdkman,
      onInstallJava = setupViewModel::installSdkmanJava
    )

    ToolchainAdvancedOptions(
      expanded = advancedOptionsExpanded,
      onExpandedChange = { advancedOptionsExpanded = it },
      installGit = installGit,
      onInstallGitChange = { installGit = it; setupViewModel.resetInstallState() },
      installSsh = installSsh,
      onInstallSshChange = { installSsh = it; setupViewModel.resetInstallState() },
      applyNdkFix = applyNdkFix,
      onApplyNdkFixChange = { applyNdkFix = it; setupViewModel.resetInstallState() },
      applyCmakePatch = applyCmakePatch,
      onApplyCmakePatchChange = { applyCmakePatch = it; setupViewModel.resetInstallState() }
    )



    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      SquircleProgressButton(
        currentStep = 3,
        width = 56.dp,
        icon = Icons.Rounded.ChevronLeft,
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
        text = "开始安装",
        icon = Icons.Rounded.ChevronRight,
        contentDescriptionText = "确认工具链配置并进入安装与初始化，第 4 页共 5 页",
        enabled = sdkmanInstalled && !sdkmanSelectedJavaVersion.isNullOrBlank() && sdkmanJavaInstallingVersion == null,
        onClick = {
          if (sdkmanInstalled && !sdkmanSelectedJavaVersion.isNullOrBlank() && sdkmanJavaInstallingVersion == null) {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry("ToggleOn")
            onNext(
              ToolchainInstallOptions(
                jdkVersion = selectedJdk,
                sdkApi = selectedSdk,
                buildTools = selectedBuildTools,
                ndkRevision = selectedNdk,
                cmakeRevision = selectedCmake,
                installGit = installGit,
                installSsh = installSsh,
                applyNdkFix = applyNdkFix,
                applyCmakePatch = applyCmakePatch
              )
            )
          }
        }
      )
    }
  }
}



@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SdkmanJdkSelectionCard(
  installed: Boolean,
  installing: Boolean,
  installingVersion: String?,
  selectedVersion: String?,
  error: String?,
  searchQuery: String,
  onSearchQueryChange: (String) -> Unit,
  onInstallSdkman: () -> Unit,
  onInstallJava: (String) -> Unit
) {
  val scope = rememberCoroutineScope()
  val tooltipState = rememberTooltipState()
  val vendors = SdkmanJavaCatalog.search(searchQuery)
  val commandVersion = installingVersion ?: selectedVersion ?: SdkmanJavaCatalog.DEFAULT_IDENTIFIER

  LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.Coffee, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
          Text("SDKMAN! · Linux JDK", style = MaterialTheme.typography.titleMedium)
          Text(
            if (installed) "固定版本目录 · ${SdkmanJavaCatalog.releases.size} 个候选版本"
            else "安装 SDKMAN! 后选择 RootFS 内的 Java 运行时",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        TooltipBox(
          positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
          tooltip = {
            RichTooltip(
              title = { Text("为什么必须安装 SDKMAN!？") },
              action = {
                TextButton(onClick = { scope.launch { tooltipState.dismiss() } }) { Text("知道了") }
              }
            ) {
              Text("ZeroStudio 的 Linux RootFS 需要独立、可切换的 Java 发行版。SDKMAN! 负责将选中的 JDK 安装到共享环境；版本列表来自内置确认目录，不依赖不稳定的 sdk list java 查询。")
              Spacer(Modifier.size(8.dp))
              Text("前置包：apt install -y unzip zip curl wget tar git", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
              Text("这些工具分别用于解压、归档、下载、安装包和源码管理。若当前 Linux 用户没有包管理权限，请启用 Root 模式或提供 sudo。")
            }
          },
          state = tooltipState
        ) {
          IconButton(
            onClick = { scope.launch { tooltipState.show() } },
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.errorContainer)
          ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = "查看 SDKMAN! 和前置软件包安装原因", tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(25.dp))
          }
        }
      }

      if (!installed) {
        Text(
          "首次安装会先安装 unzip、zip、curl、wget、tar、git、CA 证书与 bash，再安装 SDKMAN!。Ubuntu / Debian 非 Root 用户会尝试 sudo；没有提权能力时请在 Root 模式下执行。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        androidx.compose.material3.Button(onClick = onInstallSdkman, enabled = !installing) {
          if (installing) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
          }
          Text(if (installing) "正在安装 SDKMAN!…" else "安装 SDKMAN!")
        }
      } else {
        Text("已确认安装命令", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
          "sdk i $commandVersion",
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 10.dp),
          fontFamily = FontFamily.Monospace,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary
        )
        OutlinedTextField(
          value = searchQuery,
          onValueChange = onSearchQueryChange,
          modifier = Modifier.fillMaxWidth(),
          singleLine = true,
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "搜索") },
          label = { Text("搜索 Java 版本或厂商") },
          placeholder = { Text("例如 21.0.13、zulu、tem") }
        )
        if (vendors.isEmpty()) {
          Text("没有匹配的 Java 版本。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
          vendors.forEach { vendor ->
            Row(
              modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
              if (vendor.recommended) Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF2E7D32)))
              else Spacer(Modifier.size(8.dp))
              Text(if (vendor.recommended) "${vendor.name} · 推荐" else vendor.name, style = MaterialTheme.typography.labelLarge, color = if (vendor.recommended) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurface)
            }
            vendor.releases.forEach { release ->
              val selected = selectedVersion == release.identifier ||
                (selectedVersion.isNullOrBlank() && release.identifier == SdkmanJavaCatalog.DEFAULT_IDENTIFIER)
              Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                  .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                  .clickable(enabled = installingVersion == null) { onInstallJava(release.identifier) }
                  .padding(horizontal = 9.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                if (release.recommended) Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF2E7D32)))
                else Spacer(Modifier.size(7.dp))
                Text(release.version, modifier = Modifier.weight(1f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                Spacer(Modifier.width(1.dp).size(width = 1.dp, height = 20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Text(release.vendorCode, modifier = Modifier.width(68.dp).padding(start = 9.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                  installingVersion == release.identifier -> CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                  selected -> Icon(Icons.Rounded.Check, contentDescription = "当前选择", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                  else -> Spacer(Modifier.size(17.dp))
                }
              }
            }
          }
        }
      }

      if (installingVersion != null) Text("正在安装 $installingVersion", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
      if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
