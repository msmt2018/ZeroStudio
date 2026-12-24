/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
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

private data class OnboardingBackendOption(
  val id: String,
  val title: String,
  val subtitle: String,
  val icon: ImageVector,
  val recommended: Boolean,
  val enabled: Boolean
)

@Composable
fun OnboardingTerminalScreen(
  viewModel: TerminalInitializationViewModel,
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onTelemetry: (String) -> Unit
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val haptic = LocalHapticFeedback.current
  val selectedDistro = viewModel.distros.first { it.id == state.selectedDistroId }
  val supportedBackendIds = viewModel.backends.map { it.id }.toSet()
  val backendOptions = listOf(
    OnboardingBackendOption(
      id = RootfsRuntimeBackend.PROOT.id,
      title = "PRoot",
      subtitle = "免 Root 通用挂载，兼容性最佳",
      icon = Icons.Rounded.Terminal,
      recommended = true,
      enabled = RootfsRuntimeBackend.PROOT.id in supportedBackendIds
    ),
    OnboardingBackendOption(
      id = RootfsRuntimeBackend.PROROOT.id,
      title = "ProRoot",
      subtitle = "增强信号转发与文件锁支持",
      icon = Icons.Rounded.Cloud,
      recommended = false,
      enabled = RootfsRuntimeBackend.PROROOT.id in supportedBackendIds
    ),
    OnboardingBackendOption(
      id = "chroot",
      title = "Chroot",
      subtitle = "原生内核性能；挂载隔离审计尚未完成",
      icon = Icons.Rounded.Dns,
      recommended = false,
      enabled = false
    ),
    OnboardingBackendOption(
      id = "android-shell",
      title = "Android Shell",
      subtitle = "不具备完整 Linux 包管理器支持",
      icon = Icons.Rounded.Laptop,
      recommended = false,
      enabled = false
    )
  )

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Column(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        LiquidGlassSurface(
          modifier = Modifier.size(44.dp),
          level = LiquidGlassLevel.PILL,
          shape = RoundedCornerShape(12.dp)
        ) {
          Icon(
            Icons.Rounded.Dns,
            contentDescription = null,
            modifier = Modifier.padding(10.dp).size(24.dp),
            tint = MaterialTheme.colorScheme.primary
          )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text("容器与 Rootfs 选择", style = MaterialTheme.typography.headlineMedium)
          Text(
            "选定容器运行后端与 Linux 发行版（Ubuntu / Debian）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text("1. 选择容器运行后端", style = MaterialTheme.typography.titleMedium)
          Text(
            backendOptions.firstOrNull { it.id == state.selectedBackendId }?.title
              ?.let { "$it · 已选择" } ?: "选择一个后端",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          backendOptions.take(2).forEach { option ->
            BackendOptionCard(
              option = option,
              selected = state.selectedBackendId == option.id,
              modifier = Modifier.weight(1f),
              onClick = {
                if (option.enabled && state.selectedBackendId != option.id) {
                  viewModel.selectBackend(option.id)
                  haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                  onTelemetry("SegmentTick")
                }
              }
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          backendOptions.drop(2).forEach { option ->
            BackendOptionCard(
              option = option,
              selected = false,
              modifier = Modifier.weight(1f),
              onClick = {}
            )
          }
        }
      }

      LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text("2. 选择 Rootfs 系统", style = MaterialTheme.typography.titleMedium)
            Text(
              "${selectedDistro.label} · ${state.selectedVersion}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            viewModel.distros.forEach { distro ->
              FilterChip(
                selected = state.selectedDistroId == distro.id,
                onClick = {
                  if (state.selectedDistroId != distro.id) {
                    viewModel.selectDistro(distro.id)
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onTelemetry("SegmentTick")
                  }
                },
                label = {
                  Text(
                    when (distro.id) {
                      "ubuntu" -> "Ubuntu · 推荐"
                      "debian" -> "Debian · 稳定"
                      else -> distro.label
                    }
                  )
                },
                modifier = Modifier.weight(1f)
              )
            }
          }

          Text(
            selectedDistro.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            selectedDistro.versions.forEachIndexed { index, version ->
              val selected = state.selectedVersion == version
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow
                  )
                  .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp)
                  )
                  .clickable {
                    if (!selected) {
                      viewModel.selectVersion(version)
                      haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                      onTelemetry("SegmentTick")
                    }
                  }
                  .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    when {
                      distroVersionTitle(selectedDistro.id, version) != null ->
                        distroVersionTitle(selectedDistro.id, version).orEmpty()
                      else -> version
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                  )
                  Text(
                    when {
                      selectedDistro.id == "ubuntu" && index == 0 -> "arm64 · 推荐"
                      selectedDistro.id == "debian" -> "arm64 · 稳定版本"
                      else -> "受支持的 Rootfs 版本"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                if (selected) {
                  Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "当前选择",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                  )
                }
              }
            }
          }
        }
      }

      state.error?.let { error ->
        LiquidGlassSurface(level = LiquidGlassLevel.WELL, shape = RoundedCornerShape(14.dp)) {
          Text(
            error,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
          )
        }
      }
      Spacer(Modifier.height(2.dp))
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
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
        text = "配置工具链",
        icon = Icons.AutoMirrored.Rounded.ArrowForward,
        contentDescriptionText = "配置工具链，第 3 页共 5 页",
        enabled = state.selectedVersion.isNotBlank() && state.selectedBackendId in supportedBackendIds,
        onClick = {
          haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
          onTelemetry("ToggleOn")
          onNext()
        }
      )
    }
  }
}

@Composable
private fun BackendOptionCard(
  option: OnboardingBackendOption,
  selected: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit
) {
  val shape = RoundedCornerShape(16.dp)
  LiquidGlassSurface(
    modifier = modifier,
    level = LiquidGlassLevel.CARD,
    shape = shape
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(
          if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.38f)
          else androidx.compose.ui.graphics.Color.Transparent
        )
        .border(
          width = if (selected) 2.dp else 1.dp,
          color = if (selected) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
          shape = shape
        )
        .clickable(enabled = option.enabled, onClick = onClick)
        .padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(
          option.icon,
          contentDescription = null,
          tint = if (option.enabled) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
          modifier = Modifier.size(22.dp)
        )
        if (selected) {
          Icon(
            Icons.Rounded.CheckCircle,
            contentDescription = "已选择",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
          )
        } else if (option.recommended) {
          Text("推荐", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        } else if (!option.enabled) {
          Text("暂不可用", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Text(
        option.title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = if (option.enabled) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant
      )
      Text(
        option.subtitle,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        minLines = 2
      )
    }
  }
}

private fun distroVersionTitle(distroId: String, version: String): String? = when {
  distroId == "ubuntu" && version == "24.04" -> "24.04 LTS (Noble)"
  distroId == "ubuntu" && version == "22.04" -> "22.04 LTS (Jammy)"
  distroId == "ubuntu" && version == "20.04" -> "20.04 LTS (Focal)"
  distroId == "debian" && version.equals("bookworm", ignoreCase = true) -> "12 (Bookworm)"
  else -> null
}
