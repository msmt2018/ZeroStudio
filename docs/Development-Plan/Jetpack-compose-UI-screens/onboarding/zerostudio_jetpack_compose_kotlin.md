# ZeroStudio 引导页 — Android Jetpack Compose 完整源码 (Kotlin)

> 本文件提供 **ZeroStudio 引导流程（4 页 Compact UI/UX）** 的完整 Kotlin / Jetpack Compose 实现源码，严格对应 `docs/ONBOARDING_DESIGN_SPEC.md` 中的 Token、液体玻璃材质、陀螺仪/触控视差、触觉遥测、瀑布流权限申请、工具链手风琴下拉、PTY 日志重放，以及**内嵌外围四段式黄色进度弧的超椭圆按钮 (`SquircleProgressButton`)**。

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
            listOf(Color(0xC2FFFFFF), Color(0x4DFFFFFF), Color(0x8FFFFFFF))
        }
    }

    val elevation = when (level) {
        LiquidGlassLevel.Pill -> 6.dp
        LiquidGlassLevel.Card -> 4.dp
        LiquidGlassLevel.Cta -> 10.dp
    }

    this
        .shadow(elevation = elevation, shape = shape, ambientColor = Color(0x2E4F378A), spotColor = Color(0x2E4F378A))
        .clip(shape)
        .background(Brush.linearGradient(gradientColors))
        .border(width = 1.dp, color = ext.glassBorder, shape = shape)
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
        2 -> SwatchTeal.copy(alpha = if (ext.isDark) 0.20f else 0.25f)
        else -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.30f) else SwatchSakura.copy(alpha = 0.30f)
    }

    val orbBColor = when (pageIndex) {
        0 -> if (ext.isDark) SwatchTeal.copy(alpha = 0.20f) else SwatchIce.copy(alpha = 0.30f)
        1 -> if (ext.isDark) SwatchTeal.copy(alpha = 0.20f) else SwatchBay.copy(alpha = 0.20f)
        2 -> if (ext.isDark) DarkPrimaryContainer.copy(alpha = 0.30f) else LightSecondaryContainer.copy(alpha = 0.60f)
        else -> if (ext.isDark) SwatchIndigo.copy(alpha = 0.25f) else LightSecondaryContainer.copy(alpha = 0.60f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset((parallax.x * 0.6f + driftA).roundToInt(), (parallax.y * 0.6f - driftA).roundToInt()) }
                .offset(x = (-40).dp, y = (-60).dp)
                .size(280.dp)
                .blur(72.dp)
                .background(orbAColor, CircleShape)
        )
        Box(
            modifier = Modifier
                .offset { IntOffset((-parallax.x * 0.5f + driftB).roundToInt(), (-parallax.y * 0.5f - driftB).roundToInt()) }
                .offset(x = 140.dp, y = 420.dp)
                .size(300.dp)
                .blur(80.dp)
                .background(orbBColor, CircleShape)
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
 * 内嵌外围四段式黄色进度弧线的自定义超椭圆按钮
 *
 * @param currentStep 当前引导页索引 (0..3)
 * @param totalSteps 总页数 (默认 4)
 * @param width 按钮宽度（返回按钮 56.dp，前进按钮 176.dp，欢迎页居中按钮 224.dp）
 * @param height 按钮高度（统一 56.dp）
 * @param text 可选按钮文案（为 null 时渲染纯图标方圆按钮）
 * @param icon 内部图标（返回 chevron_left，前进 arrow_forward / rocket_launch）
 * @param hapticType 点击触发的触觉遥测类型
 */
@Composable
fun SquircleProgressButton(
    currentStep: Int,
    totalSteps: Int = 4,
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

    // 4 段状态色平滑过渡：已完成淡黄 / 当前页高亮黄 / 未到达灰轨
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
            .shadow(8.dp, shape, ambientColor = ProgressYellowActive.copy(alpha = 0.2f))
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
                // 内嵌外围四段式进度弧线绘制 (inset 5.5.dp, stroke 3.2.dp, round cap)
                val insetPx = 5.5.dp.toPx()
                val strokePx = 3.2.dp.toPx()
                val gapHalf = 3.5.dp.toPx()
                val left = insetPx
                val top = insetPx
                val right = size.width - insetPx
                val bottom = size.height - insetPx
                val midX = size.width / 2f
                val midY = size.height / 2f
                val r = (cornerRadius.toPx() - insetPx).coerceAtLeast(6f)
                val arcSize = Size(r * 2f, r * 2f)

                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)

                // Segment 0: Top-Right (页面 1)
                val seg0 = Path().apply {
                    moveTo(midX + gapHalf, top)
                    lineTo(right - r, top)
                    arcTo(Rect(Offset(right - r * 2f, top), arcSize), -90f, 90f, false)
                    lineTo(right, midY - gapHalf)
                }
                // Segment 1: Bottom-Right (页面 2)
                val seg1 = Path().apply {
                    moveTo(right, midY + gapHalf)
                    lineTo(right, bottom - r)
                    arcTo(Rect(Offset(right - r * 2f, bottom - r * 2f), arcSize), 0f, 90f, false)
                    lineTo(midX + gapHalf, bottom)
                }
                // Segment 2: Bottom-Left (页面 3)
                val seg2 = Path().apply {
                    moveTo(midX - gapHalf, bottom)
                    lineTo(left + r, bottom)
                    arcTo(Rect(Offset(left, bottom - r * 2f), arcSize), 90f, 90f, false)
                    lineTo(left, midY + gapHalf)
                }
                // Segment 3: Top-Left (页面 4)
                val seg3 = Path().apply {
                    moveTo(left, midY - gapHalf)
                    lineTo(left, top + r)
                    arcTo(Rect(Offset(left, top), arcSize), 180f, 90f, false)
                    lineTo(midX - gapHalf, top)
                }

                listOf(seg0, seg1, seg2, seg3).forEachIndexed { idx, path ->
                    drawPath(path = path, color = segmentColors[idx], style = stroke)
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

enum class ToolchainCategory { SDK, BUILD_TOOLS, NDK, JDK, CMAKE, SDKMAN }

enum class RootfsBackend(
    val id: String,
    val label: String,
    val subtitle: String,
    val notRecommended: Boolean = false
) {
    PROOT("proot", "PRoot", "免 Root", false),
    PROROOT("proroot", "ProRoot", "增强容器", false),
    CHROOT("chroot", "Chroot (Root)", "内核 Chroot", false),
    ANDROID_SHELL("android-shell", "Android Shell", "原生 Shell", true)
}

enum class RootfsDistro(
    val id: String,
    val label: String,
    val versions: List<String>,
    val notRecommended: Boolean = false
) {
    UBUNTU("ubuntu", "Ubuntu", listOf("24.04 LTS (Noble)", "22.04 LTS (Jammy)", "20.04 LTS")),
    DEBIAN("debian", "Debian", listOf("12 (Bookworm)", "11 (Bullseye)", "Testing (Trixie)")),
    ARCH("arch", "Arch Linux", listOf("2026.12 Rolling", "Minimal Base")),
    ALPINE("alpine", "Alpine", listOf("3.21.0 (musl)", "3.20.3 (musl)", "Edge")),
    ANDROID_SHELL("android-shell", "Android Shell", listOf("Toybox /system/bin/sh"), true)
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
    // Page 3: Toolchain
    val sdkVersion: String = "API 35",
    val buildToolsVersion: String = "35.0.0",
    val ndkVersion: String = "r27c",
    val cmakeVersion: String = "3.30.5",
    val expandedDropdown: ToolchainCategory? = ToolchainCategory.NDK,
    val fixNdkCmake: Boolean = false,
    // Page 4: Linux Rootfs, Terminal Init & Post-Rootfs SDKMAN!
    val rootfsBackend: RootfsBackend = RootfsBackend.PROOT,
    val rootfsDistro: RootfsDistro = RootfsDistro.UBUNTU,
    val rootfsVersion: String = "24.04 LTS (Noble)",
    val isRootfsVersionVisible: Boolean = true,
    val sdkmanJdkVersion: String = "17.0.13-tem",
    val isSdkmanExpanded: Boolean = false,
    val initProgress: Float = 1.0f,
    val initStatusText: String = "Rootfs 下载与部署就绪",
    val terminalCommand: String = "zerostudio@android:~$ init-rootfs --proot",
    val terminalLogs: List<String> = listOf(
        "[00:02] fetching ubuntu-24.04-arm64-rootfs.tar.xz ... 100%",
        "[00:05] mounting /proc /sys /dev via proot ... OK",
        "[00:08] sdkman init & zsh PTY ready!"
    )
) {
    val grantedCount: Int get() = permissions.count { it.isGranted }
    val allPermissionsGranted: Boolean get() = grantedCount == permissions.size
}

class OnboardingViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    fun updateHapticTelemetry(label: String) {
        _uiState.update { it.copy(hapticLabel = label) }
    }

    fun toggleTheme() {
        _uiState.update { it.copy(isDarkTheme = !it.isDarkTheme) }
    }

    fun setPage(page: Int) {
        _uiState.update { it.copy(currentPage = page.coerceIn(0, 3)) }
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
            when (option) {
                "fix" -> state.copy(fixNdkCmake = !state.fixNdkCmake)
                else -> state
            }
        }
    }

    fun toggleSdkmanExpanded() {
        _uiState.update { it.copy(isSdkmanExpanded = !it.isSdkmanExpanded) }
    }

    fun selectSdkmanJdk(version: String) {
        _uiState.update { state ->
            state.copy(
                sdkmanJdkVersion = version,
                isSdkmanExpanded = false,
                terminalLogs = state.terminalLogs + "[sdkman] sdk install java $version ... OK"
            )
        }
    }

    fun selectRootfsBackend(backend: RootfsBackend) {
        _uiState.update { state ->
            state.copy(
                rootfsBackend = backend,
                terminalCommand = "zerostudio@android:~$ init-rootfs --${backend.id} --distro=${state.rootfsDistro.id}"
            )
        }
    }

    fun selectRootfsDistro(distro: RootfsDistro) {
        _uiState.update { state ->
            state.copy(
                rootfsDistro = distro,
                rootfsVersion = distro.versions.first(),
                isRootfsVersionVisible = true,
                terminalCommand = "zerostudio@android:~$ init-rootfs --${state.rootfsBackend.id} --distro=${distro.id}"
            )
        }
    }

    fun selectRootfsVersion(version: String) {
        _uiState.update { it.copy(rootfsVersion = version) }
    }

    fun startRootfsInstall() {
        viewModelScope.launch {
            val s = _uiState.value
            val slug = "${s.rootfsDistro.id}-${s.rootfsVersion.substringBefore(' ').lowercase()}"
            _uiState.update {
                it.copy(
                    initProgress = 0.18f,
                    initStatusText = "正在下载 $slug-arm64.tar.xz...",
                    terminalCommand = "zerostudio@android:~$ init-rootfs --${s.rootfsBackend.id} --target=$slug",
                    terminalLogs = listOf("[00:01] fetching $slug-arm64-rootfs.tar.xz ... 18%")
                )
            }
            delay(320L)
            _uiState.update { state ->
                state.copy(
                    initProgress = 0.68f,
                    initStatusText = "正在通过 ${s.rootfsBackend.label} 挂载根文件系统...",
                    terminalLogs = state.terminalLogs + "[00:04] extracting & mounting /proc /sys /dev via ${s.rootfsBackend.id} ... OK"
                )
            }
            delay(400L)
            _uiState.update { state ->
                state.copy(
                    initProgress = 1.0f,
                    initStatusText = "Rootfs 初始化完成",
                    terminalLogs = state.terminalLogs + "[00:07] ${s.rootfsDistro.label} (${s.rootfsVersion}) & zsh PTY ready!"
                )
            }
        }
    }
}
```

---

## 5. 四页完整 Compose UI 界面 (`OnboardingScreens.kt`)

```kotlin
package com.zerostudio.onboarding.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerostudio.onboarding.ui.components.*
import com.zerostudio.onboarding.ui.state.OnboardingUiState
import com.zerostudio.onboarding.ui.state.OnboardingViewModel
import com.zerostudio.onboarding.ui.state.RootfsBackend
import com.zerostudio.onboarding.ui.state.RootfsDistro
import com.zerostudio.onboarding.ui.state.ToolchainCategory
import com.zerostudio.onboarding.ui.theme.LocalOnboardingColors
import com.zerostudio.onboarding.ui.theme.ZeroStudioOnboardingTheme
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
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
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
                    stepText = "0${pagerState.currentPage + 1} / 04",
                    hapticLabel = state.hapticLabel,
                    isDark = state.isDarkTheme,
                    onTelemetry = viewModel::updateHapticTelemetry,
                    onToggleTheme = viewModel::toggleTheme
                )

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f),
                    userScrollEnabled = true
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
                        2 -> OnboardingToolchainScreen(
                            state = state,
                            parallax = parallax,
                            illustrationRes = toolchainIllustrationRes,
                            onToggleDropdown = viewModel::toggleDropdown,
                            onSelectVersion = viewModel::selectToolchainVersion,
                            onToggleExtra = viewModel::toggleExtraOption,
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(1) } },
                            onNext = { scope.launch { pagerState.animateScrollToPage(3) } }
                        )
                        else -> OnboardingTerminalInitScreen(
                            state = state,
                            parallax = parallax,
                            illustrationRes = terminalIllustrationRes,
                            onSelectBackend = viewModel::selectRootfsBackend,
                            onSelectDistro = viewModel::selectRootfsDistro,
                            onSelectVersion = viewModel::selectRootfsVersion,
                            onStartInstall = viewModel::startRootfsInstall,
                            onToggleSdkman = viewModel::toggleSdkmanExpanded,
                            onSelectSdkmanJdk = viewModel::selectSdkmanJdk,
                            onTelemetry = viewModel::updateHapticTelemetry,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(2) } },
                            onFinish = onFinishOnboarding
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
            contentDescriptionText = "开始配置，第 1 页共 4 页",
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
                    contentDescriptionText = "下一页，第 2 页共 4 页",
                    onTelemetry = onTelemetry,
                    onClick = onNext
                )
            }
        }
    }
}

