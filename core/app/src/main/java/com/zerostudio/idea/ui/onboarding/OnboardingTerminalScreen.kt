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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.terminal.rootfs.RootfsRuntimeBackend
import com.zerostudio.idea.viewmodel.onboarding.OnboardingRootfsDistro
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingTerminalScreen(
  viewModel: TerminalInitializationViewModel,
  onPrevious: () -> Unit,
  onNext: () -> Unit
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val haptic = LocalHapticFeedback.current
  val selectedDistro = viewModel.distros.first { it.id == state.selectedDistroId }
  var showConfiguration by rememberSaveable { mutableStateOf(true) }
  var showVersionOptions by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(state.rootfsReady) {
    if (state.rootfsReady) showConfiguration = false
  }

  val canContinue = state.rootfsReady

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp)
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text("Terminal Runtime", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      Text("容器与 Rootfs 选择", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
      Text(
        "选择容器运行后端与 Linux 发行版（Ubuntu / Debian）。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(24.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          SurfaceStatusIcon(ready = state.rootfsReady)
          Column(modifier = Modifier.weight(1f)) {
            Text(
              if (state.rootfsReady) "RootFS 就绪" else "等待 RootFS 初始化",
              style = MaterialTheme.typography.titleMedium
            )
            Text(
              if (state.rootfsReady) "${selectedDistro.label} · ${backendLabel(state.selectedBackendId)}"
              else if (state.sessionRequested) "Terminal 正在下载、解包并初始化 RootFS。完成后返回此页面。"
              else "首次安装由 Terminal 的下载器、校验器和 RootFS 安装器执行。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          TextButton(onClick = { viewModel.refresh() }) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("检查")
          }
        }

        if (state.isChecking) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
          LinearProgressIndicator(
            progress = { if (state.rootfsReady) 1f else 0.12f },
            modifier = Modifier.fillMaxWidth(),
            color = if (state.rootfsReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable {
              showConfiguration = !showConfiguration
              haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
              Text("运行环境配置", style = MaterialTheme.typography.titleSmall)
              Text(
                "${selectedDistro.label} · ${backendLabel(state.selectedBackendId)} · ${if (state.rootMode) "Root" else "普通用户"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
          Icon(
            if (showConfiguration) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (showConfiguration) "收起配置" else "展开配置"
          )
        }

        AnimatedVisibility(
          visible = showConfiguration,
          enter = expandVertically() + fadeIn(),
          exit = shrinkVertically() + fadeOut()
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("运行后端", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
              viewModel.backends.forEach { backend ->
                SelectionChip(
                  label = backendLabel(backend.id),
                  selected = state.selectedBackendId == backend.id,
                  onClick = {
                    viewModel.selectBackend(backend.id)
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                  }
                )
              }
              SelectionChip(label = "Chroot (Root) · 暂不可用", selected = false, enabled = false, onClick = {})
              SelectionChip(label = "Android Shell · 不推荐", selected = false, enabled = false, onClick = {})
            }
            Text(
              "PRoot 无需设备 Root；ProRoot 仅在支持的 ARM64 设备上显示。Chroot 后端尚未完成挂载隔离审计。",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("运行身份", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
              SelectionChip(
                label = "普通用户",
                selected = !state.rootMode,
                onClick = {
                  viewModel.setRootMode(false)
                  haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
              )
              SelectionChip(
                label = "Root 模式",
                selected = state.rootMode,
                onClick = {
                  viewModel.setRootMode(true)
                  haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
              )
            }

            Text("Linux 发行版", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
              viewModel.distros.forEach { distro ->
                DistroSelectionCard(
                  distro = distro,
                  selected = state.selectedDistroId == distro.id,
                  onClick = {
                    viewModel.selectDistro(distro.id)
                    showVersionOptions = false
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                  }
                )
              }
            }

            if (selectedDistro.versions.isNotEmpty()) {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("发行版版本", style = MaterialTheme.typography.labelLarge)
                Row(
                  modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable { showVersionOptions = true }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween
                ) {
                  Column {
                    Text(state.selectedVersion.ifBlank { selectedDistro.versions.first() }, style = MaterialTheme.typography.titleSmall)
                    Text("选择受支持的 RootFS 发行版版本", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Icon(Icons.Rounded.ExpandMore, contentDescription = "选择发行版版本")
                  DropdownMenu(expanded = showVersionOptions, onDismissRequest = { showVersionOptions = false }) {
                    selectedDistro.versions.forEach { version ->
                      DropdownMenuItem(
                        text = { Text(version) },
                        onClick = {
                          viewModel.selectVersion(version)
                          showVersionOptions = false
                        }
                      )
                    }
                  }
                }
              }
            }

            TextButton(
              onClick = {
                viewModel.openTerminalSession()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              },
              modifier = Modifier.align(Alignment.End)
            ) {
              Icon(Icons.Rounded.Terminal, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text(
                when {
                  state.rootfsReady -> "打开 Terminal 会话"
                  state.sessionRequested -> "重新打开 RootFS 安装"
                  else -> "开始安装 RootFS"
                }
              )
            }
          }
        }
      }
    }

    if (state.error != null) {
      LiquidGlassSurface(level = LiquidGlassLevel.WELL, shape = RoundedCornerShape(16.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.error)
          Text(state.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      TextButton(onClick = onPrevious) { Text("上一步") }
      SquircleProgressButton(
        currentStep = 2,
        width = 224.dp,
        icon = Icons.Rounded.CheckCircle,
        text = if (canContinue) "配置工具链" else "等待 RootFS",
        contentDescriptionText = "进入工具链配置，第 3 页共 5 页",
        enabled = canContinue,
        onClick = {
          haptic.performHapticFeedback(HapticFeedbackType.Confirm)
          onNext()
        }
      )
    }
  }
}

@Composable
private fun SurfaceStatusIcon(ready: Boolean) {
  androidx.compose.material3.Surface(
    modifier = Modifier.size(46.dp),
    shape = RoundedCornerShape(15.dp),
    color = if (ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer
  ) {
    Icon(
      if (ready) Icons.Rounded.CheckCircle else Icons.Rounded.Terminal,
      contentDescription = null,
      modifier = Modifier.padding(11.dp),
      tint = if (ready) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
    )
  }
}

@Composable
private fun DistroSelectionCard(
  distro: OnboardingRootfsDistro,
  selected: Boolean,
  onClick: () -> Unit
) {
  Column(
    modifier = Modifier
      .width(148.dp)
      .clip(RoundedCornerShape(16.dp))
      .clickable(onClick = onClick)
      .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
      .padding(11.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    Icon(distroIcon(distro.id), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Text(distro.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Text(distro.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
  }
}

@Composable
private fun SelectionChip(
  label: String,
  selected: Boolean,
  enabled: Boolean = true,
  onClick: () -> Unit
) {
  Row(
    modifier = Modifier
      .alpha(if (enabled) 1f else 0.52f)
      .clip(CircleShape)
      .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    if (selected) Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
    Text(label, style = MaterialTheme.typography.labelMedium)
  }
}

private fun backendLabel(id: String): String = when (id) {
  RootfsRuntimeBackend.PROOT.id -> "PRoot"
  RootfsRuntimeBackend.PROROOT.id -> "ProRoot"
  else -> id
}

private fun distroIcon(id: String) = when (id) {
  "ubuntu" -> Icons.Rounded.Laptop
  "debian" -> Icons.Rounded.Settings
  "alpine" -> Icons.Rounded.Android
  else -> Icons.Rounded.Terminal
}
