# ZeroStudio 引导页 — 背景渐变、按钮高光与模糊颜色开发配置方案

> 本方案提供与 **ZeroStudio 5 页引导流程（`01 / 05` ~ `05 / 05`）** HTML 原型 **1:1 像素级一致** 的背景弥散渐变、液体玻璃四层级材质渐变、实时背景模糊（`Haze` Backdrop Blur）、顶部高光描边、5 段式超椭圆进度弧色标，以及 Android Jetpack Compose 集中配置代码，彻底消除普通实现中常见的“纯白背景、灰暗阴影脏边、不透明紫块、进度弧错位”问题。

---

## 1. 背景渐变与弥散光球精确配色 (Ambient Orbs & Canvas)

引导页底层**禁止使用纯白 `#FFFFFF` 或纯黑 `#000000`**：
* **Light Mode 底色**：`#FDF7FF`（微紫暖白画布）
* **Dark Mode 底色**：`#141218`（深曜石紫灰画布，防止 OLED 文字晕光）
* 在底色之上叠加 **2~3 枚大半径径向柔光球**，并绑定重力/陀螺仪视差偏移（`±24px`）。

### 1.1 五页画布底色与光球精确参数表

| 页面 | 模式 | 底层画布 (`surface`) | 光球 A（主光晕：位置 / 半径 / 色值） | 光球 B（辅光晕：位置 / 半径 / 色值） | 光球 C（点缀：位置 / 半径 / 色值） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **01 欢迎** | Light | `#FDF7FF` | 左上 `(-16dp, -24dp)` · `320dp` · `#E1D4FD` @ `70%` | 右中 `(right+24dp, 33%H)` · `320dp` · `#56CFE1` @ `30%` | 底部 `(25%W, bottom+24dp)` · `288dp` · `#F2B8C6` @ `35%` |
| **01 欢迎** | Dark | `#141218` | 左上 `(-16dp, -24dp)` · `320dp` · `#6750A4` @ `35%` | 右中 `(right+24dp, 33%H)` · `320dp` · `#2A8C82` @ `20%` | 底部 `(25%W, bottom+24dp)` · `288dp` · `#4D4465` @ `30%` |
| **02 权限** | Light | `#FDF7FF` | 右上 `(right, -20dp)` · `288dp` · `#E1D4FD` @ `65%` | 左下 `(-20dp, bottom-12dp)` · `320dp` · `#4378A2` @ `20%` | — |
| **02 权限** | Dark | `#141218` | 右上 `(right, -20dp)` · `288dp` · `#6750A4` @ `30%` | 左下 `(-20dp, bottom-12dp)` · `320dp` · `#2A8C82` @ `20%` | — |
| **03 容器与 Rootfs** | Light | `#FDF7FF` | 右上 `(-12dp, -24dp)` · `288dp` · `#4378A2` @ `25%` | 左下 `(-20dp, bottom-12dp)` · `320dp` · `#E1D4FD` @ `60%` | — |
| **03 容器与 Rootfs** | Dark | `#141218` | 右上 `(-12dp, -24dp)` · `288dp` · `#6750A4` @ `30%` | 左下 `(-20dp, bottom-12dp)` · `320dp` · `#2A8C82` @ `20%` | — |
| **04 SDK 与工具链** | Light | `#FDF7FF` | 左上 `(-12dp, -24dp)` · `288dp` · `#2A8C82` @ `25%` | 右下 `(right+20dp, bottom-16dp)` · `320dp` · `#E1D4FD` @ `60%` | — |
| **04 SDK 与工具链** | Dark | `#141218` | 左上 `(-12dp, -24dp)` · `288dp` · `#2A8C82` @ `20%` | 右下 `(right+20dp, bottom-16dp)` · `320dp` · `#6750A4` @ `30%` | — |
| **05 安装与初始化** | Light | `#FDF7FF` | 右上 `(0dp, -24dp)` · `288dp` · `#F2B8C6` @ `30%` | 左下 `(-20dp, bottom-10dp)` · `320dp` · `#E1D4FD` @ `60%` | — |
| **05 安装与初始化** | Dark | `#141218` | 右上 `(0dp, -24dp)` · `288dp` · `#6750A4` @ `30%` | 左下 `(-20dp, bottom-10dp)` · `320dp` · `#3B4CCA` @ `25%` | — |

