package com.zerostudio.idea.actions.compose.interaction

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.zerostudio.idea.actions.compose.theme.actionReducedMotionEnabled

/** Shared motion constants for Action components. */
object ActionMotionTokens {
    const val PressedScale: Float = 0.98f
    const val PressDurationMillis: Int = 100
    const val ReleaseDurationMillis: Int = 150
    const val ShortDurationMillis: Int = 160
    const val MediumDurationMillis: Int = 220
    const val LongDurationMillis: Int = 320
}

/**
 * Applies a visual-only pressed scale without changing layout or hit-test bounds.
 *
 * The supplied InteractionSource must also be passed to the Material component so the visual
 * indication and scale animation observe the same press lifecycle.
 */
@Composable
fun Modifier.actionPressedScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val active = enabled && pressed
    val reducedMotion = actionReducedMotionEnabled()
    val scale by animateFloatAsState(
        targetValue = if (active && !reducedMotion) ActionMotionTokens.PressedScale else 1f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) {
                0
            } else if (active) {
                ActionMotionTokens.PressDurationMillis
            } else {
                ActionMotionTokens.ReleaseDurationMillis
            },
            easing = FastOutSlowInEasing,
        ),
        label = "actionPressedScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
