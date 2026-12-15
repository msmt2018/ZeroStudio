package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionMessageCard
import com.zerostudio.idea.actions.compose.components.ActionMessageStyle
import com.zerostudio.idea.actions.core.result.ActionMessage

@Composable
fun ActionMessageTemplate(
    message: ActionMessage,
    modifier: Modifier = Modifier,
    title: String? = null,
    style: ActionMessageStyle = ActionMessageStyle.BANNER,
    feedbackColors: ActionFeedbackColors? = null,
    dismissLabel: String = "Dismiss",
    onDismiss: (() -> Unit)? = null,
    actionContent: (@Composable () -> Unit)? = null,
) {
    ActionMessageCard(
        message = message, modifier = modifier, title = title, style = style,
        colors = feedbackColors, dismissLabel = dismissLabel, onDismiss = onDismiss,
        actionContent = actionContent,
    )
}
