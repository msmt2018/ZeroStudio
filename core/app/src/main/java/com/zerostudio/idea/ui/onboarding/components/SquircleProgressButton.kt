package com.zerostudio.idea.ui.onboarding.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.hapticfeedback.performHapticFeedback

private val ProgressYellow = Color(0xFFEAB308)
private val ProgressDone = Color(0x57EAB308)

/**
 * Onboarding navigation control with four inset progress arcs.
 *
 * The four arcs map clockwise from top-right to bottom-right, bottom-left,
 * and top-left. The active page is yellow, completed pages are translucent
 * yellow, and future pages use the theme-aware idle track.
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
    onTelemetry: (String) -> Unit = {},
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    val safeTotal = totalSteps.coerceIn(1, 4)
    val safeStep = currentStep.coerceIn(0, safeTotal - 1)
    val idle = if (dark) Color(0x29FFFFFF) else Color(0x2E787880)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "squircle_progress_press"
    )
    val segmentColors = (0 until safeTotal).map { index ->
        val target = when {
            index == safeStep -> ProgressYellow
            index < safeStep -> ProgressDone
            else -> idle
        }
        animateColorAsState(target, label = "squircle_segment_$index").value
    }
    val shape = RoundedCornerShape(cornerRadius)
    val background = if (dark) {
        Brush.linearGradient(listOf(Color(0xD12D2A32), Color(0xB818161C)))
    } else {
        Brush.linearGradient(listOf(Color(0xE0FFFFFF), Color(0x8FFFFFFF)))
    }

    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .graphicsLayerScale(scale)
            .shadow(8.dp, shape, ambientColor = ProgressYellow.copy(alpha = 0.2f))
            .clip(shape)
            .background(background)
            .border(
                width = 1.5.dp,
                color = ProgressYellow.copy(alpha = if (dark) 0.36f else 0.42f),
                shape = shape
            )
            .drawWithContent {
                drawContent()
                val inset = 5.5.dp.toPx()
                val strokeWidth = 3.2.dp.toPx()
                val gap = 7.dp.toPx()
                val arcBounds = androidx.compose.ui.geometry.RoundRect(
                    left = inset,
                    top = inset,
                    right = size.width - inset,
                    bottom = size.height - inset,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                        (cornerRadius.toPx() - inset).coerceAtLeast(5.dp.toPx())
                    )
                )
                val track = Path().apply { addRoundRect(arcBounds) }
                val measure = PathMeasure().apply { setPath(track, false) }
                val segmentLength = measure.length / 4f
                val gapLength = gap.coerceAtMost(segmentLength * 0.35f)
                val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                for (index in 0 until safeTotal) {
                    val start = index * segmentLength + gapLength / 2f
                    val end = (index + 1) * segmentLength - gapLength / 2f
                    val segment = Path()
                    measure.getSegment(start, end, segment, startWithMoveTo = true)
                    drawPath(segment, segmentColors[index], style = stroke)
                }
            }
            .semantics { contentDescription = contentDescriptionText }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button
            ) {
                onTelemetry("ToggleOn")
                view.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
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
                modifier = Modifier.fillMaxSize().padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier.size(32.dp).clip(CircleShape)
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

@Composable
private fun Modifier.graphicsLayerScale(scale: Float): Modifier =
    this.then(Modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    })
