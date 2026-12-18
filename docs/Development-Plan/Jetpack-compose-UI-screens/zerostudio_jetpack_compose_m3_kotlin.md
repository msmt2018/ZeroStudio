# 关于 ZeroStudio — Jetpack Compose Material 3 UI/UX 源码 (Kotlin)

本文件提供 **ZeroStudio「关于」页面** 的完整 Jetpack Compose Material 3 自适应实现，覆盖全部已设计页面与交互状态：
- **Compact（竖屏手机 `< 600dp`）**：单栏结构 + `ModalBottomSheet` 抽屉（支持「开源协议」「赞助者鸣谢」「项目贡献者」「更新日志与诊断」独立抽屉）
- **Medium（折叠屏 / 竖屏平板 `600dp–840dp`）**：`NavigationRail` 侧边窄导轨 + 顶部信息卡 + `SingleChoiceSegmentedButtonRow` 三段式标签页
- **Expanded（横屏平板 / 桌面 `>= 840dp`）**：Master-Detail 双栏布局 + `VerticalDivider` 视觉分隔线 + `AnimatedContent` 详情切换
- **交互与反馈**：`ripple()` 状态层水波纹、`Spring` 弹性按压缩放与 `LocalHapticFeedback` 触觉反馈

---

## 1. 自适应主框架 (`AboutAdaptiveScreen.kt`)

```kotlin
package com.example.zerostudio.ui.about

import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowWidthSizeClass

enum class AboutDetailPane { CONTRIBUTORS, LICENSES, CHANGELOG }
enum class AboutSheetType { LICENSES, SPONSORS, CONTRIBUTORS, CHANGELOG }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutAdaptiveScreen(
    onBack: () -> Unit
) {
    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val widthClass = windowSizeClass.windowWidthSizeClass
    val haptic = LocalHapticFeedback.current

    var activePane by remember { mutableStateOf(AboutDetailPane.CONTRIBUTORS) }
    var activeSheet by remember { mutableStateOf<AboutSheetType?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text(
                        if (widthClass == WindowWidthSizeClass.COMPACT) "关于" else "关于 ZeroStudio"
                    )
                },
                actions = {
                    if (widthClass != WindowWidthSizeClass.COMPACT) {
                        AssistChip(
                            onClick = {},
                            label = { Text("v20261117-01 · arm64-v8a · Android 15") }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        when (widthClass) {
            WindowWidthSizeClass.EXPANDED -> {
                // Expanded: Master-Detail 双栏自适应布局
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Column(
                        modifier = Modifier
                            .width(380.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        HeroIdentityCard()
                        MasterNavigationCard(
                            activePane = activePane,
                            onSelectPane = {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                activePane = it
                            }
                        )
                        SponsorshipSupportCard(
                            onOpenSponsors = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                activeSheet = AboutSheetType.SPONSORS
                            }
                        )
                    }

                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp)
                    ) {
                        AnimatedContent(
                            targetState = activePane,
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInVertically(
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    ),
                                    initialOffsetY = { it / 16 }
                                )) togetherWith fadeOut(tween(150))
                            },
                            label = "AboutDetailTransition"
                        ) { pane ->
                            when (pane) {
                                AboutDetailPane.CONTRIBUTORS -> ContributorsDetailContent()
                                AboutDetailPane.LICENSES -> OpenSourceLicensesContent()
                                AboutDetailPane.CHANGELOG -> ChangelogAndDiagnosticsContent()
                            }
                        }
                    }
                }
            }

            WindowWidthSizeClass.MEDIUM -> {
                // Medium: 折叠屏 / 平板 NavigationRail + 三段式标签页
                AboutMediumLayout(
                    modifier = Modifier.padding(innerPadding),
                    activePane = activePane,
                    onSelectPane = {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        activePane = it
                    }
                )
            }

            else -> {
                // Compact: 竖屏单栏 + ModalBottomSheet 抽屉
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HeroIdentityCard()
                    CompactContributorsSummaryCard(
                        onOpenAll = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            activeSheet = AboutSheetType.CONTRIBUTORS
                        }
                    )
                    SponsorshipSupportCard(
                        onOpenSponsors = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            activeSheet = AboutSheetType.SPONSORS
                        }
                    )
                    CompactInfoLinksCard(
                        onOpenLicenses = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            activeSheet = AboutSheetType.LICENSES
                        },
                        onOpenChangelog = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            activeSheet = AboutSheetType.CHANGELOG
                        }
                    )
                }
            }
        }

        // ModalBottomSheet 统一承载开源协议 / 赞助者 / 贡献者 / 更新日志抽屉
        if (activeSheet != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { activeSheet = null },
                sheetState = sheetState,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (activeSheet) {
                        AboutSheetType.LICENSES -> AboutLicensesSheetContent(onClose = { activeSheet = null })
                        AboutSheetType.SPONSORS -> AboutSponsorsSheetContent(onClose = { activeSheet = null })
                        AboutSheetType.CONTRIBUTORS -> AboutContributorsSheetContent(onClose = { activeSheet = null })
                        AboutSheetType.CHANGELOG -> ChangelogAndDiagnosticsContent()
                        null -> Unit
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}
```

