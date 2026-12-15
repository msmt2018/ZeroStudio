# ZeroStudio 引导页 — 背景渐变、按钮高光与模糊颜色开发配置方案

> 本方案提供与四套引导页 HTML 原型 **1:1 像素级一致** 的背景弥散渐变、液体玻璃按钮渐变、实时背景模糊（Backdrop Blur）、内外高光描边以及 Android Gradle / Kotlin 集中配置代码，方便在 Android Studio 中直接落地与微调。

---

## 1. 背景渐变与弥散光球精确配色 (Ambient Orbs & Canvas)

HTML 原型采用 **底层纯色画布 + 2~3 枚大半径径向柔光球 (`blur-3xl`) + 传感器视差偏移** 构成沉浸式渐变背景。

### 1.1 画布底色与四页光球色值对照表

| 页面 | 模式 | 底层画布 (`surface`) | 光球 A（左上/右上主光晕） | 光球 B（右中/左下辅光晕） | 光球 C（底部点缀） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **01 欢迎** | Light | `#FDF7FF` | `#E1D4FD` @ `70%` (`320dp`) | `#56CFE1` @ `30%` (`320dp`) | `#F2B8C6` @ `35%` (`288dp`) |
| **01 欢迎** | Dark | `#141218` | `#6750A4` @ `35%` (`320dp`) | `#2A8C82` @ `20%` (`320dp`) | `#4D4465` @ `30%` (`288dp`) |
| **02 权限** | Light | `#FDF7FF` | `#E1D4FD` @ `65%` (`288dp`) | `#4378A2` @ `20%` (`320dp`) | — |
| **02 权限** | Dark | `#141218` | `#6750A4` @ `30%` (`288dp`) | `#2A8C82` @ `20%` (`320dp`) | — |
| **03 工具链** | Light | `#FDF7FF` | `#2A8C82` @ `25%` (`288dp`) | `#E1D4FD` @ `60%` (`320dp`) | — |
| **03 工具链** | Dark | `#141218` | `#2A8C82` @ `20%` (`288dp`) | `#6750A4` @ `30%` (`320dp`) | — |
| **04 终端** | Light | `#FDF7FF` | `#F2B8C6` @ `30%` (`288dp`) | `#E1D4FD` @ `60%` (`320dp`) | — |
| **04 终端** | Dark | `#141218` | `#6750A4` @ `30%` (`288dp`) | `#3B4CCA` @ `25%` (`320dp`) | — |

### 1.2 Android 端零性能损耗渐变光球实现（推荐）
在 Android 端，使用 `Brush.radialGradient` 直接绘制柔光球**比对大矩形做 `Modifier.blur(80.dp)` 更省 GPU 算力且兼容 Android 8.0–15 全版本**：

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

## 2. 液体玻璃按钮与卡片渐变色标 (Liquid Glass Gradients)

### 2.1 四类玻璃材质精确 ARGB 色标

| 材质类型 | Light Mode 渐变 (`135° / 145°`) | Dark Mode 渐变 (`135° / 145°`) | 边框高光 (`1dp ~ 1.5dp`) |
| :--- | :--- | :--- | :--- |
| **轻量胶囊** (`Pill`) | `0%`: `#9EFFFFFF` (`62%`)<br>`100%`: `#47FFFFFF` (`28%`) | `0%`: `#29CFBCFF` (`16%`)<br>`100%`: `#8C211F24` (`55%`) | Light: `#A6FFFFFF` (`65%`)<br>Dark: `#2EFFFFFF` (`18%`) |
| **内容卡片** (`Card`) | 纯透 `#BDFFFFFF` (`74%`) | 纯透 `#BD211F24` (`74%`) | Light: `#C7FFFFFF` (`78%`)<br>Dark: `#24FFFFFF` (`14%`) |
| **主玻璃按钮** (`CTA`) | `0%`: `#C2FFFFFF` (`76%`)<br>`52%`: `#4DFFFFFF` (`30%`)<br>`100%`: `#8FFFFFFF` (`56%`) | `0%`: `#38FFFFFF` (`22%`)<br>`52%`: `#0FFFFFFF` (`6%`)<br>`100%`: `#26FFFFFF` (`15%`) | Light: `#E0FFFFFF` (`88%`)<br>Dark: `#47FFFFFF` (`28%`) |
| **超椭圆进度按钮** (`Squircle`) | `0%`: `#E0FFFFFF` (`88%`)<br>`100%`: `#8FFFFFFF` (`56%`) | `0%`: `#D12D2A32` (`82%`)<br>`100%`: `#B818161C` (`72%`) | Light: `#6BEAB308` (`42%` 暖黄)<br>Dark: `#5CFACC15` (`36%` 暖黄) |
| **嵌入式凹槽** (`LiquidWell`) | `#8CE6E0E9` (`55%`) | `#A60F0D13` (`65%`) | Light: `#B8FFFFFF` (`72%`)<br>Dark: `#1FFFFFFF` (`12%`) |

