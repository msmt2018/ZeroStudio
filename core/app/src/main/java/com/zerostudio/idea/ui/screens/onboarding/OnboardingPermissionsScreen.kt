/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.app.NotificationManagerCompat
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.LiquidGlassWell
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import com.zerostudio.idea.app.ComposeActivitySpecialAccessCoordinator
import com.zerostudio.idea.app.ComposeSpecialAccess

private data class OnboardingPermission(
  val id: String,
  val title: String,
  val description: String
)

private val onboardingPermissions = listOf(
  OnboardingPermission("notify", "通知权限", "展示 Gradle 构建与终端后台任务进度"),
  OnboardingPermission("storage", "存储", "读写项目源码、依赖缓存与构建产物"),
  OnboardingPermission("allfiles", "所有文件访问权限", "支持外部工作区导入与 Git 仓库管理"),
  OnboardingPermission("install", "安装软件包", "编译完成后直接部署并调试目标 APK")
)

@Composable
fun OnboardingPermissionsScreen(
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onTelemetry: (String) -> Unit,
  specialAccess: ComposeActivitySpecialAccessCoordinator,
) {
  val context = LocalContext.current
  val haptic = LocalHapticFeedback.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var refreshToken by rememberSaveable { mutableIntStateOf(0) }
  var grantAllRequested by rememberSaveable { mutableStateOf(false) }
  var lastAutoRequestedPermission by rememberSaveable { mutableStateOf<String?>(null) }

  val notificationLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { refreshToken++ }
  val storageLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { refreshToken++ }
  val settingsLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) { refreshToken++ }

  val specialAccessState by specialAccess.state.collectAsStateWithLifecycle()
  val permissionStates = onboardingPermissions.map { permission ->
    val granted = if (permission.id == "allfiles") {
      specialAccessState.isGranted(ComposeSpecialAccess.ALL_FILES)
    } else {
      isOnboardingPermissionGranted(context, permission.id)
    }
    permission to granted
  }
  val grantedCount = permissionStates.count { it.second }
  val allGranted = grantedCount == onboardingPermissions.size

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) refreshToken++
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  fun requestPermission(permissionId: String) {
    requestOnboardingPermission(
      context = context,
      permissionId = permissionId,
      requestSpecialAccess = {
        runCatching { specialAccess.request(ComposeSpecialAccess.ALL_FILES) }
      },
      requestRuntime = { permissionName -> notificationLauncher.launch(permissionName) },
      requestStorage = { permissionNames -> storageLauncher.launch(permissionNames) },
      requestSettings = { intent ->
        runCatching { settingsLauncher.launch(intent) }
          .onFailure {
            if (it is ActivityNotFoundException) {
              context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
          }
      }
    )
  }

  LaunchedEffect(grantAllRequested, refreshToken) {
    if (!grantAllRequested) return@LaunchedEffect
    val nextMissing = onboardingPermissions.firstOrNull {
      if (it.id == "allfiles") {
        !specialAccess.state.value.isGranted(ComposeSpecialAccess.ALL_FILES)
      } else {
        !isOnboardingPermissionGranted(context, it.id)
      }
    }
    when {
      nextMissing == null -> {
        grantAllRequested = false
        lastAutoRequestedPermission = null
      }
      nextMissing.id == lastAutoRequestedPermission -> {
        // A denied/cancelled system request stops the sequence instead of reopening settings.
        grantAllRequested = false
      }
      else -> {
        lastAutoRequestedPermission = nextMissing.id
        delay(90L)
        requestPermission(nextMissing.id)
      }
    }
  }

  OnboardingScrollablePage(
    footer = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      LiquidGlassWell(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape
      ) {
        LiquidGlassSurface(
          modifier = Modifier.fillMaxWidth(),
          level = LiquidGlassLevel.CTA,
          shape = CircleShape
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(CircleShape)
              .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                onTelemetry("ToggleOn")
                lastAutoRequestedPermission = null
                grantAllRequested = true
              }
              .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Column {
                Text(if (allGranted) "已全部授权" else "一键申请", style = MaterialTheme.typography.titleMedium)
                Text(if (allGranted) "已全部就绪" else "待授权 ${onboardingPermissions.size - grantedCount} 项 · 返回后继续", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        SquircleProgressButton(
          currentStep = 1,
          width = 56.dp,
          icon = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescriptionText = "上一页，当前第 2 页",
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onTelemetry("SegmentTick")
            onPrevious()
          }
        )
        SquircleProgressButton(
          currentStep = 1,
          width = 176.dp,
          text = if (allGranted) "继续配置" else "下一步",
          icon = Icons.AutoMirrored.Rounded.ArrowForward,
          contentDescriptionText = "下一页，第 2 页共 5 页",
          enabled = allGranted,
          onClick = {
            if (allGranted) {
              haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
              onTelemetry("ToggleOn")
              onNext()
            } else {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onTelemetry("Reject")
            }
          }
        )
      }
      }
    }
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = RoundedCornerShape(12.dp)) {
          Icon(
            Icons.Rounded.Lock,
            contentDescription = null,
            modifier = Modifier.padding(10.dp).size(22.dp),
            tint = MaterialTheme.colorScheme.primary
          )
        }
        Column {
          Text("权限申请", style = MaterialTheme.typography.headlineMedium)
          Text(
            "ZeroStudio 需要以下系统权限以完成本地构建、APK 安装与文件管理。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }

    LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(20.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Column {
            Text("授权进度", style = MaterialTheme.typography.titleMedium)
            Text("请逐项完成系统授权", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
        Text(
          "$grantedCount / ${onboardingPermissions.size} 已授予",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary
        )
      }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      permissionStates.forEach { (permission, granted) ->
        PermissionCard(
          permission = permission,
          granted = granted,
          onClick = {
            if (!granted) {
              haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
              onTelemetry("ToggleOn")
              requestPermission(permission.id)
            }
          }
        )
      }
    }




  }
}

@Composable
private fun PermissionCard(
  permission: OnboardingPermission,
  granted: Boolean,
  onClick: () -> Unit
) {
  val icon = when (permission.id) {
    "notify" -> Icons.Rounded.NotificationsActive
    "storage" -> Icons.Rounded.FolderOpen
    "allfiles" -> Icons.Rounded.SdStorage
    else -> Icons.Rounded.InstallMobile
  }
  LiquidGlassSurface(level = LiquidGlassLevel.CARD, shape = RoundedCornerShape(18.dp)) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .clickable(enabled = !granted, onClick = onClick)
        .padding(14.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Box(
        modifier = Modifier
          .size(44.dp)
          .clip(RoundedCornerShape(12.dp))
          .background(if (granted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
      ) {
        Icon(icon, contentDescription = null, tint = if (granted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(permission.title, style = MaterialTheme.typography.titleMedium)
        Text(permission.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Icon(
            if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.TouchApp,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
          )
          Text(
            if (granted) "已授予" else "去授权",
            style = MaterialTheme.typography.labelSmall,
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }
  }
}

private fun isOnboardingPermissionGranted(context: Context, id: String): Boolean = when (id) {
  "notify" -> {
    val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
  }
  "storage" -> when {
    Build.VERSION.SDK_INT >= 33 -> true // User-selected document access replaces legacy broad storage permission.
    Build.VERSION.SDK_INT >= 23 -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    else -> true
  }
  "install" -> Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()
  else -> true
}

private fun requestOnboardingPermission(
  context: Context,
  permissionId: String,
  requestSpecialAccess: () -> Unit,
  requestRuntime: (String) -> Unit,
  requestStorage: (Array<String>) -> Unit,
  requestSettings: (Intent) -> Unit
) {
  when (permissionId) {
    "notify" -> {
      if (Build.VERSION.SDK_INT >= 33) {
        requestRuntime(Manifest.permission.POST_NOTIFICATIONS)
      } else {
        requestSettings(Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
      }
    }
    "storage" -> {
      if (Build.VERSION.SDK_INT in 23..32) {
        requestStorage(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
      }
    }
    "allfiles" -> requestSpecialAccess()
    "install" -> {
      if (Build.VERSION.SDK_INT >= 26) {
        requestSettings(
          Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:${context.packageName}"))
        )
      }
    }
  }
}
