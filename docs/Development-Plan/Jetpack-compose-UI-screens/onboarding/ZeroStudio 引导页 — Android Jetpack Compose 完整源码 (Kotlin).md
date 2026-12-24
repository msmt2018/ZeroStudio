# ZeroStudio 引导页 — Android Jetpack Compose 完整源码 (Kotlin)

> 本文件提供 **ZeroStudio 引导流程（5 页 Compact UI/UX：`欢迎 > 权限申请 > Rootfs 选择 > 工具链 (含 SDKMAN!) > 安装初始化 > MainActivity`）** 的完整 Kotlin / Jetpack Compose 实现源码，严格对应 `docs/ONBOARDING_DESIGN_SPEC.md` 中的 Token、液体玻璃材质、陀螺仪/触控视差、触觉遥测、瀑布流权限申请、Rootfs 容器与发行版选择、工具链手风琴下拉、SDKMAN 120 版本库、PTY 终端小窗口重放，以及**内嵌外围进度弧的超椭圆按钮 (`SquircleProgressButton`)**。

---

## 1. 主题与语义 Token (`OnboardingTheme.kt`)

```kotlin
package com.zerostudio.onboarding.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LightPrimary = Color(0xFF4F378A)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFF6750A4)
val LightOnPrimaryContainer = Color(0xFFE0D2FF)
val LightSecondaryContainer = Color(0xFFE1D4FD)
val LightOnSecondaryContainer = Color(0xFF1F1635)
val LightSurface = Color(0xFFFDF7FF)
val LightOnSurface = Color(0xFF1D1B20)
val LightOnSurfaceVariant = Color(0xFF494551)
val LightSurfaceContainerLow = Color(0xFFF8F2FA)
val LightSurfaceContainerHigh = Color(0xFFECE6EE)
val LightSurfaceContainerHighest = Color(0xFFE6E0E9)
val LightOutlineVariant = Color(0xFFCBC4D2)

val DarkPrimary = Color(0xFFCFBCFF)
val DarkOnPrimary = Color(0xFF381E72)
val DarkPrimaryContainer = Color(0xFF6750A4)
val DarkOnPrimaryContainer = Color(0xFFE0D2FF)
val DarkSecondaryContainer = Color(0xFF4D4465)
val DarkOnSecondaryContainer = Color(0xFFE9DDFF)
val DarkSurface = Color(0xFF141218)
val DarkOnSurface = Color(0xFFE6E0E9)
val DarkOnSurfaceVariant = Color(0xFFCBC4D2)
val DarkSurfaceContainerLowest = Color(0xFF0F0D13)
val DarkSurfaceContainerHigh = Color(0xFF2B292F)
val DarkSurfaceContainerHighest = Color(0xFF36343A)
val DarkOutlineVariant = Color(0xFF494551)

// Ambient Swatches & Progress Arcs
val SwatchSakura = Color(0xFFF2B8C6)
val SwatchIce = Color(0xFF56CFE1)
val SwatchTeal = Color(0xFF2A8C82)
val SwatchBay = Color(0xFF4378A2)
val SwatchIndigo = Color(0xFF3B4CCA)
val ProgressYellowActive = Color(0xFFEAB308)
val ProgressYellowDone = Color(0x57EAB308) // rgba(234, 179, 8, 0.34)

@Immutable
data class OnboardingExtendedColors(
    val isDark: Boolean,
    val progressArcActive: Color,
    val progressArcDone: Color,
    val progressArcIdle: Color,
    val terminalSurface: Color,
    val terminalOnSurface: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val wellBackground: Color
)

val LocalOnboardingColors = staticCompositionLocalOf {
    OnboardingExtendedColors(
        isDark = false,
        progressArcActive = ProgressYellowActive,
        progressArcDone = ProgressYellowDone,
        progressArcIdle = Color(0x2E787880),
        terminalSurface = DarkSurfaceContainerLowest,
        terminalOnSurface = DarkOnSurface,
        glassBorder = Color(0xCCFFFFFF),
        glassHighlight = Color(0xF2FFFFFF),
        wellBackground = Color(0x8CE6E0E9)
    )
}

private val LightColors = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    background = LightSurface,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outlineVariant = LightOutlineVariant
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    background = DarkSurface,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outlineVariant = DarkOutlineVariant
)

val ZeroStudioTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 32.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)

val ZeroStudioShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ZeroStudioOnboardingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val extended = if (darkTheme) {
        OnboardingExtendedColors(
            isDark = true,
            progressArcActive = ProgressYellowActive,
            progressArcDone = ProgressYellowDone,
            progressArcIdle = Color(0x29FFFFFF),
            terminalSurface = DarkSurfaceContainerLowest,
            terminalOnSurface = DarkOnSurface,
            glassBorder = Color(0x38FFFFFF),
            glassHighlight = Color(0x40FFFFFF),
            wellBackground = Color(0xA60F0D13)
        )
    } else {
        OnboardingExtendedColors(
            isDark = false,
            progressArcActive = ProgressYellowActive,
            progressArcDone = ProgressYellowDone,
            progressArcIdle = Color(0x2E787880),
            terminalSurface = DarkSurfaceContainerLowest,
            terminalOnSurface = DarkOnSurface,
            glassBorder = Color(0xCCFFFFFF),
            glassHighlight = Color(0xF2FFFFFF),
            wellBackground = Color(0x8CE6E0E9)
        )
    }

    CompositionLocalProvider(LocalOnboardingColors provides extended) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = ZeroStudioTypography,
            shapes = ZeroStudioShapes,
            content = content
        )
    }
}
```

---

## 2. 液体玻璃材质、视差引擎与触觉遥测 (`LiquidGlassEffects.kt`)

