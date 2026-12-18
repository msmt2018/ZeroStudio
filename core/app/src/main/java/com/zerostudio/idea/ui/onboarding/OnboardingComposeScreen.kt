/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.common.ui.components.SquircleProgressButton
import com.zerostudio.idea.ui.onboarding.components.OnboardingAmbientBackground
import com.zerostudio.idea.ui.onboarding.components.OnboardingGlassLevel
import com.zerostudio.idea.ui.onboarding.components.OnboardingVisualTokens
import com.zerostudio.idea.ui.onboarding.components.onboardingGlassSurface
import com.zerostudio.idea.ui.onboarding.components.onboardingLiquidWell

private data class PermissionEntry(
    val title: String,
    val detail: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val grantedInitially: Boolean = false
)

/**
 * Compose implementation of the four-page onboarding visual flow.
 *
 * Platform permission requests and toolchain installation remain injected callbacks;
 * this UI deliberately does not simulate Android grants or claim an installation
 * succeeded. The existing startup coordinator remains responsible for validation.
 */
@Composable
fun OnboardingComposeScreen(
    onRequestPermission: (String) -> Unit,
    onStartToolchainSetup: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme()
) {
    var page by remember { mutableIntStateOf(0) }
    var useDarkTheme by remember { mutableStateOf(darkTheme) }
    var selectedCapability by remember { mutableIntStateOf(0) }
    var expandedTool by remember { mutableStateOf("Android NDK") }
    var replaying by remember { mutableStateOf(false) }
    var terminalProgress by remember { mutableIntStateOf(0) }
    val permissions = remember {
        mutableStateListOf(
            PermissionEntry("通知权限", "显示 Gradle 构建与终端后台任务进度。", Icons.Outlined.Notifications),
            PermissionEntry("存储权限", "读写项目源码、依赖缓存与构建产物。", Icons.Outlined.Storage),
            PermissionEntry("所有文件访问权限", "支持外部工作区导入与 Git 仓库管理。", Icons.Outlined.Lock),
            PermissionEntry("安装软件包", "编译完成后直接部署并调试目标 APK。", Icons.Outlined.Code)
        )
    }
    val grantedCount = permissions.count { it.grantedInitially }
    OnboardingAmbientBackground(
        page = page,
        darkTheme = useDarkTheme,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            OnboardingHeader(page = page + 1, darkTheme = useDarkTheme, onToggleTheme = { useDarkTheme = !useDarkTheme })
            Spacer(Modifier.height(16.dp))
            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "onboarding_page"
            ) { target ->
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (target) {
                        0 -> WelcomePage(
                            selectedCapability = selectedCapability,
                            onCapabilitySelected = { selectedCapability = it }
                        )
                        1 -> PermissionsPage(
                            entries = permissions,
                            onRequest = onRequestPermission,
                            onRequestAll = {
                                permissions.filterNot { it.grantedInitially }
                                    .forEach { entry -> onRequestPermission(entry.title) }
                            }
                        )
                        2 -> ToolchainPage(
                            expandedTool = expandedTool,
                            onExpand = { expandedTool = if (expandedTool == it) "" else it }
                        )
                        else -> TerminalPage(
                            progress = terminalProgress,
                            replaying = replaying,
                            onReplay = { /* Runtime-backed PTY replay is not wired yet. */ }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OnboardingFooter(
                page = page,
                canContinue = page != 3 || grantedCount == permissions.size,
                onBack = { page = (page - 1).coerceAtLeast(0) },
                onNext = {
                    if (page < 3) {
                        if (page == 2) onStartToolchainSetup()
                        page++
                    } else onFinish()
                }
            )
        }
    }
}

@Composable
private fun OnboardingHeader(page: Int, darkTheme: Boolean, onToggleTheme: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
            modifier = Modifier.onboardingGlassSurface(
                OnboardingGlassLevel.Pill, CircleShape, darkTheme
            )
        ) {
            Text(
                "%02d / 04".format(page),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.onboardingGlassSurface(
                    OnboardingGlassLevel.Pill, CircleShape, darkTheme
                ).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Vibration, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Haptic Ready", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                modifier = Modifier.size(40.dp).clickable(onClick = onToggleTheme),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (darkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = if (darkTheme) "切换到浅色主题" else "切换到深色主题",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomePage(selectedCapability: Int, onCapabilitySelected: (Int) -> Unit) {
    Spacer(Modifier.height(30.dp))
    Box(
        modifier = Modifier.size(188.dp)
            .background(
                androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(Color(0x667C4DFF), Color(0x227C4DFF), Color.Transparent)
                ),
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Outlined.Code,
            contentDescription = "Android development",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(104.dp)
        )
    }
    Spacer(Modifier.height(18.dp))
    Text("欢迎", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
    Text(
        "学习、构建、启动，一切尽在您的 Android 设备上。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)
    )
    val capabilities = listOf("Kotlin & Gradle", "NDK & CMake", "Zsh 终端")
    val captions = listOf(
        "使用 Kotlin 与 Gradle 构建 Android 项目。",
        "通过 NDK 与 CMake 编译原生代码。",
        "在集成终端中运行命令与开发工具。"
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        capabilities.forEachIndexed { index, label ->
            FilterChip(
                selected = selectedCapability == index,
                onClick = { onCapabilitySelected(index) },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f)),
        shape = RoundedCornerShape(20.dp)
    ) {
        Text(
            captions[selectedCapability],
            modifier = Modifier.padding(18.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PermissionsPage(
    entries: List<PermissionEntry>,
    onRequest: (String) -> Unit,
    onRequestAll: () -> Unit
) {
    PageHeading("权限申请", "授予必要权限，以启用项目访问、后台任务与 APK 部署。", Icons.Outlined.Lock)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary)
        Text("  授权进度", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text("${entries.count { it.grantedInitially }} / 4 已授予", fontFamily = FontFamily.Monospace)
    }
    entries.forEach { item ->
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                .clickable { if (!item.grantedInitially) onRequest(item.title) },
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (item.grantedInitially)
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(item.icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold)
                    Text(item.detail, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    if (item.grantedInitially) "已授予" else "去授权",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            .onboardingLiquidWell(darkTheme = androidx.compose.foundation.isSystemInDarkTheme()),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent
    ) {
        Button(
            onClick = onRequestAll,
            modifier = Modifier.fillMaxWidth().padding(4.dp).height(52.dp),
            shape = RoundedCornerShape(20.dp)
        ) {
            Icon(Icons.Outlined.FlashOn, null)
            Spacer(Modifier.width(8.dp))
            Text("一键申请")
        }
    }
}

@Composable
private fun ToolchainPage(expandedTool: String, onExpand: (String) -> Unit) {
    PageHeading("SDK 与工具链", "选择用于项目构建与终端开发的基础环境。", Icons.Outlined.Code)
    Text(
        "SDK 与构建工具链",
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleMedium
    )
    val tools = listOf(
        "Android SDK Platform" to listOf("API 35", "API 34", "API 33"),
        "Build-Tools" to listOf("35.0.0", "34.0.0", "33.0.3"),
        "Android NDK" to listOf("r27c (27.2.12479018 · LTS)", "r26d", "r25c"),
        "JDK & CMake" to listOf("JDK 17 + CMake 3.30.5", "JDK 21 + CMake 3.30.5")
    )
    tools.forEach { (name, versions) ->
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
        ) {
            Column(Modifier.fillMaxWidth().clickable { onExpand(name) }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Text(if (expandedTool == name) "收起" else "选择")
                }
                if (expandedTool == name) {
                    versions.forEachIndexed { index, version ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onExpand("") }.padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(version, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            if (index == 0) Icon(Icons.Outlined.Terminal, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    Text("附加配置", modifier = Modifier.fillMaxWidth().padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("安装 Git", "安装 SSH", "GitHub 镜像").forEach { AssistChip(onClick = {}, label = { Text(it) }) }
    }
}

@Composable
private fun TerminalPage(progress: Int, replaying: Boolean, onReplay: () -> Unit) {
    PageHeading("终端初始化", "等待启动真实环境初始化任务；此页面不会伪造安装进度或成功状态。", Icons.Outlined.Terminal)
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.76f))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("等待初始化服务", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text("$progress%", fontFamily = FontFamily.Monospace)
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            )
        }
    }
    listOf(
        "JDK" to "等待环境检测",
        "Android SDK / Build-Tools" to "等待环境检测",
        "Android NDK / CMake" to "等待环境检测",
        "Zsh PTY / Git" to "等待环境检测"
    ).forEach { (name, state) ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
            Text(name, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium)
            Text(state, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0F0D13)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("zerostudio@android:~$ init-env", color = Color(0xFFE6E0E9),
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text("日志由运行时提供", color = Color(0xFFCFBCFF), modifier = Modifier.padding(6.dp), fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                 "等待 Onboarding runtime 提供真实 PTY 输出与安装状态…",
                color = Color(0xFFB8E6C1),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
                    }
    }
}

@Composable
private fun PageHeading(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(52.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OnboardingFooter(
    page: Int,
    canContinue: Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (page > 0) {
            SquircleProgressButton(
                currentStep = page,
                width = 56.dp,
                height = 56.dp,
                icon = Icons.Outlined.ChevronLeft,
                contentDescriptionText = "上一页，第 ${page + 1} 页",
                onClick = onBack
            )
            Spacer(Modifier.width(12.dp))
        }
        SquircleProgressButton(
            currentStep = page,
            width = if (page == 0) 224.dp else 176.dp,
            height = 56.dp,
            text = when (page) {
                0 -> "开始配置"
                1 -> "下一步"
                2 -> "开始配置"
                else -> "进入应用"
            },
            icon = if (page == 3) Icons.Outlined.RocketLaunch else Icons.Outlined.ArrowForward,
            contentDescriptionText = when (page) {
                0 -> "开始配置"
                1 -> "下一步"
                2 -> "开始配置"
                else -> "进入应用"
            },
            enabled = canContinue,
            onClick = onNext
        )
    }
}
