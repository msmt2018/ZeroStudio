package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Semantic content states used by empty, loading, recovery and access-control surfaces. */
enum class ActionContentStateKind {
    EMPTY,
    LOADING,
    ERROR,
    PERMISSION_REQUIRED,
    OFFLINE,
    READ_ONLY,
}

/** Container treatment for a content-state surface. */
enum class ActionContentStateStyle {
    INLINE,
    CARD,
    OUTLINED_CARD,
}

/**
 * Production content-state renderer shared by the state templates.
 *
 * All state transitions and side effects remain host-owned. This component only renders the
 * supplied immutable state and emits explicit user-intent callbacks. It never requests runtime
 * permissions, retries work, changes connectivity, or mutates read-only policy itself.
 */
@Composable
fun ActionContentStatePanel(
    kind: ActionContentStateKind,
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    stateLabel: String? = null,
    showStateBadge: Boolean = true,
    progress: Float? = null,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    primaryActionEnabled: Boolean = true,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
    actionsContent: (@Composable () -> Unit)? = null,
) {
    require(title.isNotBlank()) { "Content-state title cannot be blank" }
    require(supportingText == null || supportingText.isNotBlank()) {
        "Content-state supporting text cannot be blank"
    }
    require(stateLabel == null || stateLabel.isNotBlank()) { "Content-state label cannot be blank" }
    require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
        "Content-state progress must be finite and between 0 and 1"
    }
    require(progress == null || kind == ActionContentStateKind.LOADING) {
        "Progress is only valid for the LOADING state"
    }
    require((primaryActionLabel == null) == (onPrimaryAction == null)) {
        "Primary action label and callback must be provided together"
    }
    require(primaryActionLabel == null || primaryActionLabel.isNotBlank()) {
        "Primary action label cannot be blank"
    }
    require((secondaryActionLabel == null) == (onSecondaryAction == null)) {
        "Secondary action label and callback must be provided together"
    }
    require(secondaryActionLabel == null || secondaryActionLabel.isNotBlank()) {
        "Secondary action label cannot be blank"
    }
    require(primaryActionEnabled || onPrimaryAction != null) {
        "primaryActionEnabled has no effect without a primary action"
    }

    val resolvedStatus = kind.toFeedbackStatus()
    val palette = feedbackColors ?: actionFeedbackColors()

    @Composable
    fun Content() {
        Column(
            modifier = Modifier.fillMaxWidth().padding(
                horizontal = if (style == ActionContentStateStyle.INLINE) 0.dp else 16.dp,
                vertical = if (style == ActionContentStateStyle.INLINE) 0.dp else 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (leadingContent != null) {
                BoxedLeadingContent(content = leadingContent)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (supportingText != null) Text(
                        supportingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (showStateBadge) ActionStatusIndicator(
                    status = resolvedStatus,
                    style = ActionStatusIndicatorStyle.BADGE,
                    label = stateLabel ?: kind.defaultLabel(),
                    colors = palette,
                )
            }
            if (kind == ActionContentStateKind.LOADING) ActionProgressIndicator(
                progress = progress,
                style = progressStyle,
                status = resolvedStatus,
                feedbackColors = palette,
                showPercentage = true,
            )
            if (detailsContent != null) detailsContent()
            if (primaryActionLabel != null || secondaryActionLabel != null || actionsContent != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actionsContent?.invoke()
                    if (secondaryActionLabel != null) TextButton(
                        onClick = onSecondaryAction!!,
                    ) { Text(secondaryActionLabel) }
                    if (primaryActionLabel != null) Button(
                        onClick = onPrimaryAction!!,
                        enabled = primaryActionEnabled,
                    ) { Text(primaryActionLabel) }
                }
            }
        }
    }

    when (style) {
        ActionContentStateStyle.INLINE -> Column(modifier = modifier) { Content() }
        ActionContentStateStyle.CARD -> Card(modifier = modifier.fillMaxWidth()) { Content() }
        ActionContentStateStyle.OUTLINED_CARD ->
            OutlinedCard(modifier = modifier.fillMaxWidth()) { Content() }
    }
}

@Composable
private fun BoxedLeadingContent(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

private fun ActionContentStateKind.toFeedbackStatus(): ActionFeedbackStatus = when (this) {
    ActionContentStateKind.EMPTY -> ActionFeedbackStatus.IDLE
    ActionContentStateKind.LOADING -> ActionFeedbackStatus.RUNNING
    ActionContentStateKind.ERROR -> ActionFeedbackStatus.ERROR
    ActionContentStateKind.PERMISSION_REQUIRED,
    ActionContentStateKind.OFFLINE -> ActionFeedbackStatus.WARNING
    ActionContentStateKind.READ_ONLY -> ActionFeedbackStatus.INFO
}

private fun ActionContentStateKind.defaultLabel(): String = when (this) {
    ActionContentStateKind.EMPTY -> "Empty"
    ActionContentStateKind.LOADING -> "Loading"
    ActionContentStateKind.ERROR -> "Error"
    ActionContentStateKind.PERMISSION_REQUIRED -> "Permission required"
    ActionContentStateKind.OFFLINE -> "Offline"
    ActionContentStateKind.READ_ONLY -> "Read only"
}
