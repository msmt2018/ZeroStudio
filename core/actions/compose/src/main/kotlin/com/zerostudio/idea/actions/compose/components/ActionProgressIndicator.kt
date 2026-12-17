package com.zerostudio.idea.actions.compose.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.theme.actionReducedMotionEnabled
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class ActionProgressStyle { LINEAR, CIRCULAR, RING, DOTS }

/** Shared progress renderer; null is indeterminate, finite 0..1 is determinate. */
@Composable
fun ActionProgressIndicator(
    progress: Float?,
    modifier: Modifier = Modifier,
    label: String? = null,
    supportingText: String? = null,
    showPercentage: Boolean = progress != null,
    style: ActionProgressStyle = ActionProgressStyle.LINEAR,
    status: ActionFeedbackStatus = ActionFeedbackStatus.RUNNING,
    feedbackColors: ActionFeedbackColors? = null,
    indicatorColor: androidx.compose.ui.graphics.Color? = null,
    trackColor: androidx.compose.ui.graphics.Color? = null,
    indicatorSize: Dp = 40.dp,
    strokeWidth: Dp = 4.dp,
    dotCount: Int = 3,
    centerContent: (@Composable () -> Unit)? = null,
) {
    require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
        "Action progress must be finite and between 0 and 1"
    }
    require(label == null || label.isNotBlank()) { "Progress label cannot be blank" }
    require(supportingText == null || supportingText.isNotBlank()) {
        "Progress supporting text cannot be blank"
    }
    require(indicatorSize > 0.dp) { "Progress indicator size must be positive" }
    require(strokeWidth > 0.dp && strokeWidth.value * 2f <= indicatorSize.value) {
        "Progress stroke width must be positive and no greater than half the indicator size"
    }
    require(dotCount in 2..7) { "Progress dot count must be between 2 and 7" }

    val palette = feedbackColors ?: actionFeedbackColors()
    val indicator = indicatorColor ?: palette.colorFor(status)
    val track = trackColor ?: MaterialTheme.colorScheme.surfaceVariant
    val percentage = progress?.let { (it * 100f).roundToInt() }
    val reducedMotion = actionReducedMotionEnabled()

    Column(
        modifier = modifier.fillMaxWidth().semantics {
            contentDescription = label ?: "Action progress"
            stateDescription = percentage?.let { "$it percent" } ?: "In progress"
            if (progress != null) progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val showTopPercentage = showPercentage && percentage != null &&
            style != ActionProgressStyle.CIRCULAR && style != ActionProgressStyle.RING
        if (label != null || showTopPercentage) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (label != null) Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                if (showTopPercentage) Text(
                    String.format(Locale.ROOT, "%d%%", percentage),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = if (label == null) 0.dp else 12.dp),
                )
            }
        }
        when (style) {
            ActionProgressStyle.LINEAR -> if (progress == null && reducedMotion) {
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    drawRoundRect(
                        color = track,
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                }
            } else if (progress == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = indicator, trackColor = track)
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = indicator,
                    trackColor = track,
                )
            }
            ActionProgressStyle.CIRCULAR -> Box(
                Modifier.size(indicatorSize),
                contentAlignment = Alignment.Center,
            ) {
                if (progress == null && reducedMotion) Canvas(Modifier.fillMaxSize()) {
                    drawCircle(color = track, style = Stroke(width = strokeWidth.toPx()))
                } else if (progress == null) CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(), color = indicator, trackColor = track,
                    strokeWidth = strokeWidth,
                ) else CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxSize(),
                    color = indicator,
                    trackColor = track,
                    strokeWidth = strokeWidth,
                )
                if (centerContent != null) centerContent()
                else if (showPercentage && percentage != null) {
                    Text(percentage.toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
            ActionProgressStyle.RING -> Box(
                Modifier.size(indicatorSize),
                contentAlignment = Alignment.Center,
            ) {
                if (progress == null && reducedMotion) Canvas(Modifier.fillMaxSize()) {
                    drawCircle(color = track, style = Stroke(width = strokeWidth.toPx()))
                } else if (progress == null) CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(), color = indicator, trackColor = track,
                    strokeWidth = strokeWidth,
                ) else Canvas(Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
                    drawCircle(color = track, style = stroke)
                    if (progress > 0f) drawArc(
                        color = indicator,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        style = stroke,
                    )
                }
                if (centerContent != null) centerContent()
                else if (showPercentage && percentage != null) Text(
                    String.format(Locale.ROOT, "%d%%", percentage),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            ActionProgressStyle.DOTS -> ActionProgressDots(progress, dotCount, indicator, reducedMotion)
        }
        if (supportingText != null) Text(
            supportingText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActionProgressDots(
    progress: Float?,
    dotCount: Int,
    color: androidx.compose.ui.graphics.Color,
    reducedMotion: Boolean,
) {
    if (progress == null && !reducedMotion) AnimatedProgressDots(dotCount, color)
    else {
        val filledCount = progress?.let { ceil(it * dotCount).toInt() } ?: dotCount
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(dotCount) { index ->
                val alpha = if (progress == null) {
                    0.5f
                } else if (index < filledCount) {
                    1f
                } else {
                    0.22f
                }
                ProgressDot(color, alpha)
            }
        }
    }
}

@Composable
private fun AnimatedProgressDots(dotCount: Int, color: androidx.compose.ui.graphics.Color) {
    val transition = rememberInfiniteTransition(label = "action-progress-dots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "action-progress-dot-phase",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(dotCount) { index ->
            val distance = abs(phase - index.toFloat() / dotCount)
            val wrapped = minOf(distance, 1f - distance)
            val alpha = (1f - (wrapped * dotCount * 1.5f).coerceIn(0f, 1f)).coerceIn(0.25f, 1f)
            ProgressDot(color, alpha)
        }
    }
}

@Composable
private fun ProgressDot(color: androidx.compose.ui.graphics.Color, alpha: Float) {
    Canvas(Modifier.size(8.dp)) { drawCircle(color = color.copy(alpha = alpha)) }
}