### 2.2 精确 145° 三段式渐变 Brush 工厂函数

```kotlin
fun liquidCtaBrush(isDark: Boolean, size: Size): Brush {
    // 145deg 对角线方向向量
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
                0.00f to Color(0xC2FFFFFF),
                0.52f to Color(0x4DFFFFFF),
                1.00f to Color(0x8FFFFFFF)
            ),
            start = Offset.Zero,
            end = end
        )
    }
}
```

---

## 3. 真实背景模糊 (Backdrop Blur) 开发配置方案

Web CSS 中的 `backdrop-filter: blur(24px) saturate(210%)` 在 Android Jetpack Compose 中推荐使用 **`Haze`**（支持全版本实时背景模糊 + 噪点抗色带），并在 Android 12+ 自动走原生 `RenderEffect` 硬件加速。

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

### 3.2 `Haze` 实时模糊 + 高光统一封装

```kotlin
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

@Composable
fun rememberZeroHazeState(): HazeState = remember { HazeState() }

fun Modifier.zeroLiquidBlur(
    hazeState: HazeState,
    blurRadius: Dp = 22.dp,
    isDark: Boolean
): Modifier = this.hazeEffect(
    state = hazeState,
    style = HazeStyle(
        backgroundColor = if (isDark) Color(0xFF141218) else Color(0xFFFDF7FF),
        tint = HazeTint(
            color = if (isDark) Color(0x24FFFFFF) else Color(0x52FFFFFF)
        ),
        blurRadius = blurRadius,
        noiseFactor = 0.03f // 防止渐变模糊出现色带 (Banding)
    )
)
```

> **使用方式**：在根布局 `AmbientParallaxBackground` 上挂载 `Modifier.hazeSource(state = hazeState)`，在所有按钮、卡片、胶囊上挂载 `Modifier.zeroLiquidBlur(hazeState, blurRadius = 22.dp, isDark = isDark)`，即可获得与 HTML 完全一致的实时透光折射效果。

---

## 4. 集中视觉参数配置中心 (`OnboardingVisualConfig.kt`)

```kotlin
package com.zerostudio.onboarding.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object OnboardingVisualConfig {
    // 模糊半径配置（对应 CSS blur(16px / 18px / 24px)）
    val BlurCard = 16.dp
    val BlurPill = 18.dp
    val BlurCta = 24.dp
    val BlurSquircle = 20.dp

    // 流动高光动画配置
    const val SheenDurationMs = 4200
    const val SheenWidthFraction = 0.45f
    val SheenHighlightColor = Color(0x6BFFFFFF) // 42% 白高光

    // 超椭圆四段式黄色进度弧配置
    val ArcInset = 5.5.dp
    val ArcStrokeWidth = 3.2.dp
    val ArcGapHalf = 3.5.dp
    val ArcActiveColor = Color(0xFFEAB308)
    val ArcDoneColor = Color(0x57EAB308)
    val ArcIdleLightColor = Color(0x2E787880)
    val ArcIdleDarkColor = Color(0x29FFFFFF)

    // 触觉遥测震动开关与视差幅度
    const val MaxParallaxPx = 24f
    const val PermissionCascadeDelayMs = 90L
}
```
