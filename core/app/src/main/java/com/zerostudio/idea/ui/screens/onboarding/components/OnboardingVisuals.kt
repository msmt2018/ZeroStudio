package com.zerostudio.idea.ui.screens.onboarding.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy

/** Visual constants transcribed from the onboarding design specification. */
object OnboardingVisualTokens {
    val SurfaceLight = Color(0xFFFDF7FF)
    val SurfaceDark = Color(0xFF141218)
    val PrimaryLight = Color(0xFF4F378A)
    val PrimaryDark = Color(0xFFCFBCFF)
    val OnSurfaceLight = Color(0xFF1D1B20)
    val OnSurfaceDark = Color(0xFFE6E0E9)
    val ArcActive = Color(0xFFEAB308)
    val ArcDone = Color(0x57EAB308)
    val ArcIdleLight = Color(0x2E787880)
    val ArcIdleDark = Color(0x29FFFFFF)

    val PillBlur = 18.dp
    val CardBlur = 16.dp
    val CtaBlur = 24.dp
    val SquircleBlur = 20.dp
    const val SheenDurationMillis = 4200
    const val PermissionCascadeDelayMillis = 90L
}

enum class OnboardingGlassLevel { Pill, Card, Cta }

/**
 * Ambient page background. Radial brushes reproduce the four page-specific
 * light fields without applying a costly full-screen blur pass.
 */
@Composable
fun OnboardingAmbientBackground(
    page: Int,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "onboarding_ambient")
    val breathe by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ambient_breathe"
    )
    val palette = when (page.coerceIn(0, 4)) {
        0 -> if (darkTheme) listOf(Color(0x596750A4), Color(0x332A8C82), Color(0x334D4465))
             else listOf(Color(0xB3E1D4FD), Color(0x4D56CFE1), Color(0x59F2B8C6))
        1 -> if (darkTheme) listOf(Color(0x4D6750A4), Color(0x332A8C82))
             else listOf(Color(0xA6E1D4FD), Color(0x334378A2))
        2 -> if (darkTheme) listOf(Color(0x332A8C82), Color(0x4D6750A4))
             else listOf(Color(0x402A8C82), Color(0x99E1D4FD))
        3 -> if (darkTheme) listOf(Color(0x4D6750A4), Color(0x403B4CCA))
             else listOf(Color(0x4DF2B8C6), Color(0x99E1D4FD))
        else -> if (darkTheme) listOf(Color(0x403B4CCA), Color(0x332A8C82))
                else listOf(Color(0x594378A2), Color(0x99E1D4FD))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (darkTheme) OnboardingVisualTokens.SurfaceDark else OnboardingVisualTokens.SurfaceLight)
            .drawWithContent {
                drawAmbientOrb(
                    center = Offset(size.width * 0.86f, size.height * 0.12f),
                    radius = size.minDimension * 0.52f * breathe,
                    color = palette[0]
                )
                drawAmbientOrb(
                    center = Offset(size.width * 0.12f, size.height * 0.82f),
                    radius = size.minDimension * 0.58f * breathe,
                    color = palette[1]
                )
                if (palette.size > 2) {
                    drawAmbientOrb(
                        center = Offset(size.width * 0.52f, size.height * 0.98f),
                        radius = size.minDimension * 0.42f,
                        color = palette[2]
                    )
                }
                drawContent()
            },
        content = content
    )
}

private fun DrawScope.drawAmbientOrb(center: Offset, radius: Float, color: Color) {
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to color,
                0.45f to color.copy(alpha = color.alpha * 0.55f),
                0.78f to color.copy(alpha = color.alpha * 0.15f),
                1f to Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        center = center,
        radius = radius
    )
}

/**
 * Translucent liquid-glass surface with the specified light/dark gradients,
 * highlight rim and 4.2-second moving sheen.
 */
@Composable
fun Modifier.onboardingGlassSurface(
    level: OnboardingGlassLevel,
    shape: Shape,
    darkTheme: Boolean,
    enableSheen: Boolean = level != OnboardingGlassLevel.Card
): Modifier {
    val transition = rememberInfiniteTransition(label = "onboarding_glass_sheen")
    val sheen by transition.animateFloat(
        initialValue = -0.65f,
        targetValue = 1.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = OnboardingVisualTokens.SheenDurationMillis,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass_sheen"
    )
    val colors = when (level) {
        OnboardingGlassLevel.Pill -> if (darkTheme) {
            listOf(Color(0x29CFBCFF), Color(0x8C211F24))
        } else listOf(Color(0x9EFFFFFF), Color(0x47FFFFFF))
        OnboardingGlassLevel.Card -> if (darkTheme) {
            listOf(Color(0xBD211F24), Color(0xBD211F24))
        } else listOf(Color(0xBDFFFFFF), Color(0xBDFFFFFF))
        OnboardingGlassLevel.Cta -> if (darkTheme) {
            listOf(Color(0x38FFFFFF), Color(0x0FFFFFFF), Color(0x26FFFFFF))
        } else listOf(Color(0xC2FFFFFF), Color(0x4DFFFFFF), Color(0x8FFFFFFF))
    }
    val borderColor = if (darkTheme) Color(0x2EFFFFFF) else Color(0xA6FFFFFF)
    return this
        .clip(shape)
        .background(Brush.linearGradient(colors))
        .border(1.dp, borderColor, shape)
        .drawWithContent {
            drawContent()
            if (enableSheen) {
                val x = size.width * sheen
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, Color(0x6BFFFFFF), Color.Transparent),
                        start = Offset(x - size.width * 0.22f, 0f),
                        end = Offset(x + size.width * 0.22f, size.height)
                    ),
                    size = size
                )
            }
        }
}

@Composable
fun Modifier.onboardingLiquidWell(
    darkTheme: Boolean,
    shape: Shape = CircleShape
): Modifier = this
    .clip(shape)
    .background(if (darkTheme) Color(0xA60F0D13) else Color(0x8CE6E0E9))
    .border(1.dp, if (darkTheme) Color(0x1FFFFFFF) else Color(0xB8FFFFFF), shape)