```kotlin
package com.zerostudio.onboarding.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.zerostudio.onboarding.ui.theme.*
import kotlin.math.roundToInt

enum class HapticEventType(val label: String) {
    TextHandleMove("TextHandleMove"),
    SegmentTick("SegmentTick"),
    ToggleOn("ToggleOn"),
    ToggleOff("ToggleOff")
}

fun performZeroHaptic(view: View, type: HapticEventType, onTelemetry: (String) -> Unit) {
    onTelemetry(type.label)
    val constant = when (type) {
        HapticEventType.TextHandleMove ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) HapticFeedbackConstants.TEXT_HANDLE_MOVE
            else HapticFeedbackConstants.CLOCK_TICK
        HapticEventType.SegmentTick ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) HapticFeedbackConstants.SEGMENT_TICK
            else HapticFeedbackConstants.CLOCK_TICK
        HapticEventType.ToggleOn ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) HapticFeedbackConstants.TOGGLE_ON
            else HapticFeedbackConstants.CONFIRM
        HapticEventType.ToggleOff ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) HapticFeedbackConstants.TOGGLE_OFF
            else HapticFeedbackConstants.CONTEXT_CLICK
    }
    view.performHapticFeedback(constant)
}

enum class LiquidGlassLevel { Pill, Card, Cta }

fun Modifier.liquidGlassSurface(
    level: LiquidGlassLevel,
    shape: Shape,
    enableSheen: Boolean = level != LiquidGlassLevel.Card
): Modifier = composed {
    val ext = LocalOnboardingColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "liquid_flow")
    val sheenProgress by infiniteTransition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sheen_x"
    )

    val gradientColors = when (level) {
        LiquidGlassLevel.Pill -> if (ext.isDark) {
            listOf(Color(0x29CFBCFF), Color(0x8C211F24))
        } else {
            listOf(Color(0x9EFFFFFF), Color(0x47FFFFFF))
        }
        LiquidGlassLevel.Card -> if (ext.isDark) {
            listOf(Color(0xBD211F24), Color(0xBD211F24))
        } else {
            listOf(Color(0xBDFFFFFF), Color(0xBDFFFFFF))
        }
        LiquidGlassLevel.Cta -> if (ext.isDark) {
            listOf(Color(0x38FFFFFF), Color(0x0FFFFFFF), Color(0x26FFFFFF))
        } else {
            listOf(Color(0xD1FFFFFF), Color(0x6BFFFFFF), Color(0xA8FFFFFF))
        }
    }

    val specularBorderBrush = if (ext.isDark) {
        Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x14FFFFFF)))
    } else {
        Brush.verticalGradient(listOf(Color(0xEBFFFFFF), Color(0x80FFFFFF)))
    }

    // 注意：严禁使用 Modifier.shadow()，否则半透明玻璃底层会出现灰暗脏边
    this
        .clip(shape)
        .background(Brush.linearGradient(gradientColors))
        .border(width = 1.dp, brush = specularBorderBrush, shape = shape)
        .drawWithContent {
            drawContent()
            if (enableSheen) {
                val bandWidth = size.width * 0.45f
                val startX = sheenProgress * size.width
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, Color(0x6BFFFFFF), Color.Transparent),
                        startX = startX,
                        endX = startX + bandWidth
                    )
                )
            }
        }
}

fun Modifier.liquidWell(shape: Shape = RoundedCornerShape(999.dp)): Modifier = composed {
    val ext = LocalOnboardingColors.current
    this
        .clip(shape)
        .background(ext.wellBackground)
        .border(1.dp, ext.glassBorder, shape)
}

@Composable
fun rememberAmbientParallaxOffset(maxPx: Float = 24f): State<Offset> {
    val context = LocalContext.current
    val targetOffset = remember { mutableStateOf(Offset.Zero) }
    val animatedX by animateFloatAsState(targetOffset.value.x, spring(stiffness = Spring.StiffnessLow), label = "px")
    val animatedY by animateFloatAsState(targetOffset.value.y, spring(stiffness = Spring.StiffnessLow), label = "py")

    DisposableEffect(context) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val gravity = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val nx = (event.values[0] / 9.81f).coerceIn(-1f, 1f)
                val ny = (event.values[1] / 9.81f).coerceIn(-1f, 1f)
                targetOffset.value = Offset(-nx * maxPx, ny * maxPx)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (gravity != null) {
            manager.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { manager?.unregisterListener(listener) }
    }

    return remember { derivedStateOf { Offset(animatedX, animatedY) } }
}

@Composable
fun AmbientParallaxBackground(
    pageIndex: Int,
    parallax: Offset
) {
    val ext = LocalOnboardingColors.current
    val infinite = rememberInfiniteTransition(label = "orb_drift")
    val driftA by infinite.animateFloat(
        initialValue = -16f, targetValue = 16f,
        animationSpec = infiniteRepeatable(tween(11000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "driftA"
    )
    val driftB by infinite.animateFloat(
        initialValue = 18f, targetValue = -18f,
        animationSpec = infiniteRepeatable(tween(14000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "driftB"
    )

    val orbAColor = when (pageIndex) {
        0 -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.35f) else LightSecondaryContainer.copy(alpha = 0.70f)
        1 -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.30f) else LightSecondaryContainer.copy(alpha = 0.65f)
        2 -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.30f) else SwatchBay.copy(alpha = 0.25f)
        3 -> SwatchTeal.copy(alpha = if (ext.isDark) 0.20f else 0.25f)
        else -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.30f) else SwatchSakura.copy(alpha = 0.30f)
    }

    val orbBColor = when (pageIndex) {
        0 -> if (ext.isDark) SwatchTeal.copy(alpha = 0.20f) else SwatchIce.copy(alpha = 0.30f)
        1 -> if (ext.isDark) SwatchTeal.copy(alpha = 0.20f) else SwatchBay.copy(alpha = 0.20f)
        2 -> if (ext.isDark) SwatchTeal.copy(alpha = 0.20f) else LightSecondaryContainer.copy(alpha = 0.60f)
        3 -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.30f) else LightSecondaryContainer.copy(alpha = 0.60f)
        else -> if (ext.isDark) SwatchIndigo.copy(alpha = 0.25f) else LightSecondaryContainer.copy(alpha = 0.60f)
    }

    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        val rA = 180.dp.toPx()
        val cA = Offset(
            x = size.width * 0.22f + parallax.x * 0.6f + driftA,
            y = size.height * 0.14f + parallax.y * 0.6f - driftA
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to orbAColor,
                    0.45f to orbAColor.copy(alpha = orbAColor.alpha * 0.55f),
                    0.78f to orbAColor.copy(alpha = orbAColor.alpha * 0.15f),
                    1.00f to Color.Transparent
                ),
                center = cA,
                radius = rA
            ),
            radius = rA,
            center = cA
        )

        val rB = 200.dp.toPx()
        val cB = Offset(
            x = size.width * 0.78f - parallax.x * 0.5f + driftB,
            y = size.height * 0.78f - parallax.y * 0.5f - driftB
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to orbBColor,
                    0.45f to orbBColor.copy(alpha = orbBColor.alpha * 0.55f),
                    0.78f to orbBColor.copy(alpha = orbBColor.alpha * 0.15f),
                    1.00f to Color.Transparent
                ),
                center = cB,
                radius = rB
            ),
            radius = rB,
            center = cB
        )
    }
}
```

---

## 3. 核心自定义组件：四段式黄色进度弧超椭圆按钮 (`SquircleProgressButton.kt`)

```kotlin
package com.zerostudio.onboarding.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.onboarding.ui.theme.LocalOnboardingColors
import com.zerostudio.onboarding.ui.theme.ProgressYellowActive

/**
 * 内嵌外围五段式黄色进度弧线的自定义超椭圆按钮（对应 01/05 ~ 05/05）
 *
 * @param currentStep 当前引导页索引 (0..4)
 * @param totalSteps 总页数 (默认 5)
 * @param width 按钮宽度（返回按钮 56.dp，前进按钮 176.dp，欢迎页居中按钮 224.dp）
 * @param height 按钮高度（统一 56.dp）
 * @param text 可选按钮文案（为 null 时渲染纯图标方圆按钮）
 * @param icon 内部图标（返回 chevron_left，前进 arrow_forward）
 * @param hapticType 点击触发的触觉遥测类型
 */
@Composable
fun SquircleProgressButton(
    currentStep: Int,
    totalSteps: Int = 5,
    width: Dp = 56.dp,
    height: Dp = 56.dp,
    cornerRadius: Dp = if (width == height) 18.dp else 20.dp,
    text: String? = null,
    icon: ImageVector,
    contentDescriptionText: String,
    hapticType: HapticEventType = HapticEventType.ToggleOn,
    onTelemetry: (String) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val ext = LocalOnboardingColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "squircle_scale"
    )

    // 5 段状态色平滑过渡：已完成淡黄 / 当前页高亮黄 / 未到达灰轨
    val segmentColors = List(totalSteps) { index ->
        val target = when {
            index == currentStep -> ext.progressArcActive
            index < currentStep -> ext.progressArcDone
            else -> ext.progressArcIdle
        }
        animateColorAsState(targetValue = target, label = "seg_color_$index").value
    }

    val shape = RoundedCornerShape(cornerRadius)
    val outerRimColor = ProgressYellowActive.copy(alpha = if (ext.isDark) 0.36f else 0.42f)
    val bgBrush = if (ext.isDark) {
        Brush.linearGradient(listOf(Color(0xD12D2A32), Color(0xB818161C)))
    } else {
        Brush.linearGradient(listOf(Color(0xE0FFFFFF), Color(0x8FFFFFFF)))
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .width(width)
            .height(height)
            .clip(shape)
            .background(bgBrush)
            .border(1.5.dp, outerRimColor, shape)
            .semantics { contentDescription = contentDescriptionText }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = {
                    performZeroHaptic(view, hapticType, onTelemetry)
                    onClick()
                }
            )
            .drawWithContent {
                drawContent()
                // 使用 PathMeasure 从顶部正中顺时针均分 totalSteps (5) 段，保证 56dp 与 176dp/224dp 按钮转角完全对齐
                val insetPx = 5.5.dp.toPx()
                val strokePx = 3.2.dp.toPx()
                val left = insetPx
                val top = insetPx
                val right = size.width - insetPx
                val bottom = size.height - insetPx
                val midX = size.width / 2f
                val r = (cornerRadius.toPx() - insetPx).coerceAtLeast(6f)
                val arcSize = Size(r * 2f, r * 2f)

                val fullLoop = Path().apply {
                    moveTo(midX, top)
                    lineTo(right - r, top)
                    arcTo(Rect(Offset(right - r * 2f, top), arcSize), -90f, 90f, false)
                    lineTo(right, bottom - r)
                    arcTo(Rect(Offset(right - r * 2f, bottom - r * 2f), arcSize), 0f, 90f, false)
                    lineTo(left + r, bottom)
                    arcTo(Rect(Offset(left, bottom - r * 2f), arcSize), 90f, 90f, false)
                    lineTo(left, top + r)
                    arcTo(Rect(Offset(left, top), arcSize), 180f, 90f, false)
                    lineTo(midX, top)
                    close()
                }

                val measure = PathMeasure()
                measure.setPath(fullLoop, forceClosed = true)
                val totalLen = measure.length
                val segLen = totalLen / totalSteps.toFloat()
                val gapHalf = (totalLen * 0.016f).coerceIn(3.dp.toPx(), 6.dp.toPx())
                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val segPath = Path()

                for (idx in 0 until totalSteps) {
                    val startD = idx * segLen + gapHalf
                    val endD = (idx + 1) * segLen - gapHalf
                    if (endD > startD) {
                        segPath.reset()
                        measure.getSegment(startD, endD, segPath, startWithMoveTo = true)
                        drawPath(path = segPath, color = segmentColors[idx], style = stroke)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (text == null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
```

