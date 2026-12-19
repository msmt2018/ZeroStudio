package com.zerostudio.idea.ui.compose.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource

@Composable
fun ZeroStudioAmbientBackground(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    listOf(
                        colors.surface,
                        colors.surfaceContainerLow,
                        colors.surfaceContainer,
                    ),
                ),
            )
            .hazeSource(hazeState),
        content = content,
    )
}

@Composable
fun ZeroStudioGlassSurface(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
    cornerRadius: Dp = 28.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val blurStyle = remember(containerColor) {
        HazeBlurStyle {
            blurRadius(24.dp)
            noiseFactor(0.08f)
            backgroundColor(containerColor)
            colorEffects(listOf(HazeColorEffect.tint(containerColor.copy(alpha = 0.16f))))
        }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .hazeBlur(input = HazeInput.Backdrop(hazeState), style = blurStyle)
            .background(
                Brush.linearGradient(
                    listOf(
                        containerColor.copy(alpha = 0.86f),
                        containerColor.copy(alpha = 0.58f),
                    ),
                ),
                shape,
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f), shape),
        content = content,
    )
}