---

## 2. 触觉反馈与动画卡片组件 (`AboutMotionComponents.kt`)

```kotlin
package com.example.zerostudio.ui.about

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

@Composable
fun MasterNavigationCard(
    activePane: AboutDetailPane,
    onSelectPane: (AboutDetailPane) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Group, contentDescription = null) },
                label = { Text("项目贡献者与赞助鸣谢") },
                selected = activePane == AboutDetailPane.CONTRIBUTORS,
                onClick = { onSelectPane(AboutDetailPane.CONTRIBUTORS) }
            )
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Info, contentDescription = null) },
                label = {
                    Column {
                        Text("开源组件与协议声明")
                        Text(
                            "Open Source & License — GNU GPLv3",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                selected = activePane == AboutDetailPane.LICENSES,
                onClick = { onSelectPane(AboutDetailPane.LICENSES) }
            )
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.History, contentDescription = null) },
                label = {
                    Column {
                        Text("更新日志与环境诊断")
                        Text(
                            "v20261117-01 · Compose BOM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                selected = activePane == AboutDetailPane.CHANGELOG,
                onClick = { onSelectPane(AboutDetailPane.CHANGELOG) }
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            ListItem(
                leadingContent = { Icon(Icons.Default.Terminal, contentDescription = null) },
                headlineContent = { Text("GitHub 开源仓库") },
                supportingContent = { Text("github.com/msmt2018/ZeroStudio") }
            )
            ListItem(
                leadingContent = { Icon(Icons.Default.Send, contentDescription = null) },
                headlineContent = { Text("官方社区与联系") },
                supportingContent = { Text("Telegram 频道 · 官网 · 邮箱") }
            )
        }
    }
}

@Composable
fun TactileContributorCard(
    name: String,
    role: String,
    subtitle: String = "",
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "contributorCardScale"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = CardDefaults.outlinedCardBorder(),
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true)
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Text(role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.Default.OpenInNew,
                contentDescription = "打开主页",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
```

---

## 3. 折叠屏 / 平板中等尺寸 (`AboutMediumLayout.kt`)

```kotlin
package com.example.zerostudio.ui.about

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

@Composable
fun AboutMediumLayout(
    modifier: Modifier = Modifier,
    activePane: AboutDetailPane,
    onSelectPane: (AboutDetailPane) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val tabs = listOf(
        AboutDetailPane.CONTRIBUTORS to "贡献与鸣谢",
        AboutDetailPane.LICENSES to "开源协议",
        AboutDetailPane.CHANGELOG to "更新日志与环境"
    )

    Row(modifier = modifier.fillMaxSize()) {
        NavigationRail(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            NavigationRailItem(
                selected = false,
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) },
                icon = { Icon(Icons.Default.Palette, contentDescription = null) },
                label = { Text("主题") }
            )
            NavigationRailItem(
                selected = false,
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) },
                icon = { Icon(Icons.Default.WebAsset, contentDescription = null) },
                label = { Text("界面") }
            )
            HorizontalDivider(modifier = Modifier.width(40.dp).padding(vertical = 8.dp))
            NavigationRailItem(
                selected = true,
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) },
                icon = { Icon(Icons.Default.Info, contentDescription = null) },
                label = { Text("关于") }
            )
        }

        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            HeroIdentityCard()

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, (pane, label) ->
                    SegmentedButton(
                        selected = activePane == pane,
                        onClick = { onSelectPane(pane) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size)
                    ) {
                        Text(label)
                    }
                }
            }

            when (activePane) {
                AboutDetailPane.CONTRIBUTORS -> ContributorsDetailContent()
                AboutDetailPane.LICENSES -> OpenSourceLicensesContent()
                AboutDetailPane.CHANGELOG -> ChangelogAndDiagnosticsContent()
            }
        }
    }
}
```