### 1.2 Android 端零 GPU 损耗径向光球绘制（强制使用）
> **严禁**对全屏大矩形调用 `Modifier.blur(80.dp)`（会导致低端机掉帧且边缘裁切）；必须使用 `Canvas` + `Brush.radialGradient` 多段色标直接绘制：

```kotlin
fun DrawScope.drawAmbientOrb(
    center: Offset,
    radius: Float,
    color: Color
) {
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to color,
                0.45f to color.copy(alpha = color.alpha * 0.55f),
                0.78f to color.copy(alpha = color.alpha * 0.15f),
                1.00f to Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}
```

---

## 2. 液体玻璃材质与高光渐变色标 (Liquid Glass Gradients)

### 2.1 为什么截图中卡片边缘发灰发脏？
在 Android Jetpack Compose 中，如果对半透明玻璃卡片直接叠加 `Modifier.shadow(elevation = 6.dp)`，Android 底层 `RenderNode` 会在半透明卡片底部绘制一层**不透明的灰色投影矩形**，透过半透明玻璃直接透出，导致卡片看起来像“脏兮兮的灰盒子”。

**正确做法**：
1. **禁用 `Modifier.shadow()`** 于半透明卡片；
2. 改用 **`Haze` 实时背景模糊** + **极微弱的彩色弥散外发光（`drawBehind` 紫调 `0x144F378A`）** + **顶部亮白 `1dp` 折光高光边 (`Brush.verticalGradient`)**。

### 2.2 五类玻璃材质精确 ARGB 色标

| 材质类型 | Light Mode 填充渐变 | Dark Mode 填充渐变 | 高光边框 (`Brush.verticalGradient`) |
| :--- | :--- | :--- | :--- |
| **轻量胶囊** (`Pill`) | `135°`: `#9EFFFFFF` (`62%`) → `#47FFFFFF` (`28%`) | `135°`: `#29CFBCFF` (`16%`) → `#8C211F24` (`55%`) | Light: `#CCFFFFFF` → `#66FFFFFF`<br>Dark: `#3DFFFFFF` → `#14FFFFFF` |
| **内容卡片** (`Card`) | 纯透 `#BDFFFFFF` (`74%`) | 纯透 `#BD211F24` (`74%`) | Light: `#E6FFFFFF` → `#80FFFFFF`<br>Dark: `#2EFFFFFF` → `#0FFFFFFF` |
| **主玻璃按钮** (`CTA`) | `145°`: `#D1FFFFFF` (`82%`) → `#6BFFFFFF` (`42%`) → `#A8FFFFFF` (`66%`) | `145°`: `#38FFFFFF` (`22%`) → `#0FFFFFFF` (`6%`) → `#26FFFFFF` (`15%`) | Light: `#EBFFFFFF` → `#99FFFFFF`<br>Dark: `#4DFFFFFF` → `#1FFFFFFF` |
| **超椭圆进度按钮** (`Squircle`) | `145°`: `#E0FFFFFF` (`88%`) → `#8FFFFFFF` (`56%`) | `145°`: `#D12D2A32` (`82%`) → `#B818161C` (`72%`) | Light: `#6BEAB308` (`42%` 暖黄)<br>Dark: `#5CFACC15` (`36%` 暖黄) |
| **嵌入式凹槽** (`LiquidWell`) | `#8CE6E0E9` (`55%`) | `#A60F0D13` (`65%`) | Light: `#B8FFFFFF` (`72%`)<br>Dark: `#1FFFFFFF` (`12%`) |

### 2.3 精确 `145°` 三段式渐变 Brush 工厂函数

