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
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens
import com.zerostudio.idea.R
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog

@OptIn(ExperimentalMaterial3Api::class)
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
  val sdkmanSelectedJavaVersion by setupViewModel.sdkmanSelectedJavaVersion.collectAsStateWithLifecycle()

  var selectedSdk by rememberSaveable { mutableStateOf("35") }
  var selectedBuildTools by rememberSaveable { mutableStateOf("35.0.0") }
  var selectedNdk by rememberSaveable { mutableStateOf("27.2.12479018") }
  var selectedCmake by rememberSaveable { mutableStateOf("3.30.5") }
  var installGit by rememberSaveable { mutableStateOf(true) }
  var installSsh by rememberSaveable { mutableStateOf(true) }
  var applyNdkFix by rememberSaveable { mutableStateOf(false) }
  var applyCmakePatch by rememberSaveable { mutableStateOf(false) }
  var advancedOptionsExpanded by rememberSaveable { mutableStateOf(false) }
  var expandedDropdown by rememberSaveable { mutableStateOf<String?>("ndk") }
  var sdkmanSearchQuery by rememberSaveable { mutableStateOf("") }
  var sdkmanExpanded by rememberSaveable { mutableStateOf(false) }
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
        .padding(top = 4.dp, bottom = 4.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Image(
            painter = painterResource(R.drawable.onboarding_toolchain_hero),
            contentDescription = "Gradle 与 Android 工具链",
            modifier = Modifier.size(56.dp),
            contentScale = ContentScale.Fit
          )
          Column(modifier = Modifier.weight(1f)) {
            Text("SDK 与工具链", style = MaterialTheme.typography.titleLarge)
            Text("为每个构建工具选择目标版本与附加环境。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("修复 NDK / CMake", style = MaterialTheme.typography.titleSmall)
            Text("自动校验并修复原生编译链", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          LiquidGlassSurface(
            level = LiquidGlassLevel.PILL,
            shape = CircleShape,
            modifier = Modifier.clip(CircleShape).clickable {
              val enabled = !(applyNdkFix && applyCmakePatch)
              applyNdkFix = enabled
              applyCmakePatch = enabled
              setupViewModel.resetInstallState()
            }
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Icon(
                if (applyNdkFix && applyCmakePatch) Icons.Rounded.Check else Icons.Rounded.Build,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.primary
              )
              Text(
                if (applyNdkFix && applyCmakePatch) "已开启" else "未开启",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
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
          icon = Icons.Rounded.SettingsSuggest,
          subtitle = "必选核心组件",
          currentValue = "API $selectedSdk",
          expanded = expandedDropdown == "sdk",
          options = listOf("35", "34", "33"),
          onToggle = {
            sdkmanExpanded = false
            expandedDropdown = if (expandedDropdown == "sdk") null else "sdk"
          },
          onSelect = { selectedSdk = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "Build-Tools",
          icon = Icons.Rounded.Build,
          subtitle = "aapt2 / d8 / d8 desugaring",
          currentValue = selectedBuildTools,
          expanded = expandedDropdown == "build-tools",
          options = buildToolsOptions,
          onToggle = {
            sdkmanExpanded = false
            expandedDropdown = if (expandedDropdown == "build-tools") null else "build-tools"
          },
          onSelect = { selectedBuildTools = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "Android NDK",
          icon = Icons.Rounded.Memory,
          subtitle = "Side-by-side 原生编译链",
          currentValue = selectedNdk.let { if (it.startsWith("29.")) "r29" else if (it.startsWith("27.2")) "r27c" else it },
          expanded = expandedDropdown == "ndk",
          options = ndkOptions,
          onToggle = {
            sdkmanExpanded = false
            expandedDropdown = if (expandedDropdown == "ndk") null else "ndk"
          },
          onSelect = { selectedNdk = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToolchainDropdownRow(
          title = "CMake",
          icon = Icons.Rounded.Terminal,
          subtitle = "原生 C/C++ 构建系统",
          currentValue = selectedCmake,
          expanded = expandedDropdown == "cmake",
          options = cmakeOptions,
          onToggle = {
            sdkmanExpanded = false
            expandedDropdown = if (expandedDropdown == "cmake") null else "cmake"
          },
          onSelect = { selectedCmake = it; setupViewModel.resetInstallState(); expandedDropdown = null }
        )
      }
    }

    SdkmanJdkSelectionCard(
      modifier = if (sdkmanExpanded) Modifier.weight(1f) else Modifier,
      expanded = sdkmanExpanded,
      onToggleExpanded = {
        sdkmanExpanded = !sdkmanExpanded
        if (sdkmanExpanded) expandedDropdown = null
      },
      selectedVersion = sdkmanSelectedJavaVersion ?: SdkmanJavaCatalog.DEFAULT_IDENTIFIER,
      searchQuery = sdkmanSearchQuery,
      onSearchQueryChange = { sdkmanSearchQuery = it },
      onSelectJava = setupViewModel::selectSdkmanJavaVersion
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
  modifier: Modifier = Modifier,
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  selectedVersion: String,
  searchQuery: String,
  onSearchQueryChange: (String) -> Unit,
  onSelectJava: (String) -> Unit
) {
  val scope = rememberCoroutineScope()
  val tooltipState = rememberTooltipState()
  val vendors = SdkmanJavaCatalog.search(searchQuery)

  LiquidGlassSurface(
    modifier = modifier.fillMaxWidth().then(if (expanded) Modifier.fillMaxHeight() else Modifier),
    level = LiquidGlassLevel.CARD,
    shape = RoundedCornerShape(20.dp)
  ) {
    Column(
      modifier = Modifier.fillMaxWidth()
        .then(if (expanded) Modifier.fillMaxHeight() else Modifier)
        .padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onToggleExpanded),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(Icons.Rounded.Coffee, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
          Text("SDKMAN! · Linux JDK", style = MaterialTheme.typography.titleMedium)
          Text(
            "选择 JDK 发行版与完整版本号。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          Text(
            "sdk i $selectedVersion",
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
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
          IconButton(onClick = { scope.launch { tooltipState.show() } }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = "查看 SDKMAN 安装说明", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
          }
        }
        LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = RoundedCornerShape(10.dp)) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Text(
              selectedVersion,
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1
            )
            Icon(
              if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
              tint = MaterialTheme.colorScheme.primary
            )
          }
        }
      }

      AnimatedVisibility(
        visible = expanded,
        modifier = Modifier.weight(1f),
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
      ) {
        Column(
          modifier = Modifier.fillMaxSize(),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth()
              .height(40.dp)
              .clip(RoundedCornerShape(9.dp))
              .background(MaterialTheme.colorScheme.surfaceContainerLow)
              .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Rounded.Search, contentDescription = "搜索 Java 版本", modifier = Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(modifier = Modifier.weight(1f)) {
              if (searchQuery.isEmpty()) {
                Text(
                  "搜索版本或厂商（如 21.0 / zulu / amzn）",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              BasicTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface)
              )
            }
          }

          if (vendors.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
              Text("没有匹配的 Java 版本。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          } else {
            LazyColumn(
              modifier = Modifier.weight(1f).fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              items(vendors, key = { it.name }) { vendor ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                  ) {
                    if (vendor.recommended) Box(Modifier.size(7.dp).clip(CircleShape).background(ZeroStudioVisualTokens.recommendedGreen))
                    else Spacer(Modifier.size(7.dp))
                    Text(
                      if (vendor.recommended) vendor.name + " · 推荐" else vendor.name,
                      style = MaterialTheme.typography.labelSmall,
                      color = if (vendor.recommended) ZeroStudioVisualTokens.recommendedGreen else MaterialTheme.colorScheme.onSurface
                    )
                  }
                  vendor.releases.forEach { release ->
                    val selected = selectedVersion == release.identifier
                    Row(
                      modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { onSelectJava(release.identifier) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      if (release.recommended) Box(Modifier.size(6.dp).clip(CircleShape).background(ZeroStudioVisualTokens.recommendedGreen))
                      else Spacer(Modifier.size(6.dp))
                      Text(release.version, modifier = Modifier.weight(1f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                      Spacer(Modifier.width(1.dp).size(width = 1.dp, height = 18.dp).background(MaterialTheme.colorScheme.outlineVariant))
                      Text(release.vendorCode, modifier = Modifier.width(64.dp).padding(start = 8.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                      if (selected) {
                        Icon(Icons.Rounded.Check, contentDescription = "当前选择", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                      } else {
                        Spacer(Modifier.size(16.dp))
                      }
                    }
                  }
                }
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
  icon: ImageVector,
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
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
          Text(title, style = MaterialTheme.typography.titleSmall)
          Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
      LazyColumn(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 132.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(MaterialTheme.colorScheme.surfaceContainerLow)
          .padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        items(options) { option ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(9.dp))
              .clickable { onSelect(option) }
              .background(if (option == currentValue || currentValue.endsWith(option)) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
              .padding(horizontal = 12.dp, vertical = 7.dp),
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
}
