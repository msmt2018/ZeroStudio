package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionCommandDetailSection
import com.zerostudio.idea.actions.compose.components.ActionCommandDetails
import com.zerostudio.idea.actions.compose.components.ActionCommandExecutionPresentation
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle

/** Canonical view.command.details template; parameter resolution and execution remain host-owned. */
@Composable
fun CommandDetailsTemplate(
    title: String,
    sections: List<ActionCommandDetailSection>,
    execution: ActionCommandExecutionPresentation,
    modifier: Modifier = Modifier,
    description: String? = null,
    emptyLabel: String = "No command details",
    runLabel: String = "Run",
    cancelLabel: String = "Cancel",
    revealSensitiveValues: Boolean = false,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    onRun: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    parametersContent: (@Composable () -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    loadingContent: (@Composable () -> Unit)? = null,
    errorContent: (@Composable () -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    ActionCommandDetails(
        title = title,
        sections = sections,
        execution = execution,
        modifier = modifier,
        description = description,
        emptyLabel = emptyLabel,
        runLabel = runLabel,
        cancelLabel = cancelLabel,
        revealSensitiveValues = revealSensitiveValues,
        progressStyle = progressStyle,
        feedbackColors = feedbackColors,
        onRun = onRun,
        onCancel = onCancel,
        header = header,
        parametersContent = parametersContent,
        emptyContent = emptyContent,
        loadingContent = loadingContent,
        errorContent = errorContent,
        detailsContent = detailsContent,
        footer = footer,
    )
}
