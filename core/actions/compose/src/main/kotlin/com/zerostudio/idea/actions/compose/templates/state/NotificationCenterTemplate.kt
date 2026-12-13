package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionNotificationCenter
import com.zerostudio.idea.actions.compose.components.ActionNotificationCenterStyle
import com.zerostudio.idea.actions.compose.components.ActionNotificationEntry

/**
 * Canonical renderer for `view.message.center`.
 *
 * The host supplies the ordered notification snapshot, unread flags, expansion state and all
 * side-effect callbacks. This template does not subscribe to a message stream or own notification
 * persistence, timeout, dismissal, read-state mutation or navigation.
 */
@Composable
fun NotificationCenterTemplate(
    notifications: List<ActionNotificationEntry>,
    modifier: Modifier = Modifier,
    title: String? = null,
    emptyMessage: String = "No notifications",
    style: ActionNotificationCenterStyle = ActionNotificationCenterStyle.STACKED,
    expanded: Boolean = false,
    maxVisibleItems: Int = 4,
    maxHeight: Dp = 480.dp,
    showMoreLabel: (Int) -> String = { count -> "Show $count more" },
    showLessLabel: String = "Show less",
    dismissLabel: String = "Dismiss",
    feedbackColors: ActionFeedbackColors? = null,
    onDismiss: ((String) -> Unit)? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    actionContent: (@Composable (ActionNotificationEntry) -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    ActionNotificationCenter(
        notifications = notifications,
        modifier = modifier,
        title = title,
        emptyMessage = emptyMessage,
        style = style,
        expanded = expanded,
        maxVisibleItems = maxVisibleItems,
        maxHeight = maxHeight,
        showMoreLabel = showMoreLabel,
        showLessLabel = showLessLabel,
        dismissLabel = dismissLabel,
        feedbackColors = feedbackColors,
        onDismiss = onDismiss,
        onExpandedChange = onExpandedChange,
        actionContent = actionContent,
        emptyContent = emptyContent,
    )
}