---

## 4. 状态管理与业务逻辑 (`OnboardingViewModel.kt`)

```kotlin
package com.zerostudio.onboarding.ui.state

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class PermissionItem(
    val id: String,
    val title: String,
    val description: String,
    val isGranted: Boolean
)

enum class ToolchainCategory { SDK, BUILD_TOOLS, NDK, CMAKE, SDKMAN }

enum class RootfsBackend(
    val id: String,
    val label: String,
    val summary: String,
    val description: String,
    val notRecommended: Boolean = false
) {
    PROOT("proot", "PRoot", "PRoot · 免 Root", "免 Root 通用挂载，兼容性最佳", false),
    PROROOT("proroot", "ProRoot", "ProRoot · 增强挂载", "增强信号转发与文件锁支持", false),
    CHROOT("chroot", "Chroot", "Chroot · 需 Root", "原生内核性能，需 Root 权限", false),
    ANDROID_SHELL("android-shell", "Android Shell", "Android Shell · 受限", "无完整 Linux 包管理器支持", true)
}

@Immutable
data class RootfsVersionOption(
    val version: String,
    val meta: String
)

enum class RootfsDistro(
    val id: String,
    val label: String,
    val badge: String,
    val versions: List<RootfsVersionOption>
) {
    UBUNTU(
        id = "ubuntu",
        label = "Ubuntu",
        badge = "推荐",
        versions = listOf(
            RootfsVersionOption("24.04 LTS (Noble)", "arm64 · 142 MB · 推荐"),
            RootfsVersionOption("22.04 LTS (Jammy)", "arm64 · 136 MB"),
            RootfsVersionOption("20.04 LTS (Focal)", "arm64 · 128 MB")
        )
    ),
    DEBIAN(
        id = "debian",
        label = "Debian",
        badge = "稳定",
        versions = listOf(
            RootfsVersionOption("12 (Bookworm)", "arm64 · 118 MB · 稳定"),
            RootfsVersionOption("11 (Bullseye)", "arm64 · 112 MB"),
            RootfsVersionOption("Testing (Trixie)", "arm64 · 124 MB")
        )
    )
}

enum class InstallFsmState(val badgeText: String) {
    IDLE("FSM: IDLE"),
    ROOTFS("FSM: ROOTFS"),
    APT_PKG("FSM: APT_PKG"),
    SDK_JDK("FSM: SDK_JDK"),
    PAUSED("FSM: PAUSED"),
    ERROR("FSM: ERROR"),
    READY("FSM: READY")
}

enum class DualButtonPhase {
    IDLE,
    INSTALLING,
    INTERRUPTED,
    FAILED,
    SUCCESS,
    READY
}

@Immutable
data class OnboardingUiState(
    val currentPage: Int = 0,
    val isDarkTheme: Boolean = false,
    val hapticLabel: String = "Haptic Ready",
    val activeCapabilityCaption: String = "轻触上方胶囊体验触觉反馈与环境说明",
    // Page 2: Permissions
    val permissions: List<PermissionItem> = listOf(
        PermissionItem("notify", "通知权限", "展示 Gradle 构建与终端后台任务进度", true),
        PermissionItem("storage", "存储", "读写项目源码、依赖缓存与构建产物", false),
        PermissionItem("allfiles", "所有文件访问权限", "支持外部工作区导入与 Git 仓库管理", false),
        PermissionItem("install", "安装软件包", "编译完成后直接部署并调试目标 APK", false)
    ),
    // Page 3: Container Backend & Rootfs (Ubuntu / Debian only)
    val rootfsBackend: RootfsBackend = RootfsBackend.PROOT,
    val rootfsDistro: RootfsDistro = RootfsDistro.UBUNTU,
    val rootfsVersion: String = "24.04 LTS (Noble)",
    // Page 4: Toolchain + SDKMAN!
    val sdkVersion: String = "API 35",
    val buildToolsVersion: String = "35.0.0",
    val ndkVersion: String = "r27c",
    val cmakeVersion: String = "3.30.5",
    val expandedDropdown: ToolchainCategory? = ToolchainCategory.NDK,
    val fixNdkCmake: Boolean = false,
    val sdkmanJdkVersion: String = "21.0.13.1+2-zulu",
    val sdkmanSearchQuery: String = "",
    val isSdkmanExpanded: Boolean = false,
    val showSdkmanInfoTooltip: Boolean = false,
    val useSudoForApt: Boolean = false,
    // Page 5: Terminal Init, FSM, Telemetry & Dual-State Morphing Button
    val fsmState: InstallFsmState = InstallFsmState.IDLE,
    val buttonPhase: DualButtonPhase = DualButtonPhase.IDLE,
    val initProgress: Float = 0.0f,
    val initStatusText: String = "等待开始部署",
    val tooltipText: String? = null,
    val networkType: String = "Wi-Fi 6",
    val abiArch: String = "arm64-v8a",
    val downloadSpeed: String = "0.0 MB/s",
    val completedSteps: Int = 0,
    val terminalCommand: String = "zerostudio@android:~$ bootstrap-all",
    val terminalLogs: List<String> = listOf(
        "[fsm:IDLE] abi=arm64-v8a · net=Wi-Fi 6 · proot=ubuntu-24.04",
        "[wait] 点击下方「开始安装」触发状态机部署"
    ),
    val isCmdInputVisible: Boolean = false,
    val customCmdInput: String = ""
) {
    val grantedCount: Int get() = permissions.count { it.isGranted }
    val allPermissionsGranted: Boolean get() = grantedCount == permissions.size
    val sdkmanInstallCommand: String get() = "sdk i $sdkmanJdkVersion"
    val aptPrerequisiteCommand: String
        get() = (if (useSudoForApt) "sudo " else "") + "apt install -y unzip zip curl wget tar git"
    val isBackButtonVisible: Boolean
        get() = buttonPhase == DualButtonPhase.IDLE || buttonPhase == DualButtonPhase.READY
}

class OnboardingViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()
    private var installJob: Job? = null

    fun updateHapticTelemetry(label: String) {
        _uiState.update { it.copy(hapticLabel = label) }
    }

    fun toggleTheme() {
        _uiState.update { it.copy(isDarkTheme = !it.isDarkTheme) }
    }

    fun setPage(page: Int) {
        _uiState.update { it.copy(currentPage = page.coerceIn(0, 4)) }
    }

    fun selectCapability(caption: String) {
        _uiState.update { it.copy(activeCapabilityCaption = caption) }
    }

    fun togglePermission(id: String) {
        _uiState.update { state ->
            state.copy(
                permissions = state.permissions.map {
                    if (it.id == id) it.copy(isGranted = !it.isGranted) else it
                }
            )
        }
    }

    /** 90ms 瀑布流逐项授权动效 */
    fun grantAllPermissions(onEachSystemPrompt: ((String) -> Unit)? = null) {
        viewModelScope.launch {
            val ids = _uiState.value.permissions.filter { !it.isGranted }.map { it.id }
            ids.forEach { id ->
                onEachSystemPrompt?.invoke(id)
                _uiState.update { state ->
                    state.copy(
                        permissions = state.permissions.map {
                            if (it.id == id) it.copy(isGranted = true) else it
                        }
                    )
                }
                delay(90L)
            }
        }
    }

    fun selectRootfsBackend(backend: RootfsBackend) {
        _uiState.update { it.copy(rootfsBackend = backend) }
    }

    fun selectRootfsDistro(distro: RootfsDistro) {
        _uiState.update {
            it.copy(
                rootfsDistro = distro,
                rootfsVersion = distro.versions.first().version
            )
        }
    }

    fun selectRootfsVersion(version: String) {
        _uiState.update { it.copy(rootfsVersion = version) }
    }

    fun toggleDropdown(category: ToolchainCategory) {
        _uiState.update { state ->
            state.copy(expandedDropdown = if (state.expandedDropdown == category) null else category)
        }
    }

    fun selectToolchainVersion(category: ToolchainCategory, version: String) {
        _uiState.update { state ->
            when (category) {
                ToolchainCategory.SDK -> state.copy(sdkVersion = version, expandedDropdown = null)
                ToolchainCategory.BUILD_TOOLS -> state.copy(buildToolsVersion = version, expandedDropdown = null)
                ToolchainCategory.NDK -> state.copy(ndkVersion = version, expandedDropdown = null)
                ToolchainCategory.CMAKE -> state.copy(cmakeVersion = version, expandedDropdown = null)
                else -> state
            }
        }
    }

    fun toggleExtraOption(option: String) {
        _uiState.update { state ->
            if (option == "fix") state.copy(fixNdkCmake = !state.fixNdkCmake) else state
        }
    }

    fun toggleSdkmanExpanded() {
        _uiState.update { it.copy(isSdkmanExpanded = !it.isSdkmanExpanded) }
    }

    fun updateSdkmanSearch(query: String) {
        _uiState.update { it.copy(sdkmanSearchQuery = query) }
    }

    fun toggleSdkmanInfoTooltip() {
        _uiState.update { it.copy(showSdkmanInfoTooltip = !it.showSdkmanInfoTooltip) }
    }

    fun toggleSudoForApt() {
        _uiState.update { it.copy(useSudoForApt = !it.useSudoForApt) }
    }

    fun selectSdkmanJdk(identifier: String) {
        _uiState.update {
            it.copy(
                sdkmanJdkVersion = identifier,
                isSdkmanExpanded = false
            )
        }
    }

    fun handleDualAction(onLaunchMain: () -> Unit) {
        when (_uiState.value.buttonPhase) {
            DualButtonPhase.IDLE, DualButtonPhase.INTERRUPTED, DualButtonPhase.FAILED -> startInstall()
            DualButtonPhase.INSTALLING -> interruptInstall()
            DualButtonPhase.READY -> onLaunchMain()
            DualButtonPhase.SUCCESS -> Unit
        }
    }

    fun startInstall() {
        installJob?.cancel()
        installJob = viewModelScope.launch {
            val s = _uiState.value
            val distroSlug = "${s.rootfsDistro.id}-${s.rootfsVersion.substringBefore(' ').lowercase()}"
            _uiState.update {
                it.copy(
                    fsmState = InstallFsmState.ROOTFS,
                    buttonPhase = DualButtonPhase.INSTALLING,
                    initProgress = 0.25f,
                    completedSteps = 0,
                    downloadSpeed = "18.4 MB/s",
                    initStatusText = "正在部署 ${s.rootfsDistro.label} ${s.rootfsVersion.substringBefore(' ')} Rootfs...",
                    tooltipText = "正在部署 Rootfs · 25%（点击可中断）",
                    terminalLogs = listOf("[fsm:ROOTFS] ${s.rootfsBackend.id} $distroSlug (${s.abiArch}) @ 18.4 MB/s")
                )
            }
            delay(500L)
            _uiState.update { state ->
                state.copy(
                    fsmState = InstallFsmState.APT_PKG,
                    initProgress = 0.55f,
                    completedSteps = 1,
                    downloadSpeed = "24.6 MB/s",
                    initStatusText = "正在安装 SDKMAN 前置软件包...",
                    tooltipText = "正在安装前置软件包 · 55%",
                    terminalLogs = state.terminalLogs + "[fsm:APT_PKG] ${state.aptPrerequisiteCommand} ... OK"
                )
            }
            delay(500L)
            _uiState.update { state ->
                state.copy(
                    fsmState = InstallFsmState.SDK_JDK,
                    initProgress = 0.82f,
                    completedSteps = 2,
                    downloadSpeed = "14.2 MB/s",
                    initStatusText = "正在执行 ${state.sdkmanInstallCommand}...",
                    tooltipText = "正在配置 JDK · 82%",
                    terminalLogs = state.terminalLogs + "[fsm:SDK_JDK] ${state.sdkmanInstallCommand} @ 14.2 MB/s ... OK"
                )
            }
            delay(550L)
            _uiState.update { state ->
                state.copy(
                    fsmState = InstallFsmState.READY,
                    buttonPhase = DualButtonPhase.SUCCESS,
                    initProgress = 1.0f,
                    completedSteps = 4,
                    downloadSpeed = "已完成",
                    initStatusText = "安装成功，环境初始化完成",
                    tooltipText = "安装成功！全部环境已就绪",
                    terminalLogs = state.terminalLogs + "[fsm:READY] 全部就绪，即将切换至「进入主界面」"
                )
            }
            delay(1200L)
            _uiState.update { state ->
                state.copy(
                    buttonPhase = DualButtonPhase.READY,
                    tooltipText = null
                )
            }
        }
    }

    fun interruptInstall() {
        installJob?.cancel()
        _uiState.update { state ->
            state.copy(
                fsmState = InstallFsmState.PAUSED,
                buttonPhase = DualButtonPhase.INTERRUPTED,
                downloadSpeed = "0.0 MB/s",
                initStatusText = "安装已中断，等待重试",
                tooltipText = "安装已中断 · 点击圆形按钮重试",
                terminalLogs = state.terminalLogs + "[fsm:PAUSED] 用户手动中断安装，点击重试"
            )
        }
    }

    fun toggleCmdInput() {
        _uiState.update { it.copy(isCmdInputVisible = !it.isCmdInputVisible) }
    }

    fun updateCustomCmdInput(input: String) {
        _uiState.update { it.copy(customCmdInput = input) }
    }

    fun runCustomTerminalCommand() {
        val cmd = _uiState.value.customCmdInput.trim()
        if (cmd.isEmpty()) return
        val out = when {
            cmd == "uname -m" -> "aarch64 (${_uiState.value.abiArch})"
            cmd.startsWith("sdk") -> "${_uiState.value.sdkmanJdkVersion} [installed]"
            else -> "[exec] $cmd -> exit 0"
        }
        _uiState.update { state ->
            state.copy(
                customCmdInput = "",
                terminalLogs = state.terminalLogs + "$ $cmd" + out
            )
        }
    }
}
```

