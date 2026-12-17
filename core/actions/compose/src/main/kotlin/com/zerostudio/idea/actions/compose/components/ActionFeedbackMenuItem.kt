package com.zerostudio.idea.actions.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/** Explicit presentation contract for an action row carrying host-published feedback. */
enum class ActionFeedbackMenuPresentation { STANDARD, STATUS, PROGRESS }

/**
 * Menu-row facade that selects the correct renderer for ordinary, status-bearing and
 * long-running actions. It does not own task state, cancellation or dispatch policy.
 */
@Composable
fun ActionFeedbackMenuItem(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    presentation: ActionFeedbackMenuPresentation = ActionFeedbackMenuPresentation.STANDARD,
    status: ActionFeedbackStatus? = null,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.OVERFLOW_MENU,
    iconContent: ActionIconContent? = null,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    statusStyle: ActionStatusIndicatorStyle = ActionStatusIndicatorStyle.INLINE,
    feedbackColors: ActionFeedbackColors? = null,
    showPercentage: Boolean = true,
    indicatorSize: Dp = 24.dp,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = "Cancel",
) {
    when (presentation) {
        ActionFeedbackMenuPresentation.STANDARD -> ActionMenuItem(
            node = node,
            onClick = onClick,
            modifier = modifier,
            ancestorsEnabled = ancestorsEnabled,
            surface = surface,
            iconContent = iconContent,
        )
        ActionFeedbackMenuPresentation.STATUS -> {
            requireNotNull(status) { "STATUS presentation requires an explicit host-published status" }
            ActionStatusItem(
                node = node,
                status = status,
                onClick = onClick,
                modifier = modifier,
                ancestorsEnabled = ancestorsEnabled,
                surface = surface,
                iconContent = iconContent,
                statusStyle = statusStyle,
                feedbackColors = feedbackColors,
            )
        }
        ActionFeedbackMenuPresentation.PROGRESS -> {
            require(node.state.loading || node.state.progress != null) {
                "PROGRESS presentation requires loading or determinate progress in ActionState"
            }
            ActionProgressItem(
                node = node,
                onClick = onClick,
                modifier = modifier,
                ancestorsEnabled = ancestorsEnabled,
                surface = surface,
                iconContent = iconContent,
                progressStyle = progressStyle,
                feedbackStatus = status ?: ActionFeedbackStatus.RUNNING,
                feedbackColors = feedbackColors,
                showPercentage = showPercentage,
                indicatorSize = indicatorSize,
                onCancel = onCancel,
                cancelLabel = cancelLabel,
            )
        }
    }
}
