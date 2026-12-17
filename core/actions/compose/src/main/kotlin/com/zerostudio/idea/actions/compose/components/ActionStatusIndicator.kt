package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ActionStatusIndicatorStyle { DOT, BADGE, INLINE }

@Composable
fun ActionStatusIndicator(
    status: ActionFeedbackStatus,
    modifier: Modifier = Modifier,
    style: ActionStatusIndicatorStyle = ActionStatusIndicatorStyle.INLINE,
    label: String? = null,
    colors: ActionFeedbackColors? = null,
    dotSize: Dp = 8.dp,
) {
    require(label == null || label.isNotBlank()) { "Status label cannot be blank" }
    require(dotSize > 0.dp) { "Status dot size must be positive" }
    val palette = colors ?: actionFeedbackColors()
    val color = palette.colorFor(status)
    val resolvedLabel = label ?: status.defaultLabel()
    val semanticsModifier = Modifier.semantics {
        contentDescription = resolvedLabel
        stateDescription = status.defaultLabel()
    }
    when (style) {
        ActionStatusIndicatorStyle.DOT -> Canvas(
            modifier = modifier.then(semanticsModifier).size(dotSize),
        ) { drawCircle(color = color) }
        ActionStatusIndicatorStyle.BADGE -> Surface(
            modifier = modifier.then(semanticsModifier),
            color = palette.containerColorFor(status),
            contentColor = color,
            shape = CircleShape,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(color, dotSize)
                Text(resolvedLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
        ActionStatusIndicatorStyle.INLINE -> Row(
            modifier = modifier.then(semanticsModifier),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(color, dotSize)
            Text(resolvedLabel, style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

@Composable
private fun StatusDot(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) { drawCircle(color = color) }
}

private fun ActionFeedbackStatus.defaultLabel(): String = when (this) {
    ActionFeedbackStatus.IDLE -> "Idle"
    ActionFeedbackStatus.QUEUED -> "Queued"
    ActionFeedbackStatus.RUNNING -> "Running"
    ActionFeedbackStatus.INFO -> "Information"
    ActionFeedbackStatus.SUCCESS -> "Completed"
    ActionFeedbackStatus.PARTIAL_SUCCESS -> "Partially completed"
    ActionFeedbackStatus.WARNING -> "Warning"
    ActionFeedbackStatus.ERROR -> "Failed"
    ActionFeedbackStatus.CANCELLED -> "Cancelled"
}