---

## 5. 五页完整 Compose UI 界面 (`OnboardingScreens.kt`)

```kotlin
package com.zerostudio.onboarding.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerostudio.onboarding.ui.components.*
import com.zerostudio.onboarding.ui.state.DualButtonPhase
import com.zerostudio.onboarding.ui.state.OnboardingUiState
import com.zerostudio.onboarding.ui.state.OnboardingViewModel
import com.zerostudio.onboarding.ui.state.RootfsBackend
import com.zerostudio.onboarding.ui.state.RootfsDistro
import com.zerostudio.onboarding.ui.state.ToolchainCategory
import com.zerostudio.onboarding.ui.theme.LocalOnboardingColors
import com.zerostudio.onboarding.ui.theme.SwatchIce
import com.zerostudio.onboarding.ui.theme.ZeroStudioOnboardingTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun OnboardingFlowHost(
    viewModel: OnboardingViewModel,
    welcomeIllustrationRes: Int,
    toolchainIllustrationRes: Int,
    terminalIllustrationRes: Int,
    onFinishOnboarding: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 5 })
    val scope = rememberCoroutineScope()
    val parallax by rememberAmbientParallaxOffset()

    LaunchedEffect(pagerState.currentPage) {
        viewModel.setPage(pagerState.currentPage)
    }

    ZeroStudioOnboardingTheme(darkTheme = state.isDarkTheme) {
        Box(modifier = Modifier.fillMaxSize()) {
            AmbientParallaxBackground(pageIndex = pagerState.currentPage, parallax = parallax)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // 共享顶部 Header（步骤计数 + Haptic 遥测 + 主题切换）
                OnboardingTopHeader(
                    stepText = "0${pagerState.currentPage + 1} / 05",
                    hapticLabel = state.hapticLabel,
                    isDark = state.isDarkTheme,
                    onTelemetry = viewModel::updateHapticTelemetry,
                    onToggleTheme = viewModel::toggleTheme
                )

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f),
                    userScrollEnabled = state.isBackButtonVisible
                ) { page ->
                    when (page) {
                        0 -> OnboardingWelcomeScreen(
                            state = state,
                            parallax = parallax,
                            illustrationRes = welcomeIllustrationRes,
                            onSelectCapability = viewModel::selectCapability,
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onNext = { scope.launch { pagerState.animateScrollToPage(1) } }
                        )
                        1 -> OnboardingPermissionsScreen(
                            state = state,
                            onTogglePermission = viewModel::togglePermission,
                            onGrantAll = { viewModel.grantAllPermissions() },
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(0) } },
                            onNext = { scope.launch { pagerState.animateScrollToPage(2) } }
                        )
                        2 -> OnboardingRootfsScreen(
                            state = state,
                            onSelectBackend = viewModel::selectRootfsBackend,
                            onSelectDistro = viewModel::selectRootfsDistro,
                            onSelectVersion = viewModel::selectRootfsVersion,
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(1) } },
                            onNext = { scope.launch { pagerState.animateScrollToPage(3) } }
                        )
                        3 -> OnboardingToolchainScreen(
                            state = state,
                            parallax = parallax,
                            illustrationRes = toolchainIllustrationRes,
                            onToggleDropdown = viewModel::toggleDropdown,
                            onSelectVersion = viewModel::selectToolchainVersion,
                            onToggleExtra = viewModel::toggleExtraOption,
                            onToggleSdkman = viewModel::toggleSdkmanExpanded,
                            onSdkmanSearchChange = viewModel::updateSdkmanSearch,
                            onToggleSdkmanTooltip = viewModel::toggleSdkmanInfoTooltip,
                            onToggleSudoApt = viewModel::toggleSudoForApt,
                            onSelectSdkmanJdk = viewModel::selectSdkmanJdk,
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(2) } },
                            onNext = { scope.launch { pagerState.animateScrollToPage(4) } }
                        )
                        else -> OnboardingTerminalInitScreen(
                            state = state,
                            illustrationRes = terminalIllustrationRes,
                            onDualAction = { viewModel.handleDualAction(onFinishOnboarding) },
                            onToggleCmdInput = viewModel::toggleCmdInput,
                            onCustomCmdChange = viewModel::updateCustomCmdInput,
                            onRunCustomCmd = viewModel::runCustomTerminalCommand,
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(3) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingTopHeader(
    stepText: String,
    hapticLabel: String,
    isDark: Boolean,
    onTelemetry: (String) -> Unit,
    onToggleTheme: () -> Unit
) {
    val view = LocalView.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .liquidGlassSurface(LiquidGlassLevel.Pill, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Text(text = stepText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .liquidGlassSurface(LiquidGlassLevel.Pill, RoundedCornerShape(999.dp))
                    .clickable { performZeroHaptic(view, HapticEventType.TextHandleMove, onTelemetry) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text = hapticLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .liquidGlassSurface(LiquidGlassLevel.Pill, CircleShape)
                    .clickable {
                        performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                        onToggleTheme()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = "切换深浅色主题",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/* ==================== Page 1: Welcome ==================== */
@Composable
fun OnboardingWelcomeScreen(
    state: OnboardingUiState,
    parallax: Offset,
    illustrationRes: Int,
    onSelectCapability: (String) -> Unit,
    onTelemetry: (String) -> Unit,
    onNext: () -> Unit
) {
    val view = LocalView.current
    val floatAnim by rememberInfiniteTransition(label = "hero").animateFloat(
        initialValue = 0f, targetValue = -10f,
        animationSpec = infiniteRepeatable(tween(2750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "floatY"
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(illustrationRes),
                contentDescription = "ZeroStudio 3D 工作台插画",
                modifier = Modifier
                    .size(260.dp)
                    .graphicsLayer {
                        translationX = parallax.x * 0.35f
                        translationY = parallax.y * 0.35f + floatAnim
                    }
            )
            Spacer(Modifier.height(16.dp))
            Text("欢迎", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            Text(
                "学习、构建、启动，一切尽在您的 Android 设备上。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CapabilityPill("Kotlin & Gradle", Icons.Rounded.Code) {
                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                    onSelectCapability("Kotlin & Gradle 构建引擎")
                }
                CapabilityPill("NDK & CMake", Icons.Rounded.Memory) {
                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                    onSelectCapability("原生 NDK / CMake 编译链")
                }
            }
            Spacer(Modifier.height(8.dp))
            CapabilityPill("Zsh 终端", Icons.Rounded.Terminal) {
                performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                onSelectCapability("内置 Zsh 终端与 Git 环境")
            }
            Spacer(Modifier.height(12.dp))
            Text(
                state.activeCapabilityCaption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // 欢迎页仅保留 1 枚居中超椭圆进度按钮
        SquircleProgressButton(
            currentStep = 0,
            width = 224.dp,
            height = 56.dp,
            text = "开始配置",
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescriptionText = "开始配置，第 1 页共 5 页",
            onTelemetry = onTelemetry,
            onClick = onNext,
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
}

@Composable
private fun CapabilityPill(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .liquidGlassSurface(LiquidGlassLevel.Pill, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/* ==================== Page 2: Permissions ==================== */
@Composable
fun OnboardingPermissionsScreen(
    state: OnboardingUiState,
    onTogglePermission: (String) -> Unit,
    onGrantAll: () -> Unit,
    onTelemetry: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val view = LocalView.current

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Text("权限申请", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                "ZeroStudio 需要以下系统权限以完成本地构建、APK 安装与文件管理。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 授权进度栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("授权进度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
                Text(
                    "${state.grantedCount} / ${state.permissions.size} 已授予",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            // 4 项权限卡片
            state.permissions.forEach { perm ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                        .clickable {
                            performZeroHaptic(view, if (!perm.isGranted) HapticEventType.ToggleOn else HapticEventType.ToggleOff, onTelemetry)
                            onTogglePermission(perm.id)
                        }
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (perm.isGranted) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (perm.id) {
                                    "notify" -> Icons.Rounded.NotificationsActive
                                    "storage" -> Icons.Rounded.FolderOpen
                                    "allfiles" -> Icons.Rounded.SdStorage
                                    else -> Icons.Rounded.InstallMobile
                                },
                                contentDescription = null,
                                tint = if (perm.isGranted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column {
                            Text(perm.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            Text(perm.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Text(
                        text = if (perm.isGranted) "已授予" else "去授权",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (perm.isGranted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (perm.isGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 底部：独立「一键申请」液体玻璃胶囊 + 双超椭圆页面切换按钮
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth().liquidWell(CircleShape).padding(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(LiquidGlassLevel.Cta, CircleShape)
                        .clickable {
                            performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                            onGrantAll()
                        }
                        .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.allPermissionsGranted) Icons.Rounded.DoneAll else Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = if (state.allPermissionsGranted) "已全部授权" else "一键申请",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = if (state.allPermissionsGranted) "已全部就绪" else "待授权 ${state.permissions.size - state.grantedCount} 项",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SquircleProgressButton(
                    currentStep = 1,
                    width = 56.dp,
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescriptionText = "上一页，当前第 2 页",
                    hapticType = HapticEventType.SegmentTick,
                    onTelemetry = onTelemetry,
                    onClick = onPrev
                )
                SquircleProgressButton(
                    currentStep = 1,
                    width = 176.dp,
                    text = if (state.allPermissionsGranted) "继续配置" else "下一步",
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescriptionText = "下一页，第 2 页共 5 页",
                    onTelemetry = onTelemetry,
                    onClick = onNext
                )
            }
        }
    }
}

/* ==================== Page 3: Container Backend & Rootfs (Ubuntu / Debian Only) ==================== */
@Composable
fun OnboardingRootfsScreen(
    state: OnboardingUiState,
    onSelectBackend: (RootfsBackend) -> Unit,
    onSelectDistro: (RootfsDistro) -> Unit,
    onSelectVersion: (String) -> Unit,
    onTelemetry: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val view = LocalView.current

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Column {
                    Text(
                        text = "容器与 Rootfs 选择",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "选定容器运行后端与 Linux 发行版（Ubuntu / Debian）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Section 1: Container Backend 2-Column Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "1. 选择容器运行后端",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.rootfsBackend.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                RootfsBackend.entries.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { backend ->
                            val selected = state.rootfsBackend == backend
                            val cardModifier = Modifier
                                .weight(1f)
                                .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(16.dp))
                                .then(
                                    if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                                    else Modifier
                                )
                                .clickable {
                                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                                    onSelectBackend(backend)
                                }
                                .padding(12.dp)

                            Column(
                                modifier = cardModifier,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = backend.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (backend.notRecommended) {
                                        Text(
                                            text = "不推荐",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(MaterialTheme.colorScheme.errorContainer)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = backend.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Section 2: Linux Rootfs Distro & Version (Ubuntu & Debian ONLY)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "2. 选择 Rootfs 系统",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${state.rootfsDistro.label} · ${state.rootfsVersion.substringBefore('(').trim()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RootfsDistro.entries.forEach { distro ->
                        val selected = state.rootfsDistro == distro
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .clickable {
                                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                                    onSelectDistro(distro)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = distro.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = distro.badge,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.rootfsDistro.versions.forEach { item ->
                        val selected = state.rootfsVersion == item.version
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow
                                )
                                .clickable {
                                    performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                                    onSelectVersion(item.version)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.version,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = item.meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SquircleProgressButton(
                currentStep = 2,
                width = 56.dp,
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescriptionText = "上一页，当前第 3 页",
                hapticType = HapticEventType.SegmentTick,
                onTelemetry = onTelemetry,
                onClick = onPrev
            )
            SquircleProgressButton(
                currentStep = 2,
                width = 176.dp,
                text = "配置工具链",
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescriptionText = "下一步：工具链配置，第 3 页共 5 页",
                onTelemetry = onTelemetry,
                onClick = onNext
            )
        }
    }
}

/* ==================== Page 4: Toolchain + SDKMAN! ==================== */
@Composable
fun OnboardingToolchainScreen(
    state: OnboardingUiState,
    parallax: Offset,
    illustrationRes: Int,
    onToggleDropdown: (ToolchainCategory) -> Unit,
    onSelectVersion: (ToolchainCategory, String) -> Unit,
    onToggleExtra: (String) -> Unit,
    onToggleSdkman: () -> Unit,
    onSdkmanSearchChange: (String) -> Unit,
    onToggleSdkmanTooltip: () -> Unit,
    onToggleSudoApt: () -> Unit,
    onSelectSdkmanJdk: (String) -> Unit,
    onTelemetry: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val view = LocalView.current

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(illustrationRes),
                    contentDescription = "Gradle 与工具链 3D 插画",
                    modifier = Modifier.size(72.dp).graphicsLayer {
                        translationX = parallax.x * 0.3f
                        translationY = parallax.y * 0.3f
                    }
                )
                Column {
                    Text("SDK 与工具链", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("为每个构建工具选择目标版本与附加环境。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // 顶部快捷修复开关：修复 NDK / CMake
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .clickable {
                        performZeroHaptic(view, if (!state.fixNdkCmake) HapticEventType.ToggleOn else HapticEventType.ToggleOff, onTelemetry)
                        onToggleExtra("fix")
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.BuildCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("修复 NDK / CMake", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text("自动校验并修复原生编译链", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ExtraOptionChip(if (state.fixNdkCmake) "已开启" else "未开启", state.fixNdkCmake) {
                    performZeroHaptic(view, if (!state.fixNdkCmake) HapticEventType.ToggleOn else HapticEventType.ToggleOff, onTelemetry)
                    onToggleExtra("fix")
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("SDK 与构建工具链", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("已选 4 项 · 1.08 GB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            // 下拉手风琴卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ToolchainDropdownRow(
                    title = "Android SDK Platform",
                    subtitle = "必选核心组件",
                    currentVal = state.sdkVersion,
                    isExpanded = state.expandedDropdown == ToolchainCategory.SDK,
                    options = listOf("API 35", "API 34", "API 33"),
                    onToggle = {
                        performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                        onToggleDropdown(ToolchainCategory.SDK)
                    },
                    onSelect = {
                        performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                        onSelectVersion(ToolchainCategory.SDK, it)
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ToolchainDropdownRow(
                    title = "Build-Tools",
                    subtitle = "62 MB · aapt2 / d8",
                    currentVal = state.buildToolsVersion,
                    isExpanded = state.expandedDropdown == ToolchainCategory.BUILD_TOOLS,
                    options = listOf("35.0.0", "34.0.0", "33.0.3"),
                    onToggle = {
                        performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                        onToggleDropdown(ToolchainCategory.BUILD_TOOLS)
                    },
                    onSelect = {
                        performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                        onSelectVersion(ToolchainCategory.BUILD_TOOLS, it)
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ToolchainDropdownRow(
                    title = "Android NDK",
                    subtitle = "Side-by-side 原生编译链",
                    currentVal = state.ndkVersion,
                    isExpanded = state.expandedDropdown == ToolchainCategory.NDK,
                    options = listOf("r27c", "r26d", "r25c"),
                    onToggle = {
                        performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                        onToggleDropdown(ToolchainCategory.NDK)
                    },
                    onSelect = {
                        performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                        onSelectVersion(ToolchainCategory.NDK, it)
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ToolchainDropdownRow(
                    title = "CMake",
                    subtitle = "原生 C/C++ 构建系统",
                    currentVal = state.cmakeVersion,
                    isExpanded = state.expandedDropdown == ToolchainCategory.CMAKE,
                    options = listOf("3.30.5 (推荐)", "3.22.1 (LTS)"),
                    onToggle = {
                        performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                        onToggleDropdown(ToolchainCategory.CMAKE)
                    },
                    onSelect = {
                        performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                        onSelectVersion(ToolchainCategory.CMAKE, it.substringBefore(' '))
                    }
                )
            }

            // SDKMAN! JDK 选择器卡片 (已迁入第 4 页，内置 120 个固定官方版本，Zulu 置顶推荐)
            SdkmanJdkSelectorCard(
                state = state,
                onToggleExpanded = {
                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                    onToggleSdkman()
                },
                onSearchChange = onSdkmanSearchChange,
                onToggleTooltip = {
                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                    onToggleSdkmanTooltip()
                },
                onToggleSudo = {
                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                    onToggleSudoApt()
                },
                onSelectJdk = { identifier ->
                    performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                    onSelectSdkmanJdk(identifier)
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SquircleProgressButton(
                currentStep = 3,
                width = 56.dp,
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescriptionText = "上一页，当前第 4 页",
                hapticType = HapticEventType.SegmentTick,
                onTelemetry = onTelemetry,
                onClick = onPrev
            )
            SquircleProgressButton(
                currentStep = 3,
                width = 176.dp,
                text = "开始安装",
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescriptionText = "开始安装，第 4 页共 5 页",
                onTelemetry = onTelemetry,
                onClick = onNext
            )
        }
    }
}

@Composable
private fun ToolchainDropdownRow(
    title: String,
    subtitle: String,
    currentVal: String,
    isExpanded: Boolean,
    options: List<String>,
    onToggle: () -> Unit,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                modifier = Modifier
                    .liquidGlassSurface(LiquidGlassLevel.Pill, RoundedCornerShape(16.dp))
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(currentVal, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                options.forEach { opt ->
                    val selected = opt == currentVal || opt.startsWith("$currentVal ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable { onSelect(opt) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(opt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraOptionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/* ==================== Page 5: Install & Init (Manifest + FSM + Telemetry + Custom Terminal + Morphing Button + M3 TooltipBox) ==================== */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingTerminalInitScreen(
    state: OnboardingUiState,
    illustrationRes: Int,
    onDualAction: () -> Unit,
    onToggleCmdInput: () -> Unit,
    onCustomCmdChange: (String) -> Unit,
    onRunCustomCmd: () -> Unit,
    onTelemetry: (String) -> Unit,
    onPrev: () -> Unit
) {
    val view = LocalView.current
    val ext = LocalOnboardingColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copiedLogs by remember { mutableStateOf(false) }

    val animatedProgress by animateFloatAsState(
        targetValue = state.initProgress,
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "init_progress"
    )

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Hero Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(16.dp))
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(illustrationRes),
                        contentDescription = "ZeroStudio 安装与初始化 3D 插画",
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "安装与初始化",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "确认清单后一键部署本地开发环境。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 2. Installation Manifest Widget (安装清单控件 - 移除文件大小计算)
            InstallationManifestCard(state = state)

            // 3. Deployment State Machine, Telemetry, Stepper & Terminal Mini-Window
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Status + FSM Badge + Percentage
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = state.initStatusText,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.fsmState.badgeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                        Text(
                            text = "${(animatedProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Linear Progress
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress.coerceAtLeast(0.03f))
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                // Telemetry Strip: Network Type, ABI, Download Speed
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TelemetryCell(
                        icon = Icons.Rounded.Wifi,
                        label = "网络",
                        value = state.networkType,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryCell(
                        icon = Icons.Rounded.DeveloperBoard,
                        label = "ABI",
                        value = state.abiArch,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryCell(
                        icon = Icons.Rounded.Speed,
                        label = "速率",
                        value = state.downloadSpeed,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Minimalist 4-Node Stepper
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val steps = listOf("Rootfs", "前置包", "JDK", "工具链")
                    steps.forEachIndexed { index, title ->
                        val done = index < state.completedSteps
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Embedded Terminal Mini-Window (20% taller viewport + Command Toggle + Copy Logs)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ext.terminalSurface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = state.terminalCommand,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (state.isCmdInputVisible) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                    .clickable {
                                        performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                                        onToggleCmdInput()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Keyboard,
                                    contentDescription = "切换自定义命令输入",
                                    modifier = Modifier.size(13.dp),
                                    tint = if (state.isCmdInputVisible) MaterialTheme.colorScheme.onPrimary else ext.terminalOnSurface
                                )
                                Text(
                                    text = "命令",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.isCmdInputVisible) MaterialTheme.colorScheme.onPrimary else ext.terminalOnSurface
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable {
                                        clipboard.setText(AnnotatedString(state.terminalLogs.joinToString("\n")))
                                        performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                                        copiedLogs = true
                                        scope.launch {
                                            delay(1500L)
                                            copiedLogs = false
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (copiedLogs) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = "复制终端日志",
                                    modifier = Modifier.size(13.dp),
                                    tint = ext.terminalOnSurface
                                )
                                Text(
                                    text = if (copiedLogs) "已复制" else "复制",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.terminalOnSurface
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                    Column(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.terminalLogs.forEachIndexed { idx, line ->
                            val isHighlight = idx == state.terminalLogs.lastIndex
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    line.startsWith("[fsm:READY]") -> Color(0xFF34D399)
                                    line.startsWith("[fsm:PAUSED]") -> Color(0xFFFBBF24)
                                    line.startsWith("[fsm:ERROR]") -> Color(0xFFF87171)
                                    isHighlight -> MaterialTheme.colorScheme.primary
                                    else -> ext.terminalOnSurface.copy(alpha = 0.78f)
                                }
                            )
                        }
                    }

                    AnimatedVisibility(visible = state.isCmdInputVisible) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("$", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                BasicTextField(
                                    value = state.customCmdInput,
                                    onValueChange = onCustomCmdChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = ext.terminalOnSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { inner ->
                                        if (state.customCmdInput.isEmpty()) {
                                            Text(
                                                text = "输入命令，例如 uname -m",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ext.terminalOnSurface.copy(alpha = 0.5f)
                                            )
                                        }
                                        inner()
                                    }
                                )
                                Text(
                                    text = "执行",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .clickable {
                                            performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                                            onRunCustomCmd()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Dock: Back (Hidden during install) + Morphing Dual-State Button + M3 TooltipBox
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .defaultMinSize(minHeight = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(visible = state.isBackButtonVisible) {
                SquircleProgressButton(
                    currentStep = 4,
                    width = 56.dp,
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescriptionText = "上一页，当前第 5 页",
                    hapticType = HapticEventType.SegmentTick,
                    onTelemetry = onTelemetry,
                    onClick = onPrev
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                DualStateMorphingButton(
                    state = state,
                    progress = animatedProgress,
                    onClick = {
                        performZeroHaptic(
                            view,
                            if (state.buttonPhase == DualButtonPhase.INSTALLING) HapticEventType.ToggleOff else HapticEventType.ToggleOn,
                            onTelemetry
                        )
                        onDualAction()
                    }
                )
            }
        }
    }
}

@Composable
private fun InstallationManifestCard(state: OnboardingUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(20.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("安装清单", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                text = "4 项已选",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ManifestRow(Icons.Rounded.Dns, "容器与系统", "${state.rootfsBackend.label} · ${state.rootfsDistro.label} ${state.rootfsVersion.substringBefore(' ')}")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
        ManifestRow(Icons.Rounded.Android, "SDK & Build", "${state.sdkVersion} · ${state.buildToolsVersion}")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
        ManifestRow(Icons.Rounded.Memory, "原生编译链", "NDK ${state.ndkVersion} · CMake ${state.cmakeVersion}")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.LocalCafe, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("SDKMAN! JDK", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF10B981)))
                Text(state.sdkmanJdkVersion, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun ManifestRow(icon: ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun TelemetryCell(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DualStateMorphingButton(
    state: OnboardingUiState,
    progress: Float,
    onClick: () -> Unit
) {
    val isCircle = state.buttonPhase == DualButtonPhase.INSTALLING ||
        state.buttonPhase == DualButtonPhase.INTERRUPTED ||
        state.buttonPhase == DualButtonPhase.FAILED ||
        state.buttonPhase == DualButtonPhase.SUCCESS

    val cornerRadius by animateDpAsState(
        targetValue = if (isCircle) 28.dp else 16.dp,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "morph_corner"
    )

    val arcColor by animateColorAsState(
        targetValue = when (state.buttonPhase) {
            DualButtonPhase.SUCCESS -> Color(0xFF22C55E)
            DualButtonPhase.INTERRUPTED -> Color(0xFFF59E0B)
            DualButtonPhase.FAILED -> Color(0xFFEF4444)
            else -> Color(0xFFEAB308)
        },
        label = "arc_color"
    )

    val badgeColor by animateColorAsState(
        targetValue = when (state.buttonPhase) {
            DualButtonPhase.INSTALLING, DualButtonPhase.INTERRUPTED -> Color(0xFFF59E0B)
            DualButtonPhase.FAILED -> Color(0xFFEF4444)
            DualButtonPhase.SUCCESS -> Color(0xFF22C55E)
            else -> MaterialTheme.colorScheme.primary
        },
        label = "badge_color"
    )

    val tooltipState = rememberTooltipState(isPersistent = true)
    LaunchedEffect(state.tooltipText) {
        if (state.tooltipText != null) tooltipState.show() else tooltipState.dismiss()
    }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        state = tooltipState,
        tooltip = {
            val tip = state.tooltipText
            if (tip != null) {
                PlainTooltip(
                    shape = RoundedCornerShape(12.dp),
                    containerColor = when (state.buttonPhase) {
                        DualButtonPhase.SUCCESS -> Color(0xFF052E16)
                        DualButtonPhase.INTERRUPTED -> Color(0xFF451A03)
                        DualButtonPhase.FAILED -> Color(0xFF450A0A)
                        else -> Color(0xFF0F172A)
                    },
                    contentColor = Color.White
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(arcColor))
                        Text(tip, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    ) {
        Box(
            modifier = Modifier
                .then(if (isCircle) Modifier.size(64.dp) else Modifier.fillMaxWidth().height(56.dp))
                .liquidWell(RoundedCornerShape(if (isCircle) 32.dp else 20.dp))
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .then(if (isCircle) Modifier.size(56.dp) else Modifier.fillMaxWidth().height(48.dp))
                    .liquidGlassSurface(LiquidGlassLevel.Cta, RoundedCornerShape(cornerRadius))
                    .clickable(onClick = onClick)
                    .padding(horizontal = if (isCircle) 0.dp else 16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isCircle) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                        drawCircle(
                            color = Color.Gray.copy(alpha = 0.22f),
                            style = Stroke(width = 3.2.dp.toPx())
                        )
                        drawArc(
                            color = arcColor,
                            startAngle = -90f,
                            sweepAngle = 360f * progress.coerceIn(0f, 1f),
                            useCenter = false,
                            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                AnimatedContent(targetState = isCircle, label = "dual_btn_content") { circleMode ->
                    if (circleMode) {
                        Box(
                            modifier = Modifier.size(32.dp).clip(CircleShape).background(badgeColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (state.buttonPhase) {
                                    DualButtonPhase.INTERRUPTED -> Icons.Rounded.Pause
                                    DualButtonPhase.FAILED -> Icons.Rounded.Error
                                    DualButtonPhase.SUCCESS -> Icons.Rounded.Check
                                    else -> Icons.Rounded.HourglassTop
                                },
                                contentDescription = state.tooltipText ?: "安装状态",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (state.buttonPhase == DualButtonPhase.READY) "进入主界面" else "开始安装",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Box(
                                modifier = Modifier.size(32.dp).clip(CircleShape).background(badgeColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.buttonPhase == DualButtonPhase.READY) Icons.Rounded.RocketLaunch else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Immutable
data class SdkmanJdkVendorGroup(
    val vendor: String,
    val code: String,
    val recommended: Boolean = false,
    val versions: List<String>
)

object SdkmanJdkCatalog {
    val groups: List<SdkmanJdkVendorGroup> = listOf(
        SdkmanJdkVendorGroup(
            vendor = "Zulu",
            code = "zulu",
            recommended = true,
            versions = listOf(
                "27.0.1.1+4", "27.0.1.1.1-crac+1", "27.0.1.0-fx+3.1",
                "26.0.2.1+1", "26.0.2.0-fx", "26.0.1.0-crac",
                "25.0.5.1+2", "25.0.5.1.1-crac+1", "25.0.5.0-fx+3.1",
                "21.0.13.1+2", "21.0.13.1.1-crac+1", "21.0.13.0-fx+3.1",
                "17.0.21.1+2", "17.0.21.1.1-crac+1", "17.0.21.0-fx+3.1",
                "11.0.33.1+1", "11.0.33.0-fx+10", "8.0.514.0+1", "8.0.512.0-fx+9"
            )
        ),
        SdkmanJdkVendorGroup("Corretto", "amzn", versions = listOf("27.0.1.1.4", "26.0.2.0+11.1", "25.0.5.1.2", "21.0.13.1.2", "17.0.21.1.2", "11.0.33.1.1", "8.514.1.1", "8.0.512.0+8.1")),
        SdkmanJdkVendorGroup("GraalVM CE", "graalce", versions = listOf("25.6.5.1", "24.0.1.0", "23.0.2.0", "22.0.2.0", "21.0.2.0", "17.0.9")),
        SdkmanJdkVendorGroup("GraalVM Oracle", "graal", versions = listOf("25.6.5.1", "25.0.5.1", "24.0.0.0", "23.0.0.0", "22.0.2.0", "21.0.0.0", "17.0.12")),
        SdkmanJdkVendorGroup("Huawei", "bisheng", versions = listOf("25.0.5.0+16", "21.0.13.0+16", "17.0.21.0+16", "11.0.33.0+12")),
        SdkmanJdkVendorGroup("Java.net", "open", versions = listOf("29.0.0.0+ea.3", "28.0.0.0+ea.29", "27.0.1.1", "26.0.0.0+35", "25.0.2.0+10", "24.0.2.0+12", "23.0.0.0+37", "22.0.1.0+8", "21.0.0.0+35")),
        SdkmanJdkVendorGroup("JetBrains", "jbr", versions = listOf("25.0.5.1+635117", "21.0.13.1+1163136", "17.0.14", "11.0.14.1")),
        SdkmanJdkVendorGroup("Liberica", "librca", versions = listOf("27.0.1.1+5", "27.0.1.1-fx+5", "26.0.2.1+1", "26.0.2.1-fx+1", "25.0.5.1+5", "25.0.5.1-fx+5", "21.0.13.1+5", "21.0.13.1-crac+6", "21.0.13.1-fx+5", "17.0.21.1+5", "17.0.21.1-fx+5", "17.0.21.1-crac+6", "11.0.33.1+5", "11.0.33.1-fx+5", "8.0.514.0+5")),
        SdkmanJdkVendorGroup("Liberica NIK", "nik", versions = listOf("25.0.5.1+1", "25.0.4.r25", "24.0.1.0+1", "23.1.13.1+1", "23.0.14.1+1")),
        SdkmanJdkVendorGroup("Mandrel", "mandrel", versions = listOf("25.0.4.1", "25.0.2.r25", "24.1.0.0", "23.1.0.0")),
        SdkmanJdkVendorGroup("Microsoft", "ms", versions = listOf("25.0.5.1+1", "21.0.13.1+1", "17.0.21.1+1", "11.0.33.1+1")),
        SdkmanJdkVendorGroup("Oracle", "oracle", versions = listOf("27.0.1.1", "26.0.2.0", "25.0.5.1", "24.0.2.0", "23.0.2.0", "22.0.2.0", "21.0.12.0", "17.0.12.0")),
        SdkmanJdkVendorGroup("SapMachine", "sapmchn", versions = listOf("27.0.1.1", "26.0.2+1", "25.0.5.1", "21.0.13.1", "17.0.20+1")),
        SdkmanJdkVendorGroup("Semeru", "sem", versions = listOf("27.0.1.0", "26.0.1.0", "25.0.4.1+1", "24.0.2.0", "23.0.0.0", "22.0.2.0", "21.0.2.0", "17.0.20", "11.0.32", "8.0.482.1")),
        SdkmanJdkVendorGroup("Temurin", "tem", versions = listOf("27.0.1.1+4", "26.0.2.1+1", "25.0.5.1+2", "21.0.13.0+9", "17.0.20.1+1", "11.0.32.1+1", "8.0.504.0+1")),
        SdkmanJdkVendorGroup("Tencent", "kona", versions = listOf("25.0.5.1+1", "21.0.13.1+1", "17.0.21.1+1", "11.0.33.1+1", "8.0.514.0"))
    )
}

@Composable
fun SdkmanJdkSelectorCard(
    state: OnboardingUiState,
    onToggleExpanded: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleTooltip: () -> Unit,
    onToggleSudo: () -> Unit,
    onSelectJdk: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.LocalCafe, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("SDKMAN! JDK 安装", style = MaterialTheme.typography.titleMedium)
                        // 显式可点击圆形感叹号提示按钮 (Rich Tooltip / PopupWindow 触发器)
                        Surface(
                            onClick = onToggleTooltip,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            shadowElevation = 2.dp,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = "查看 SDKMAN 与前置依赖说明",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = state.sdkmanInstallCommand,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FilledTonalButton(onClick = onToggleExpanded) {
                Text(state.sdkmanJdkVersion, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                Icon(if (state.isSdkmanExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
            }
        }

        AnimatedVisibility(visible = state.showSdkmanInfoTooltip) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("为什么需要 SDKMAN! 与前置包？", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "SDKMAN! 可在容器内隔离管理多版本 JDK 并通过 sdk i <版本> 精准安装。首次安装需先配置下载、解压与版本校验工具（部分 Linux 发行版需加 sudo）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0F0D13))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(state.aptPrerequisiteCommand, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = SwatchIce)
                        TextButton(onClick = onToggleSudo) { Text(if (state.useSudoForApt) "已加 sudo" else "+ sudo") }
                    }
                }
            }
        }

        AnimatedVisibility(visible = state.isSdkmanExpanded) {
            val query = state.sdkmanSearchQuery.trim()
            val filteredGroups = remember(query) {
                SdkmanJdkCatalog.groups.mapNotNull { group ->
                    val hits = group.versions.filter { v ->
                        query.isBlank() || "$v-${group.code}".contains(query, ignoreCase = true) || group.vendor.contains(query, ignoreCase = true)
                    }
                    if (hits.isEmpty()) null else group.copy(versions = hits)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 列表第一项：自定义搜索框 + 🔍 控件
                OutlinedTextField(
                    value = state.sdkmanSearchQuery,
                    onValueChange = onSearchChange,
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "搜索") },
                    placeholder = { Text("搜索版本或厂商 (如 21.0 / zulu / amzn)...") },
                    modifier = Modifier.fillMaxWidth()
                )

                LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    filteredGroups.forEach { group ->
                        item(key = "hdr_${group.code}") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (group.recommended) {
                                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF627F55)))
                                    }
                                    Text(if (group.recommended) "${group.vendor} (推荐)" else group.vendor, style = MaterialTheme.typography.labelSmall)
                                }
                                Text("${group.versions.size}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                            }
                        }
                        items(group.versions, key = { "${group.code}_$it" }) { ver ->
                            val fullId = "$ver-${group.code}"
                            val active = fullId == state.sdkmanJdkVersion
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
                                    .clickable { onSelectJdk(fullId) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (group.recommended) {
                                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF627F55)))
                                    }
                                    Text(ver, style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(modifier = Modifier.width(1.dp).height(14.dp).background(MaterialTheme.colorScheme.outlineVariant))
                                    Text(group.code, style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.width(64.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
```

