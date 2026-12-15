# Jetpack Compose Material 3 自适应布局与触觉反馈源码 (Kotlin)

以下为对应本设计系统与三端断点（`Compact` / `Medium` / `Expanded`）的 **Jetpack Compose Material 3 Adaptive** 标准实现代码，包含：
1. **WindowSizeClass 自适应导航与双栏布局**（`NavigationRail` ↔ `PermanentNavigationDrawer`）
2. **Material 3 动态配色 + AMOLED 纯黑模式**（`dynamicDarkColorScheme` / `AmoledBlack`）
3. **真实 UX 视觉状态层（Ripple）与触觉反馈（`LocalHapticFeedback` + `HapticFeedbackType`）**

---

## 1. Gradle 依赖配置 (`build.gradle.kts`)

```kotlin
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material3.adaptive:adaptive")
    implementation("androidx.compose.material3.adaptive:adaptive-layout")
    implementation("androidx.compose.material3.adaptive:adaptive-navigation")
    implementation("androidx.compose.material:material-icons-extended")
}
```

---

## 2. 状态模型与主题配色 (`PersonalizationTheme.kt`)

```kotlin
package com.example.personalization.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

enum class ColorMode { SYSTEM, LIGHT, DARK }

enum class PresetTheme(val label: String, val seedColor: Color) {
    SAKURA("樱花粉", Color(0xFFF2B8C6)),
    BAY("海湾蓝", Color(0xFF4378A2)),
    MEADOW("原野绿", Color(0xFF627F55)),
    AUTUMN("秋黄", Color(0xFFE6A938)),
    CORAL("丹霞橙", Color(0xFFE86A42)),
    VIOLET("暮光紫", Color(0xFF7C4DFF)),
    TEAL("青瓷碧", Color(0xFF2A8C82)),
    CRIMSON("莓果红", Color(0xFFB83B5E)),
    INDIGO("靛青蓝", Color(0xFF3B4CCA)),
    ICE("冰川青", Color(0xFF56CFE1)),
    NEUTRAL("中性黑", Color(0xFF2B2B2B)),
    CLAUDE("Claude", Color(0xFF6750A4))
}

enum class MonetTheme(
    val label: String,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color
) {
    LILY("睡莲晨雾", Color(0xFF6E8FA3), Color(0xFFA8C3B8), Color(0xFFD7B4C4)),
    SUNRISE("日出印象", Color(0xFFD97B48), Color(0xFF6A8196), Color(0xFFE5B88B)),
    HAYSTACK("干草堆", Color(0xFFC88D55), Color(0xFF7C6A87), Color(0xFFE8C597)),
    GIVERNY("吉维尼", Color(0xFF5D8A66), Color(0xFFC97B93), Color(0xFFD6CFA8)),
    ROUEN("鲁昂教堂", Color(0xFF8C7AA8), Color(0xFFC4A484), Color(0xFF5B6B82)),
    VENICE("威尼斯", Color(0xFFB85A6C), Color(0xFF5C7FA3), Color(0xFFE3B26F))
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF4F378A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF6750A4),
    onPrimaryContainer = Color(0xFFE0D2FF),
    secondaryContainer = Color(0xFFE1D4FD),
    onSecondaryContainer = Color(0xFF1F1635),
    background = Color(0xFFFDF7FF),
    surface = Color(0xFFFDF7FF),
    surfaceContainerLow = Color(0xFFF8F2FA),
    surfaceContainer = Color(0xFFF2ECF4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1B20),
    onSurfaceVariant = Color(0xFF494551),
    outline = Color(0xFF7A7582),
    outlineVariant = Color(0xFFCBC4D2)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFCFBCFF),
    onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF6750A4),
    onPrimaryContainer = Color(0xFFE0D2FF),
    secondaryContainer = Color(0xFF4D4465),
    onSecondaryContainer = Color(0xFFE9DDFF),
    background = Color(0xFF141218),
    surface = Color(0xFF141218),
    surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F24),
    surfaceContainerHigh = Color(0xFF2B292F),
    onSurface = Color(0xFFE6E0E9),
    onSurfaceVariant = Color(0xFFCBC4D2),
    outline = Color(0xFF948E9C),
    outlineVariant = Color(0xFF494551)
)

@Composable
fun PersonalizationTheme(
    colorMode: ColorMode = ColorMode.SYSTEM,
    dynamicColor: Boolean = false,
    amoledDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val isDark = when (colorMode) {
        ColorMode.SYSTEM -> isSystemInDarkTheme()
        ColorMode.LIGHT -> false
        ColorMode.DARK -> true
    }

    val context = LocalContext.current
    var colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> DarkColors
        else -> LightColors
    }

    if (isDark && amoledDark) {
        colorScheme = colorScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
```

---

## 3. 自适应窗口断点与双栏布局 (`PersonalizationAdaptiveScreen.kt`)