```kotlin
fun liquidCtaBrush(isDark: Boolean, size: Size): Brush {
    val end = Offset(size.width * 0.82f, size.height * 0.57f)
    return if (isDark) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color(0x38FFFFFF),
                0.52f to Color(0x0FFFFFFF),
                1.00f to Color(0x26FFFFFF)
            ),
            start = Offset.Zero,
            end = end
        )
    } else {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color(0xD1FFFFFF),
                0.52f to Color(0x6BFFFFFF),
                1.00f to Color(0xA8FFFFFF)
            ),
            start = Offset.Zero,
            end = end
        )
    }
}
```

---

## 3. 真实背景模糊 (`Haze` Backdrop Blur) 开发配置方案

Web CSS 中的 `backdrop-filter: blur(18px~24px) saturate(185%~210%)` 在 Android Jetpack Compose 中必须使用 **`Haze`** 库实现实时背景模糊，并在根背景容器挂载 `hazeSource`，在所有玻璃卡片/胶囊/按钮上挂载 `hazeEffect`。

### 3.1 Gradle 依赖配置 (`libs.versions.toml` & `build.gradle.kts`)

```toml
# gradle/libs.versions.toml
[versions]
haze = "1.5.2"

[libraries]
haze = { module = "dev.chrisbanes.haze:haze", version.ref = "haze" }
haze-materials = { module = "dev.chrisbanes.haze:haze-materials", version.ref = "haze" }
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(libs.haze)
    implementation(libs.haze.materials)
}
```

### 3.2 `Haze` 实时模糊 + 抗色带封装

```kotlin
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

val LocalOnboardingHazeState = staticCompositionLocalOf<HazeState?> { null }

fun Modifier.zeroLiquidBlur(
    hazeState: HazeState?,
    blurRadius: Dp = 18.dp,
    isDark: Boolean
): Modifier = if (hazeState != null) {
    this.hazeEffect(
        state = hazeState,
        style = HazeStyle(
            backgroundColor = if (isDark) Color(0xFF141218) else Color(0xFFFDF7FF),
            tint = HazeTint(
                color = if (isDark) Color(0x22FFFFFF) else Color(0x4DFFFFFF)
            ),
            blurRadius = blurRadius,
            noiseFactor = 0.03f // 防止渐变模糊出现色带 (Banding)
        )
    )
} else {
    this
}
```

---

## 4. 集中视觉参数配置中心 (`OnboardingVisualConfig.kt`)

```kotlin
package com.zerostudio.onboarding.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object OnboardingVisualConfig {
    // 引导页总页数（必须为 5，对应 01/05 ~ 05/05）
    const val TotalPages = 5

    // 模糊半径配置（对应 CSS blur(16px / 18px / 24px)）
    val BlurCard = 16.dp
    val BlurPill = 18.dp
    val BlurCta = 24.dp
    val BlurSquircle = 20.dp

    // 流动高光动画配置
    const val SheenDurationMs = 4200
    const val SheenWidthFraction = 0.45f
    val SheenHighlightColor = Color(0x6BFFFFFF) // 42% 白高光

    // 超椭圆五段式黄色进度弧配置
    val ArcInset = 5.5.dp
    val ArcStrokeWidth = 3.2.dp
    const val ArcGapFraction = 0.032f // 每段留出 3.2% 对称断点间隙
    val ArcActiveColor = Color(0xFFEAB308)
    val ArcDoneColor = Color(0x57EAB308)
    val ArcIdleLightColor = Color(0x2E787880)
    val ArcIdleDarkColor = Color(0x29FFFFFF)

    // 变形圆形按钮语义进度色
    val ProgressInstallingYellow = Color(0xFFEAB308)
    val ProgressSuccessGreen = Color(0xFF22C55E)
    val ProgressInterruptedAmber = Color(0xFFF59E0B)
    val ProgressFailedRed = Color(0xFFEF4444)

    // 触觉遥测与动效参数
    const val MaxParallaxPx = 24f
    const val PermissionCascadeDelayMs = 90L
    const val PressScaleRatio = 0.96f
}
```
