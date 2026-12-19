/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.onboarding

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.zerostudio.idea.R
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
                            progress = 0,
                            replaying = false,
                            onReplay = {}
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OnboardingFooter(
                page = page,
                canContinue = true,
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
    val transition = rememberInfiniteTransition(label = "welcome_hero")
    val floatY by transition.animateFloat(
        initialValue = 0f,
        targetValue = -9f,
        animationSpec = infiniteRepeatable(tween(2800), RepeatMode.Reverse),
        label = "welcome_hero_float"
    )
    val capabilities = listOf(
        "Kotlin & Gradle" to "使用 Kotlin 与 Gradle 构建 Android 项目。",
        "NDK & CMake" to "通过 NDK 与 CMake 编译原生代码。",
        "Zsh 终端" to "在集成终端中运行命令与开发工具。"
    )
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = painterResource(R.drawable.onboarding_welcome_hero),
            contentDescription = "ZeroStudio 3D 火箭与 Android 开发工作台插画",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(260.dp).graphicsLayer { translationY = floatY }
        )
        Spacer(Modifier.height(8.dp))
        Text("欢迎", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
        Text(
            "学习、构建、启动，一切尽在您的 Android 设备上。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            capabilities.forEachIndexed { index, item ->
                FilterChip(
                    selected = selectedCapability == index,
                    onClick = { onCapabilitySelected(index) },
                    label = { Text(item.first, fontSize = 12.sp) },
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.58f),
            tonalElevation = 1.dp
        ) {
            Text(
                capabilities[selectedCapability].second,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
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
    var repairNativeToolchain by remember { mutableStateOf(false) }
    val selectedVersions = remember {
        androidx.compose.runtime.mutableStateMapOf(
            "Android SDK Platform" to "API 35",
            "Build-Tools" to "35.0.0",
            "Android NDK" to "r27c",
            "CMake" to "3.30.5"
        )
    }
    val tools = listOf(
        ToolchainRowSpec("Android SDK Platform", "必选核心组件", Icons.Outlined.Code, listOf(
            "API 35" to "API 35 · Android 15（推荐）",
            "API 34" to "API 34 · Android 14",
            "API 33" to "API 33 · Android 13"
        )),
        ToolchainRowSpec("Build-Tools", "62 MB · aapt2 / d8", Icons.Outlined.FlashOn, listOf(
            "35.0.0" to "35.0.0（最新稳定版）",
            "34.0.0" to "34.0.0",
            "33.0.3" to "33.0.3"
        )),
        ToolchainRowSpec("Android NDK", "Side-by-side 原生编译链", Icons.Outlined.Storage, listOf(
            "r27c" to "r27c（27.2.12479018 · LTS）",
            "r26d" to "r26d（26.3.11579264）",
            "r25c" to "r25c（25.2.9519653）"
        )),
        ToolchainRowSpec("CMake", "原生 C/C++ 构建系统", Icons.Outlined.Terminal, listOf(
            "3.30.5" to "3.30.5（推荐）",
            "3.22.1" to "3.22.1（LTS）"
        ))
    )

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.76f),
            tonalElevation = 1.dp
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.onboarding_toolchain_hero),
                    contentDescription = "SDK 与构建工具链 3D 插画",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(88.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("SDK 与工具链", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "为每个构建工具选择目标版本与附加环境。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.74f),
            tonalElevation = 1.dp
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(
                        role = androidx.compose.ui.semantics.Role.Switch,
                        onClickLabel = if (repairNativeToolchain) "关闭原生工具链修复" else "开启原生工具链修复"
                    ) { repairNativeToolchain = !repairNativeToolchain }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("修复 NDK / CMake", style = MaterialTheme.typography.titleMedium)
                    Text("自动校验并修复原生编译链", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    shape = CircleShape,
                    color = if (repairNativeToolchain) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            if (repairNativeToolchain) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (repairNativeToolchain) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            if (repairNativeToolchain) "已开启" else "未开启",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (repairNativeToolchain) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SDK 与构建工具链", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("已选 4 项 · 1.08 GB", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                tools.forEachIndexed { index, tool ->
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(
                                    role = androidx.compose.ui.semantics.Role.Button,
                                    onClickLabel = if (expandedTool == tool.title) "收起版本列表" else "展开版本列表"
                                ) { onExpand(if (expandedTool == tool.title) "" else tool.title) }
                                .padding(vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(tool.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(23.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tool.title, style = MaterialTheme.typography.titleMedium)
                                Text(tool.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        selectedVersions.getValue(tool.title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (expandedTool == tool.title) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = if (expandedTool == tool.title) -90f else 90f }
                                    )
                                }
                            }
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = expandedTool == tool.title,
                            enter = androidx.compose.animation.expandVertically() + fadeIn(),
                            exit = androidx.compose.animation.shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(5.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                tool.options.forEach { (value, label) ->
                                    val selected = selectedVersions.getValue(tool.title) == value
                                    Row(
                                        modifier = Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                            .clickable(
                                                role = androidx.compose.ui.semantics.Role.RadioButton,
                                                onClickLabel = "选择$label"
                                            ) {
                                                selectedVersions[tool.title] = value
                                                onExpand("")
                                            }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            label,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (selected) {
                                            Icon(Icons.Outlined.CheckCircle, contentDescription = "已选择", tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (index != tools.lastIndex) {
                        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

private data class ToolchainRowSpec(
    val title: String,
    val subtitle: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val options: List<Pair<String, String>>
)

@Composable
private fun TerminalPage(progress: Int, replaying: Boolean, onReplay: () -> Unit) {
    val safeProgress = progress.coerceIn(0, 100)
    val stages = listOf(
        "JDK 17 运行环境" to "等待初始化事件",
        "Android SDK / Build-Tools" to "等待初始化事件",
        "Android NDK / CMake" to "等待初始化事件",
        "Zsh PTY / Git" to "等待初始化事件"
    )
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f))
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.onboarding_terminal_hero),
                    contentDescription = "ZeroStudio Android 终端初始化 3D 插画",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(88.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text("终端初始化", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text("部署 Zsh PTY、JDK 与 Android SDK 工具链。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (safeProgress == 0) "环境配置等待启动" else "正在初始化环境", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text("${safeProgress}%", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                }
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { safeProgress / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.66f))
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                stages.forEachIndexed { index, stage ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stage.first, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium)
                        Text(stage.second, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (index != stages.lastIndex) {
                        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF0F0D13),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x33494451))
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("zerostudio@android:~$ init-env", Modifier.weight(1f), color = Color(0xFFE6E0E9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Text(if (replaying) "重放中…" else "PTY 实时日志", color = Color(0xFFCFBCFF), fontSize = 11.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text("等待终端运行时连接并提供真实 PTY 输出…", color = Color(0xFFB8E6C1), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.TextButton(onClick = onReplay, enabled = false, modifier = Modifier.align(Alignment.End)) {
                    Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("重放日志")
                }
            }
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
        horizontalArrangement = if (page == 0) Arrangement.Center else Arrangement.SpaceBetween,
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
