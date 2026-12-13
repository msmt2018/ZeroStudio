package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionProgressIndicator
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicator
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicatorStyle

@Composable
fun ActionStatusTemplate(
    status: ActionFeedbackStatus,
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    progress: Float? = null,
    showProgress: Boolean = status == ActionFeedbackStatus.RUNNING,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    cancelLabel: String = "Cancel",
    onCancel: (() -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
    actionsContent: (@Composable () -> Unit)? = null,
) {
    require(title.isNotBlank()) { "Status title cannot be blank" }
    require(supportingText == null || supportingText.isNotBlank()) { "Status supporting text cannot be blank" }
    require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
        "Status progress must be finite and between 0 and 1"
    }
    require(cancelLabel.isNotBlank()) { "Cancel label cannot be blank" }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                ActionStatusIndicator(status, style = ActionStatusIndicatorStyle.BADGE, colors = feedbackColors)
            }
            if (supportingText != null) Text(
                supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showProgress) ActionProgressIndicator(
                progress = progress,
                style = progressStyle,
                status = status,
                feedbackColors = feedbackColors,
                showPercentage = true,
            )
            if (detailsContent != null) {
                Spacer(Modifier.height(2.dp))
                detailsContent()
            }
            if (onCancel != null || actionsContent != null) Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actionsContent?.invoke()
                if (onCancel != null) TextButton(onClick = onCancel) { Text(cancelLabel) }
            }
        }
    }
}
