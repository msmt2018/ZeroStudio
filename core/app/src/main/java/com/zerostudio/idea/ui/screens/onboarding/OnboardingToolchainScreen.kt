/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Info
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
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingToolchainScreen(
  setupViewModel: ToolchainInstallViewModel,
  initialOptions: ToolchainInstallOptions,
  errorMessage: String?,
  onPrevious: () -> Unit,
  onNext: (ToolchainInstallOptions) -> Unit,
  onTelemetry: (String) -> Unit
) {
  val haptic = LocalHapticFeedback.current
  val nodes by setupViewModel.treeNodes.collectAsStateWithLifecycle()
  val loading by setupViewModel.isLoading.collectAsStateWithLifecycle()
  val sdkmanSelectedJavaVersion by setupViewModel.sdkmanSelectedJavaVersion.collectAsStateWithLifecycle()

  var selectedSdk by rememberSaveable { mutableStateOf(initialOptions.sdkApi) }
  var selectedBuildTools by rememberSaveable { mutableStateOf(initialOptions.buildTools) }
  var selectedNdk by rememberSaveable { mutableStateOf(initialOptions.ndkRevision) }
  var selectedCmake by rememberSaveable { mutableStateOf(initialOptions.cmakeRevision) }
  var installGit by rememberSaveable { mutableStateOf(initialOptions.installGit) }
  var installSsh by rememberSaveable { mutableStateOf(initialOptions.installSsh) }
  var applyNdkFix by rememberSaveable { mutableStateOf(initialOptions.applyNdkFix) }
  var applyCmakePatch by rememberSaveable { mutableStateOf(initialOptions.applyCmakePatch) }
  var advancedOptionsExpanded by rememberSaveable { mutableStateOf(false) }
  var expandedDropdown by rememberSaveable { mutableStateOf<String?>("ndk") }
  var sdkmanSearchQuery by rememberSaveable { mutableStateOf("") }
  androidx.compose.runtime.LaunchedEffect(initialOptions) {
    selectedSdk = initialOptions.sdkApi
    selectedBuildTools = initialOptions.buildTools
    selectedNdk = initialOptions.ndkRevision
    selectedCmake = initialOptions.cmakeRevision
    installGit = initialOptions.installGit
    installSsh = initialOptions.installSsh
    applyNdkFix = initialOptions.applyNdkFix
    applyCmakePatch = initialOptions.applyCmakePatch
    setupViewModel.selectSdkmanJavaVersion(initialOptions.jdkVersion)
  }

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
    modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Column(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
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
          LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = RoundedCornerShape(18.dp)) {
            Icon(
              Icons.Rounded.Build,
              contentDescription = null,
              modifier = Modifier.padding(18.dp).size(44.dp),
              tint = MaterialTheme.colorScheme.primary
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text("SDK 与工具链", style = MaterialTheme.typography.headlineMedium)
            Text("为每个构建工具选择目标版本与附加环境。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable {
              applyNdkFix = !applyNdkFix
              applyCmakePatch = applyNdkFix
              setupViewModel.resetInstallState()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("修复 NDK / CMake", style = MaterialTheme.typography.titleSmall)
            Text("自动校验并修复原生编译链", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(
            checked = applyNdkFix && applyCmakePatch,
            onCheckedChange = { enabled ->
              applyNdkFix = enabled
              applyCmakePatch = enabled
              setupViewModel.resetInstallState()
            }
          )
        }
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
            if (loading) "正在读取清单…" else "已选 4 项 · 1.08 GB",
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

    SdkmanJdkSelectionCard(
      selectedVersion = sdkmanSelectedJavaVersion ?: SdkmanJavaCatalog.DEFAULT_IDENTIFIER,
      searchQuery = sdkmanSearchQuery,
      onSearchQueryChange = { sdkmanSearchQuery = it },
      onSelectJava = setupViewModel::selectSdkmanJavaVersion
    )

    }

    if (!errorMessage.isNullOrBlank()) {
      Text(
        text = errorMessage,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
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
        enabled = !sdkmanSelectedJavaVersion.isNullOrBlank(),
        onClick = {
          if (!sdkmanSelectedJavaVersion.isNullOrBlank()) {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry("ToggleOn")
            onNext(
              ToolchainInstallOptions(
                jdkVersion = sdkmanSelectedJavaVersion ?: SdkmanJavaCatalog.DEFAULT_IDENTIFIER,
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
  selectedVersion: String,
  searchQuery: String,
  onSearchQueryChange: (String) -> Unit,
  onSelectJava: (String) -> Unit
) {
  val scope = rememberCoroutineScope()
  val tooltipState = rememberTooltipState()
  val vendors = SdkmanJavaCatalog.search(searchQuery)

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
            "选择 JDK 发行版与完整版本号。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        TooltipBox(
          positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
          tooltip = {
            RichTooltip(
              title = { Text("SDKMAN! JDK 版本") },
              action = {
                TextButton(onClick = { scope.launch { tooltipState.dismiss() } }) { Text("知道了") }
              }
            ) {
              Column(
                modifier = Modifier.widthIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Text(
                  "选择要安装的 JDK 发行版和完整版本号。确认后，安装器会在所选 Linux Rootfs 的终端会话中安装该版本。",
                  style = MaterialTheme.typography.bodySmall
                )
                Text(
                  "版本列表来自内置版本目录。",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          },
          state = tooltipState
        ) {
          IconButton(onClick = { scope.launch { tooltipState.show() } }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = "查看 SDKMAN 安装说明", tint = MaterialTheme.colorScheme.primary)
          }
        }
      }

      Text(
        "sdk install java $selectedVersion",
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
            if (vendor.recommended) Box(Modifier.size(8.dp).clip(CircleShape).background(ZeroStudioVisualTokens.recommendedGreen))
            else Spacer(Modifier.size(8.dp))
            Text(
              if (vendor.recommended) vendor.name + " · 推荐" else vendor.name,
              style = MaterialTheme.typography.labelLarge,
              color = if (vendor.recommended) ZeroStudioVisualTokens.recommendedGreen else MaterialTheme.colorScheme.onSurface
            )
          }
          vendor.releases.forEach { release ->
            val selected = selectedVersion == release.identifier
            Row(
              modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable { onSelectJava(release.identifier) }
                .padding(horizontal = 9.dp, vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              if (release.recommended) Box(Modifier.size(7.dp).clip(CircleShape).background(ZeroStudioVisualTokens.recommendedGreen))
              else Spacer(Modifier.size(7.dp))
              Text(release.version, modifier = Modifier.weight(1f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 1)
              Spacer(Modifier.width(1.dp).size(width = 1.dp, height = 20.dp).background(MaterialTheme.colorScheme.outlineVariant))
              Text(release.vendorCode, modifier = Modifier.width(68.dp).padding(start = 9.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = "当前选择", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
              } else {
                Spacer(Modifier.size(17.dp))
              }
            }
          }
        }
      }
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