/* ==================== Page 3: Toolchain ==================== */
@Composable
fun OnboardingToolchainScreen(
    state: OnboardingUiState,
    parallax: Offset,
    illustrationRes: Int,
    onToggleDropdown: (ToolchainCategory) -> Unit,
    onSelectVersion: (ToolchainCategory, String) -> Unit,
    onToggleExtra: (String) -> Unit,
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
                text = "开始配置",
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescriptionText = "开始配置，第 3 页共 4 页",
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

/* ==================== Page 4: Linux Rootfs & Terminal Init ==================== */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingTerminalInitScreen(
    state: OnboardingUiState,
    parallax: Offset,
    illustrationRes: Int,
    onSelectBackend: (RootfsBackend) -> Unit,
    onSelectDistro: (RootfsDistro) -> Unit,
    onSelectVersion: (String) -> Unit,
    onStartInstall: () -> Unit,
    onToggleSdkman: () -> Unit,
    onSelectSdkmanJdk: (String) -> Unit,
    onTelemetry: (String) -> Unit,
    onPrev: () -> Unit,
    onFinish: () -> Unit
) {
    val view = LocalView.current
    val ext = LocalOnboardingColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = state.initProgress,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "init_progress"
    )

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 紧凑型 Hero 卡片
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
                    contentDescription = "Linux Rootfs 初始化 3D 火箭插画",
                    modifier = Modifier.size(64.dp).graphicsLayer {
                        translationX = parallax.x * 0.3f
                        translationY = parallax.y * 0.3f
                    }
                )
                Column {
                    Text("Linux Rootfs 初始化", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("选择容器后端、发行版与版本并初始化终端。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // 1. 运行后端选择 (PRoot / ProRoot / Chroot / Android Shell 不推荐使用)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("运行后端", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("${state.rootfsBackend.label} · ${state.rootfsBackend.subtitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RootfsBackend.entries.forEach { backend ->
                        val selected = state.rootfsBackend == backend
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable {
                                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                                    onSelectBackend(backend)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = backend.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (backend.notRecommended) {
                                Text(
                                    text = "不推荐使用",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Linux Rootfs 发行版 + 隐藏多版本展开 + 开始安装 CTA
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Linux Rootfs 发行版", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("${state.rootfsDistro.label} · ${state.rootfsVersion.substringBefore('(').trim()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RootfsDistro.entries.forEach { distro ->
                        val selected = state.rootfsDistro == distro
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable {
                                    performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                                    onSelectDistro(distro)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = distro.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (distro.notRecommended) {
                                Text(
                                    text = "不推荐",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = state.isRootfsVersionVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.rootfsDistro.versions.forEach { ver ->
                                val selected = state.rootfsVersion == ver
                                Text(
                                    text = ver,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                                        .clickable {
                                            performZeroHaptic(view, HapticEventType.TextHandleMove, onTelemetry)
                                            onSelectVersion(ver)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlassSurface(LiquidGlassLevel.Cta, CircleShape)
                                .clickable {
                                    performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                                    onStartInstall()
                                }
                                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("开始安装 Rootfs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                            Box(
                                modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // 3. 下载与部署进度条
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.initStatusText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("${(animatedProgress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }

            // 4. 实时 PTY 暗色日志窗
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(ext.terminalSurface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.terminalCommand, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    Text(
                        "重放日志",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ext.terminalOnSurface,
                        modifier = Modifier.clickable {
                            performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                            onStartInstall()
                        }
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                state.terminalLogs.forEachIndexed { idx, line ->
                    val isLastReady = idx == state.terminalLogs.lastIndex && state.initProgress >= 1f
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isLastReady) MaterialTheme.colorScheme.primary else ext.terminalOnSurface.copy(alpha = 0.78f)
                    )
                }
            }

            // 5. Rootfs 安装完成后显示 SDKMAN! JDK 选择（sdk list java 全部版本）
            AnimatedVisibility(
                visible = state.initProgress >= 1f,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(LiquidGlassLevel.Card, RoundedCornerShape(24.dp))
                        .padding(14.dp)
                ) {
                    ToolchainDropdownRow(
                        title = "SDKMAN! JDK 选择",
                        subtitle = "Rootfs 就绪 · sdk list java",
                        currentVal = state.sdkmanJdkVersion,
                        isExpanded = state.isSdkmanExpanded,
                        options = listOf(
                            "17.0.13-tem (Temurin LTS)",
                            "21.0.5-tem (Temurin LTS)",
                            "23.0.1-tem (Temurin)",
                            "21.0.5-graalce (GraalVM CE)",
                            "17.0.13-zulu (Azul Zulu)",
                            "21.0.5-amzn (Amazon Corretto)",
                            "17.0.13-librca (Liberica)",
                            "21.0.5-oracle (Oracle)",
                            "17.0.13-sem (IBM Semeru)"
                        ),
                        onToggle = {
                            performZeroHaptic(view, HapticEventType.SegmentTick, onTelemetry)
                            onToggleSdkman()
                        },
                        onSelect = {
                            performZeroHaptic(view, HapticEventType.ToggleOn, onTelemetry)
                            onSelectSdkmanJdk(it.substringBefore(' '))
                        }
                    )
                }
            }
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
                text = "进入应用",
                icon = Icons.Rounded.RocketLaunch,
                contentDescriptionText = "进入应用，第 4 页共 4 页",
                onTelemetry = onTelemetry,
                onClick = onFinish
            )
        }
    }
}
```