---

## 4. 三个竖屏 `ModalBottomSheet` 抽屉实现 (`AboutSheets.kt`)

```kotlin
package com.example.zerostudio.ui.about

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp

/**
 * 抽屉 1：开源组件与协议声明
 */
@Composable
fun AboutLicensesSheetContent(onClose: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    var showLibsOnly by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("开源组件与协议声明", style = MaterialTheme.typography.headlineSmall)
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "关闭抽屉")
        }
    }

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = !showLibsOnly,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                showLibsOnly = false
            },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
        ) { Text("开源许可与基线") }

        SegmentedButton(
            selected = showLibsOnly,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                showLibsOnly = true
            },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
        ) { Text("第三方组件 (18)") }
    }

    if (!showLibsOnly) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("GNU GPLv3 · 非商业开源补充条款", style = MaterialTheme.typography.titleMedium)
                Text(
                    "基于 AndroidIDE 历史提交基线（77ee1a3）演进，重构及新增模块归属 ZeroStudio 独立知识产权，严禁未经授权的商业分发。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    OpenSourceLicensesContent()
}

/**
 * 抽屉 2：赞助者鸣谢
 */
@Composable
fun AboutSponsorsSheetContent(onClose: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    var selectedChannel by remember { mutableStateOf("全部") }
    val channels = listOf("全部", "爱发电", "GitHub")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("赞助者鸣谢", style = MaterialTheme.typography.headlineSmall)
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "关闭抽屉")
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("纯自愿非商业赞赏 · 28 位赞助者", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("爱发电 Afdian")
                }
                FilledTonalButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }) {
                    Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("GitHub Sponsors")
                }
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        channels.forEach { channel ->
            FilterChip(
                selected = selectedChannel == channel,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    selectedChannel = channel
                },
                label = { Text(channel) }
            )
        }
    }
}

/**
 * 抽屉 3：项目贡献者
 */
@Composable
fun AboutContributorsSheetContent(onClose: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    var selectedRole by remember { mutableStateOf("全部") }
    val roles = listOf("全部", "核心开发", "UI/视觉", "多语言翻译")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("项目贡献者 (16)", style = MaterialTheme.typography.headlineSmall)
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "关闭抽屉")
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        roles.forEach { role ->
            FilterChip(
                selected = selectedRole == role,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    selectedRole = role
                },
                label = { Text(role) }
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TactileContributorCard(name = "msmt", role = "核心开发", subtitle = "428 commits · 项目发起人") {}
        TactileContributorCard(name = "tanu", role = "核心开发", subtitle = "196 commits · 构建桥接") {}
        TactileContributorCard(name = "buochan", role = "UI/视觉", subtitle = "114 commits · Material 3") {}
        TactileContributorCard(name = "mongkong", role = "多语言翻译", subtitle = "64 commits · 简繁/日/英") {}
    }
}

/**
 * 更新日志与构建环境诊断
 */
@Composable
fun ChangelogAndDiagnosticsContent() {
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("更新日志与环境诊断", style = MaterialTheme.typography.titleLarge)
            FilledTonalButton(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                clipboard.setText(AnnotatedString("ZeroStudio v20261117-01 | arm64-v8a | Android 15 (API 35) | Compose BOM 2026.10.00"))
            }) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制诊断信息")
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("v20261117-01 · 2026-11-17", style = MaterialTheme.typography.titleMedium)
                Text("• 新增 6 组莫奈取色三色主题与大屏分类视觉分隔线", style = MaterialTheme.typography.bodyMedium)
                Text("• 完善 Compact / Medium / Expanded 自适应布局与触觉反馈遥测", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
```
