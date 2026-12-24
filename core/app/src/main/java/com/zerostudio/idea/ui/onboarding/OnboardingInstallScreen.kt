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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.common.compose.theme.ZeroStudioExtendedTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainInstallOptions
import com.zerostudio.idea.domain.usecase.toolchain.ToolchainDeploymentPhase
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
  val terminalPaused by terminalViewModel.terminalPaused.collectAsStateWithLifecycle()
  val rootfsUiState by terminalViewModel.uiState.collectAsStateWithLifecycle()
  val sdkmanSelected by setupViewModel.sdkmanSelectedJavaVersion.collectAsStateWithLifecycle()
  val isInstalling = installState.isInstalling
  val isComplete = installState.isComplete
  val progress = installState.progress.coerceIn(0f, 1f)
  val logs = installState.logLines
  var copied by remember { mutableStateOf(false) }
  var isCmdInputVisible by rememberSaveable { mutableStateOf(false) }
  var customCmdInput by rememberSaveable { mutableStateOf("") }
  val haptic = LocalHapticFeedback.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val canRunCustomCmd = customCmdInput.isNotBlank() && terminalSession?.isRunning == true && !terminalPaused
  val runCustomCmd = {
    val command = customCmdInput.trim()
    if (command.isNotEmpty() && terminalSession?.isRunning == true && !terminalPaused) {
      haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
      onTelemetry("ToggleOn")
      if (terminalViewModel.sendTerminalInput(command + "\n")) {
        customCmdInput = ""
        keyboardController?.hide()
      }
    }
  }

  LaunchedEffect(copied) {
    if (copied) {
      delay(1500)
      copied = false
    }
  }
  val stateLabel = when {
    installState.phase == ToolchainDeploymentPhase.CANCELLED -> ToolchainDeploymentPhase.CANCELLED.label
    installState.error != null || rootfsUiState.error != null -> ToolchainDeploymentPhase.FAILED.label
    isInstalling -> installState.phase.label
    !rootfsReady -> "Rootfs 待安装"
    isComplete -> ToolchainDeploymentPhase.READY.label
    else -> ToolchainDeploymentPhase.IDLE.label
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

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("部署状态机", style = MaterialTheme.typography.titleMedium)
            Text("FSM: $stateLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
          }
          Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
        }
        if (isInstalling &&
          (installState.phase == ToolchainDeploymentPhase.DOWNLOADING_ROOTFS ||
            installState.phase == ToolchainDeploymentPhase.DOWNLOADING_RUNTIME) &&
          installState.totalBytes <= 0L
        ) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
          LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        if (installState.downloadedBytes > 0L) {
          Text(
            if (installState.totalBytes > 0L) {
              "下载 ${formatInstallBytes(installState.downloadedBytes)} / ${formatInstallBytes(installState.totalBytes)}"
            } else {
              "已下载 ${formatInstallBytes(installState.downloadedBytes)}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          StepStatus(
            "Rootfs",
            isInstalling && installState.phase in setOf(
              ToolchainDeploymentPhase.PREPARING_RUNTIME,
              ToolchainDeploymentPhase.DOWNLOADING_RUNTIME,
              ToolchainDeploymentPhase.DOWNLOADING_ROOTFS,
              ToolchainDeploymentPhase.VERIFYING_ROOTFS,
              ToolchainDeploymentPhase.INITIALIZING_ROOTFS
            ),
            rootfsReady || installState.phase in setOf(
              ToolchainDeploymentPhase.INSTALLING_JDK,
              ToolchainDeploymentPhase.INSTALLING_ANDROID_SDK,
              ToolchainDeploymentPhase.VERIFYING_TOOLCHAIN,
              ToolchainDeploymentPhase.READY
            )
          )
          StepStatus(
            "前置包",
            isInstalling && installState.phase == ToolchainDeploymentPhase.INITIALIZING_ROOTFS,
            installState.phase in setOf(
              ToolchainDeploymentPhase.INSTALLING_JDK,
              ToolchainDeploymentPhase.INSTALLING_ANDROID_SDK,
              ToolchainDeploymentPhase.VERIFYING_TOOLCHAIN,
              ToolchainDeploymentPhase.READY
            )
          )
          StepStatus(
            "JDK",
            isInstalling && installState.phase == ToolchainDeploymentPhase.INSTALLING_JDK,
            installState.phase in setOf(
              ToolchainDeploymentPhase.INSTALLING_ANDROID_SDK,
              ToolchainDeploymentPhase.VERIFYING_TOOLCHAIN,
              ToolchainDeploymentPhase.READY
            )
          )
          StepStatus(
            "工具链",
            isInstalling && installState.phase in setOf(
              ToolchainDeploymentPhase.INSTALLING_ANDROID_SDK,
              ToolchainDeploymentPhase.VERIFYING_TOOLCHAIN
            ),
            isComplete
          )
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
          Text("root@ZeroStudio:~$ bootstrap-all", modifier = Modifier.weight(1f).padding(start = 7.dp), style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
          TooltipBox(
            positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
            tooltip = {
              RichTooltip(title = { Text("PTY 会话用途") }) {
                Column(
                  modifier = Modifier.widthIn(max = 300.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  Text(
                    "该 PTY 会话运行在所选 proot/chroot Rootfs 中，用于执行 Rootfs 解包、APT 初始化、SDKMAN JDK 安装，以及 Android SDK、NDK 和 CMake 工具链配置。",
                    style = MaterialTheme.typography.bodySmall
                  )
                  Text(
                    "安装期间可查看当前会话输出，也可以直接向同一个 PTY 会话发送自定义命令。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                  ) {
                    Text(
                      "自定义命令",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                      if (isCmdInputVisible) "收起" else "输入命令",
                      modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable {
                          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                          onTelemetry("SegmentTick")
                          isCmdInputVisible = !isCmdInputVisible
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary
                    )
                  }
                  AnimatedVisibility(visible = isCmdInputVisible) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                      ) {
                        Text(
                          "$",
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.primary
                        )
                        BasicTextField(
                          value = customCmdInput,
                          onValueChange = { customCmdInput = it },
                          singleLine = true,
                          textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = ZeroStudioExtendedTheme.colors.terminalText
                          ),
                          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                          keyboardActions = KeyboardActions(onSend = { runCustomCmd() }),
                          modifier = Modifier.weight(1f),
                          decorationBox = { innerTextField ->
                            Box {
                              if (customCmdInput.isEmpty()) {
                                Text(
                                  text = "输入命令，例如 uname -m",
                                  style = MaterialTheme.typography.bodySmall,
                                  color = ZeroStudioExtendedTheme.colors.terminalText.copy(alpha = 0.5f)
                                )
                              }
                              innerTextField()
                            }
                          }
                        )
                        Text(
                          text = "执行",
                          style = MaterialTheme.typography.bodySmall,
                          color = if (canRunCustomCmd) {
                            MaterialTheme.colorScheme.onPrimary
                          } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                          },
                          modifier = Modifier
                            .clip(CircleShape)
                            .background(
                              if (canRunCustomCmd) MaterialTheme.colorScheme.primary
                              else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable(enabled = canRunCustomCmd) { runCustomCmd() }
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                      }
                    }
                  }
                  if (terminalSession?.isRunning != true) {
                    Text(
                      "PTY 会话启动后即可执行自定义命令。",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                }
              }
            },
            state = tooltipState
          ) {
            IconButton(onClick = { scope.launch { tooltipState.show() } }) {
              Icon(Icons.Rounded.Info, contentDescription = "PTY 会话用途说明", tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
          ) {
            IconButton(
              onClick = {
                if (terminalPaused) terminalViewModel.resumeTerminalSession()
                else terminalViewModel.pauseTerminalSession()
              },
              enabled = terminalSession?.isRunning == true
            ) {
              Icon(
                if (terminalPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = if (terminalPaused) "恢复终端会话" else "暂停终端会话"
              )
            }
          }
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
          installState.error ?: rootfsUiState.error ?: completionError.orEmpty(),
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error
        )
      }
    }

    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      if (!isInstalling && !isComplete) {
        SquircleProgressButton(
          currentStep = 4,
          width = 56.dp,
          icon = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescriptionText = "返回工具链配置",
          onClick = onPrevious
        )
      }
      if (isInstalling || rootfsUiState.isPreparingRootfs) {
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
            isComplete -> if (isCompleting) "正在校验…" else "进入主界面"
            installState.error != null || rootfsUiState.error != null -> "重新安装"
            else -> "开始安装"
          },
          icon = when {
            isComplete -> Icons.Rounded.RocketLaunch
            installState.error != null || rootfsUiState.error != null -> Icons.Rounded.Error
            else -> Icons.Rounded.PlayArrow
          },
          contentDescriptionText = when {
            isComplete -> "安装完成，进入主界面"
            installState.error != null || rootfsUiState.error != null -> "通过 terminal:app PTY 重新安装 Rootfs 与工具链"
            else -> "通过 terminal:app PTY 安装 Rootfs、SDKMAN JDK 与 Android 工具链"
          },
          enabled = !isCompleting && (isComplete || sdkmanSelected?.isNotBlank() == true),
          onClick = {
            when {
              isComplete -> {
                onClearCompletionError()
                onFinish()
              }
              else -> {
                setupViewModel.installToolchain(options, terminalViewModel)
                onTelemetry("ToggleOn")
              }
            }
          }
        )
      }
    }
  }
}

private fun formatInstallBytes(bytes: Long): String {
  val units = arrayOf("B", "KB", "MB", "GB", "TB")
  var value = bytes.toDouble()
  var unit = 0
  while (value >= 1024.0 && unit < units.lastIndex) {
    value /= 1024.0
    unit++
  }
  return String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit])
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
