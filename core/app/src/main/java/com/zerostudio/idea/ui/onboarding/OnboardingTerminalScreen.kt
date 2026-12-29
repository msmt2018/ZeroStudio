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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
  var rootfsVersionsExpanded by rememberSaveable { mutableStateOf(false) }
  val selectedDistro = viewModel.distros.first { it.id == state.selectedDistroId }
  val supportedBackendIds = viewModel.backends.map { it.id }.toSet()
  val backendOptions = listOf(
    OnboardingBackendOption(
      id = "proot",
      title = "PRoot",
      subtitle = "免 Root 通用挂载，兼容性最佳",
      icon = Icons.Rounded.Terminal,
      recommended = true,
      enabled = "proot" in supportedBackendIds
    ),
    OnboardingBackendOption(
      id = "proroot",
      title = "ProRoot",
      subtitle = "增强信号转发与文件锁支持",
      icon = Icons.Rounded.Cloud,
      recommended = false,
      enabled = "proroot" in supportedBackendIds
    ),
    OnboardingBackendOption(
      id = "chroot",
      title = "Chroot",
      subtitle = "需要设备 Root 授权；部署和运行均由 Runtime 管理",
      icon = Icons.Rounded.Dns,
      recommended = false,
      enabled = "chroot" in supportedBackendIds
    )
  )

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Column(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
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

        backendOptions.firstOrNull { it.id == "chroot" }?.let { option ->
          BackendOptionCard(
            option = option,
            selected = state.selectedBackendId == option.id,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
              if (option.enabled && state.selectedBackendId != option.id) {
                viewModel.selectBackend(option.id)
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onTelemetry("SegmentTick")
              }
            }
          )
          if (state.selectedBackendId == "chroot") {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Checkbox(
                checked = state.chrootRootAccessConfirmed,
                onCheckedChange = viewModel::confirmChrootRootAccess
              )
              Text(
                "我确认允许 ZeroStudio 请求设备 Root 权限，用于安装和启动 Chroot 环境。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
              )
            }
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
              "${selectedDistro.label} · ${viewModel.versionLabel(selectedDistro.id, state.selectedVersion)}",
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

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(MaterialTheme.colorScheme.surfaceContainerLow)
              .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp)
              )
              .clickable { rootfsVersionsExpanded = !rootfsVersionsExpanded }
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                viewModel.versionLabel(selectedDistro.id, state.selectedVersion),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
              )
              Text(
                "已选择版本 · 点击展开全部版本",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Icon(
              if (rootfsVersionsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = if (rootfsVersionsExpanded) "收起版本列表" else "展开版本列表",
              tint = MaterialTheme.colorScheme.primary
            )
          }

          AnimatedVisibility(
            visible = rootfsVersionsExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
          ) {
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(5.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              itemsIndexed(selectedDistro.versions, key = { _, version -> version }) { index, version ->
                val selected = state.selectedVersion == version
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                      if (selected) MaterialTheme.colorScheme.secondaryContainer
                      else androidx.compose.ui.graphics.Color.Transparent
                    )
                    .clickable {
                      if (!selected) {
                        viewModel.selectVersion(version)
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onTelemetry("SegmentTick")
                      }
                      rootfsVersionsExpanded = false
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      viewModel.versionLabel(selectedDistro.id, version),
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                    Text(
                      if (selectedDistro.id == "ubuntu" && index == 0) "当前设备 ABI · 目录版本"
                      else "当前设备 ABI · 可安装版本",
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
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(
          Icons.Rounded.Dns,
          contentDescription = null,
          tint = if (state.rootfsReady) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(16.dp)
        )
        Text(
          when {
            state.isPreparingRootfs -> "Terminal Runtime 正在部署 Rootfs · " +
              (state.preparationProgress * 100f).toInt().coerceIn(0, 100) + "%"
            !state.runtimeReady -> "正在检查 Terminal Runtime 状态"
            state.isChecking -> "正在检查已安装的 Rootfs"
            state.rootfsReady -> "所选 Rootfs 已由 Terminal Runtime 安装并验证"
            else -> "Rootfs 将在下一步由 Terminal Runtime 下载、校验并初始化"
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
        enabled = state.selectedVersion.isNotBlank() && state.selectedBackendId in supportedBackendIds &&
          (state.selectedBackendId != "chroot" || state.chrootRootAccessConfirmed),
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

