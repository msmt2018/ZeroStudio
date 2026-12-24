/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.common.compose.theme.ZeroStudioExtendedTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.SdkmanJavaCatalog
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel
import com.zerostudio.idea.terminal.ui.components.EmbeddedTerminalView
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingInstallScreen(
  setupViewModel: ToolchainInstallViewModel,
  options: ToolchainInstallOptions,
  rootfsSummary: String,
  rootfsReady: Boolean,
  rootfsSessionRequested: Boolean,
  terminalViewModel: TerminalInitializationViewModel,
  onPrevious: () -> Unit,
  onFinish: () -> Unit,
  completionError: String?,
  isCompleting: Boolean,
  onClearCompletionError: () -> Unit,
  onTelemetry: (String) -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val tooltipState = rememberTooltipState()
  val installState by setupViewModel.installState.collectAsStateWithLifecycle()
  val terminalSession by terminalViewModel.terminalSession.collectAsStateWithLifecycle()
  val rootfsUiState by terminalViewModel.uiState.collectAsStateWithLifecycle()
  val sdkmanSelected by setupViewModel.sdkmanSelectedJavaVersion.collectAsStateWithLifecycle()
  val isInstalling = installState.isInstalling
  val isComplete = installState.isComplete
  val progress = installState.progress.coerceIn(0f, 1f)
  val logs = installState.logLines
  var copied by remember { mutableStateOf(false) }

  LaunchedEffect(copied) {
    if (copied) {
      delay(1500)
      copied = false
    }
  }
  val stateLabel = when {
    installState.error != null || rootfsUiState.error != null -> "ERROR"
    rootfsUiState.isPreparingRootfs -> "PREPARING_ROOTFS"
    !rootfsReady && rootfsSessionRequested -> "ROOTFS_BOOTSTRAP"
    !rootfsReady -> "ROOTFS"
    isComplete -> "READY"
    isInstalling -> "INSTALLING"
    else -> "IDLE"
  }

  Column(
    modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Column(
      modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(18.dp)) {
        Icon(
          Icons.Rounded.RocketLaunch,
          contentDescription = null,
          modifier = Modifier.padding(16.dp).size(32.dp),
          tint = MaterialTheme.colorScheme.primary
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("安装与初始化", style = MaterialTheme.typography.headlineMedium)
        Text("确认清单后一键部署本地开发环境。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("安装清单", modifier = Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
          Text("4 项已选", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        ManifestRow("容器与系统", rootfsSummary)
        ManifestRow("SDK & Build", "API ${options.sdkApi} · ${options.buildTools}")
        ManifestRow("原生编译链", "NDK ${options.ndkRevision} · CMake ${options.cmakeRevision}")
        ManifestRow("SDKMAN! JDK", sdkmanSelected ?: SdkmanJavaCatalog.DEFAULT_IDENTIFIER, recommended = true)
      }
    }

    if (!rootfsReady) {
      LiquidGlassSurface(level = LiquidGlassLevel.WELL, shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Rootfs 尚未就绪", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
          Text(
            when {
              rootfsUiState.isPreparingRootfs -> "正在下载并校验 Rootfs 与终端运行时资源。"
              rootfsSessionRequested -> "Rootfs 正在 terminal:app 内嵌 PTY 会话中安装，请在本页查看实时输出。"
              else -> "开始安装后将通过 terminal:app 会话服务创建 PTY，并在其中完成 Rootfs 初始化。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("部署状态机", style = MaterialTheme.typography.titleMedium)
            Text("FSM: $stateLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
          }
          Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          StepStatus("Rootfs", !rootfsReady && isInstalling, rootfsReady)
          StepStatus("前置包", isInstalling && logs.any { it.contains("[jdk]") }, progress >= 0.28f)
          StepStatus("JDK", isInstalling && logs.any { it.contains("[jdk]") }, progress >= 0.28f)
          StepStatus("工具链", isInstalling && logs.any { it.contains("[sdk]") }, isComplete)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TelemetryCell(Modifier.weight(1f), "网络", if (isInstalling) "活动" else "待命")
          TelemetryCell(Modifier.weight(1f), "ABI", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
          TelemetryCell(Modifier.weight(1f), "任务", if (isComplete) "完成" else if (isInstalling) "执行中" else "待开始")
        }
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("zerostudio@android:~$ bootstrap-all", modifier = Modifier.weight(1f).padding(start = 7.dp), style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
          TooltipBox(
            positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
            tooltip = {
              RichTooltip(title = { Text("终端安装日志") }) {
                Text("此处显示真实工具链安装任务回传的日志，不使用模拟输出。")
              }
            },
            state = tooltipState
          ) {
            IconButton(onClick = { scope.launch { tooltipState.show() } }) {
              Icon(Icons.Rounded.Error, contentDescription = "安装日志说明", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
          IconButton(onClick = {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("ZeroStudio installation log", logs.joinToString("\n")))
            copied = true
          }) {
            Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, contentDescription = if (copied) "已复制日志" else "复制日志")
          }
        }
        if (terminalSession != null) {
          EmbeddedTerminalView(
            session = terminalSession!!,
            client = terminalViewModel.terminalClient,
            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp))
          )
        } else {
          Column(
            modifier = Modifier.fillMaxWidth().height(112.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(ZeroStudioExtendedTheme.colors.terminalSurface)
              .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            if (rootfsUiState.preparationLogs.isNotEmpty()) {
              rootfsUiState.preparationLogs.takeLast(6).forEach { line ->
                Text(line, color = ZeroStudioExtendedTheme.colors.terminalText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, maxLines = 2)
              }
            } else if (logs.isEmpty()) {
              Text("$ 等待开始安装…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
            } else {
              logs.takeLast(8).forEach { line ->
                Text(line, color = ZeroStudioExtendedTheme.colors.terminalText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, maxLines = 2)
              }
            }
          }
        }
      }
    }

    if (installState.error != null || completionError != null) {
      LiquidGlassSurface(level = LiquidGlassLevel.WELL, shape = RoundedCornerShape(14.dp)) {
        Text(
          installState.error ?: completionError.orEmpty(),
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error
        )
      }
    }

    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      if (!isInstalling && !isComplete) {
        SquircleProgressButton(
          currentStep = 4,
          width = 56.dp,
          icon = Icons.Rounded.Terminal,
          contentDescriptionText = "返回工具链配置",
          onClick = onPrevious
        )
      }
      if (isInstalling || rootfsUiState.isPreparingRootfs || (rootfsSessionRequested && !rootfsReady)) {
        Box(
          modifier = Modifier.weight(1f),
          contentAlignment = Alignment.Center
        ) {
          LiquidGlassSurface(
            modifier = Modifier.size(56.dp),
            level = LiquidGlassLevel.SQUIRCLE,
            shape = CircleShape
          ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(30.dp),
                strokeWidth = 3.dp,
                color = MaterialTheme.colorScheme.primary
              )
            }
          }
        }
      } else {
        SquircleProgressButton(
          currentStep = 4,
          width = 224.dp,
          text = when {
            !rootfsReady -> if (rootfsSessionRequested) "Rootfs 初始化中" else "初始化 Rootfs"
            isComplete -> if (isCompleting) "正在校验…" else "进入主界面"
            installState.error != null -> "重新安装"
            else -> "开始安装"
          },
          icon = when {
            !rootfsReady -> Icons.Rounded.Terminal
            isComplete -> Icons.Rounded.RocketLaunch
            installState.error != null -> Icons.Rounded.Error
            else -> Icons.Rounded.PlayArrow
          },
          contentDescriptionText = when {
            !rootfsReady -> "通过 terminal:app 会话服务初始化 Linux Rootfs"
            isComplete -> "安装完成，进入主界面"
            installState.error != null -> "重新安装工具链"
            else -> "开始安装与初始化"
          },
          enabled = !isCompleting && !rootfsUiState.isPreparingRootfs &&
            !(rootfsSessionRequested && !rootfsReady) &&
            (!rootfsReady || isComplete || sdkmanSelected?.isNotBlank() == true),
          onClick = {
            when {
              !rootfsReady -> {
                terminalViewModel.openTerminalSession()
                onTelemetry("ToggleOn")
              }
              isComplete -> {
                onClearCompletionError()
                onFinish()
              }
              else -> {
                setupViewModel.installToolchain(options, rootfsReady = rootfsReady)
                onTelemetry("ToggleOn")
              }
            }
          }
        )
      }
    }
  }
}

@Composable
private fun ManifestRow(label: String, value: String, recommended: Boolean = false) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (recommended) {
      Box(Modifier.size(7.dp).clip(CircleShape).background(ZeroStudioVisualTokens.recommendedGreen)) {}
      Spacer(Modifier.size(6.dp))
    }
    Text(value, style = MaterialTheme.typography.bodySmall, color = if (recommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
  }
}

@Composable
private fun StepStatus(label: String, active: Boolean, complete: Boolean) {
  Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Icon(
      if (complete) Icons.Rounded.CheckCircle else if (active) Icons.Rounded.HourglassTop else Icons.Rounded.Check,
      contentDescription = null,
      tint = if (complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(18.dp)
    )
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun TelemetryCell(modifier: Modifier, label: String, value: String) {
  Column(
    modifier = modifier.clip(RoundedCornerShape(10.dp))
      .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp)
  ) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
  }
}