```kotlin
package com.example.personalization.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowWidthSizeClass
import com.example.personalization.ui.theme.ColorMode
import com.example.personalization.ui.theme.PresetTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalizationAdaptiveScreen(
    selectedTheme: PresetTheme,
    onSelectTheme: (PresetTheme) -> Unit,
    dynamicColor: Boolean,
    onToggleDynamicColor: (Boolean) -> Unit,
    amoledDark: Boolean,
    onToggleAmoled: (Boolean) -> Unit,
    colorMode: ColorMode,
    onSelectColorMode: (ColorMode) -> Unit,
    onBack: () -> Unit
) {
    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val isExpanded = windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED
    val isMedium = windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.MEDIUM

    val haptic = LocalHapticFeedback.current
    var activeNav by remember { mutableStateOf("主题") }

    val navContent: @Composable () -> Unit = {
        val items = listOf(
            "主题" to Icons.Default.Palette,
            "界面" to Icons.Default.WebAsset,
            "插件" to Icons.Default.Extension,
            "高级" to Icons.Default.Settings,
            "终端" to Icons.Default.Terminal,
            "网络" to Icons.Default.Language,
            "存储" to Icons.Default.Dns,
            "关于" to Icons.Default.Info
        )
        if (isExpanded) {
            PermanentDrawerSheet(
                modifier = Modifier.width(240.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Spacer(Modifier.height(20.dp))
                items.forEach { (label, icon) ->
                    NavigationDrawerItem(
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) },
                        selected = activeNav == label,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeNav = label
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        } else {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.width(if (isMedium) 88.dp else 72.dp)
            ) {
                items.forEach { (label, icon) ->
                    NavigationRailItem(
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        selected = activeNav == label,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeNav = label
                        }
                    )
                }
            }
        }
    }

    val mainBody: @Composable (PaddingValues) -> Unit = { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!isExpanded) navContent()

            val scrollState = rememberScrollState()
            if (isExpanded) {
                // Expanded: 双栏自适应网格 (7:5)
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Box(modifier = Modifier.weight(7f)) {
                        ThemeSwatchCard(selectedTheme, onSelectTheme)
                    }
                    Column(
                        modifier = Modifier.weight(5f),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        SettingsSwitchCard(
                            title = "动态颜色",
                            subtitle = "是否基于壁纸动态生成 app 主题配色",
                            checked = dynamicColor,
                            onCheckedChange = onToggleDynamicColor
                        )
                        SettingsSwitchCard(
                            title = "AMOLED 暗色模式",
                            subtitle = "在暗色主题中使用纯黑背景，适合 AMOLED 屏幕",
                            checked = amoledDark,
                            onCheckedChange = onToggleAmoled
                        )
                        ColorModeSegmentedCard(colorMode, onSelectColorMode)
                    }
                }
            } else {
                // Compact / Medium: 单列自适应滚动
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeSwatchCard(selectedTheme, onSelectTheme)
                    SettingsSwitchCard(
                        title = "动态颜色",
                        subtitle = "是否基于壁纸动态生成 app 主题配色",
                        checked = dynamicColor,
                        onCheckedChange = onToggleDynamicColor
                    )
                    SettingsSwitchCard(
                        title = "AMOLED 暗色模式",
                        subtitle = "在暗色主题中使用纯黑背景，适合 AMOLED 屏幕",
                        checked = amoledDark,
                        onCheckedChange = onToggleAmoled
                    )
                    ColorModeSegmentedCard(colorMode, onSelectColorMode)
                }
            }
        }
    }

    if (isExpanded) {
        PermanentNavigationDrawer(drawerContent = navContent) {
            Scaffold(
                topBar = { PersonalizationTopBar(onBack) },
                content = mainBody
            )
        }
    } else {
        Scaffold(
            topBar = { PersonalizationTopBar(onBack) },
            content = mainBody
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PersonalizationTopBar(onBack: () -> Unit) {
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        },
        title = { Text("个性化") },
        actions = {
            IconButton(onClick = {}) {
                Icon(Icons.Default.Search, contentDescription = "搜索")
            }
            FilledTonalIconButton(onClick = {}) {
                Icon(Icons.Default.SwapHoriz, contentDescription = "切换布局")
            }
        }
    )
}
```

---

## 4. 触觉反馈与水波纹交互组件 (`TactileComponents.kt`)

```kotlin
package com.example.personalization.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.example.personalization.ui.theme.ColorMode
import com.example.personalization.ui.theme.PresetTheme

@Composable
fun ThemeSwatchCard(
    selectedTheme: PresetTheme,
    onSelectTheme: (PresetTheme) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("主题", style = MaterialTheme.typography.titleLarge)
            Text("预设主题", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // 4 列自适应色板网格
            PresetTheme.entries.chunked(4).forEach { rowThemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    rowThemes.forEach { preset ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val scale by animateFloatAsState(
                            targetValue = if (isPressed) 0.92f else 1f,
                            animationSpec = tween(durationMillis = 120),
                            label = "swatchScale"
                        )
                        val isSelected = preset == selectedTheme

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .scale(scale)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(bounded = true)
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSelectTheme(preset)
                                }
                                .padding(6.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(preset.seedColor)
                                    .then(
                                        if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                        else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    )
                            ) {
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "已选中",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Text(
                                preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入")
                }
                FilledTonalButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("新建")
                }
            }
        }
    }
}

@Composable
fun SettingsSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCheckedChange(!checked)
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(it)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorModeSegmentedCard(
    selectedMode: ColorMode,
    onSelectMode: (ColorMode) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val options = listOf(
        ColorMode.SYSTEM to "跟随系统",
        ColorMode.LIGHT to "浅色",
        ColorMode.DARK to "深色"
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("颜色模式", style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        selected = selectedMode == mode,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectMode(mode)
                        }
                    ) {
                        Text(label)
                    }
                }
            }
        }
    }
}
```
