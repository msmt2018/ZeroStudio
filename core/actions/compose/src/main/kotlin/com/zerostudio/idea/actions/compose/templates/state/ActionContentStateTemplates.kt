package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionContentStateKind
import com.zerostudio.idea.actions.compose.components.ActionContentStatePanel
import com.zerostudio.idea.actions.compose.components.ActionContentStateStyle
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle

@Composable
fun ActionEmptyStateTemplate(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
) = ActionContentStatePanel(
    kind = ActionContentStateKind.EMPTY,
    title = title,
    modifier = modifier,
    supportingText = supportingText,
    style = style,
    primaryActionLabel = primaryActionLabel,
    onPrimaryAction = onPrimaryAction,
    leadingContent = leadingContent,
    detailsContent = detailsContent,
)

@Composable
fun ActionLoadingStateTemplate(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    progress: Float? = null,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = "Cancel",
    detailsContent: (@Composable () -> Unit)? = null,
) = ActionContentStatePanel(
    kind = ActionContentStateKind.LOADING,
    title = title,
    modifier = modifier,
    supportingText = supportingText,
    progress = progress,
    progressStyle = progressStyle,
    feedbackColors = feedbackColors,
    style = style,
    secondaryActionLabel = if (onCancel == null) null else cancelLabel,
    onSecondaryAction = onCancel,
    detailsContent = detailsContent,
)

@Composable
fun ActionErrorStateTemplate(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    feedbackColors: ActionFeedbackColors? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    retryLabel: String = "Retry",
    onRetry: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
) = ActionContentStatePanel(
    kind = ActionContentStateKind.ERROR,
    title = title,
    modifier = modifier,
    supportingText = supportingText,
    feedbackColors = feedbackColors,
    style = style,
    primaryActionLabel = if (onRetry == null) null else retryLabel,
    onPrimaryAction = onRetry,
    secondaryActionLabel = secondaryActionLabel,
    onSecondaryAction = onSecondaryAction,
    detailsContent = detailsContent,
)

@Composable
fun ActionPermissionStateTemplate(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    feedbackColors: ActionFeedbackColors? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    requestLabel: String = "Grant access",
    onRequestPermission: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
) = ActionContentStatePanel(
    kind = ActionContentStateKind.PERMISSION_REQUIRED,
    title = title,
    modifier = modifier,
    supportingText = supportingText,
    feedbackColors = feedbackColors,
    style = style,
    primaryActionLabel = if (onRequestPermission == null) null else requestLabel,
    onPrimaryAction = onRequestPermission,
    secondaryActionLabel = secondaryActionLabel,
    onSecondaryAction = onSecondaryAction,
    detailsContent = detailsContent,
)

@Composable
fun ActionOfflineStateTemplate(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    feedbackColors: ActionFeedbackColors? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    retryLabel: String = "Try again",
    onRetry: (() -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
) = ActionContentStatePanel(
    kind = ActionContentStateKind.OFFLINE,
    title = title,
    modifier = modifier,
    supportingText = supportingText,
    feedbackColors = feedbackColors,
    style = style,
    primaryActionLabel = if (onRetry == null) null else retryLabel,
    onPrimaryAction = onRetry,
    detailsContent = detailsContent,
)

@Composable
fun ActionReadOnlyStateTemplate(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    feedbackColors: ActionFeedbackColors? = null,
    style: ActionContentStateStyle = ActionContentStateStyle.CARD,
    requestEditLabel: String = "Request edit access",
    onRequestEdit: (() -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
) = ActionContentStatePanel(
    kind = ActionContentStateKind.READ_ONLY,
    title = title,
    modifier = modifier,
    supportingText = supportingText,
    feedbackColors = feedbackColors,
    style = style,
    primaryActionLabel = if (onRequestEdit == null) null else requestEditLabel,
    onPrimaryAction = onRequestEdit,
    detailsContent = detailsContent,
)
