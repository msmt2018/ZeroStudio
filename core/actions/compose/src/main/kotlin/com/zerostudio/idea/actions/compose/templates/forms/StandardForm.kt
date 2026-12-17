package com.zerostudio.idea.actions.compose.templates.forms

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.*

/** Canonical view.form.standard entry point. All field and submission state remains host-owned. */
@Composable
fun StandardForm(
    title: String,
    sections: List<ActionFormSection>,
    onSubmit: (() -> Unit)?,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    submitLabel: String = "Submit",
    cancelLabel: String = "Cancel",
    onSecondaryAction: (() -> Unit)? = null,
    onCancelSubmission: (() -> Unit)? = null,
    formEnabled: Boolean = true,
    isValid: Boolean = true,
    isSubmitting: Boolean = false,
    submissionProgress: Float? = null,
    submissionStatusText: String? = null,
    formErrorMessage: String? = null,
    emptyFieldsLabel: String = "No fields configured",
    style: ActionFormStyle = ActionFormStyle.CARD,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    ActionForm(
        title, sections, onSubmit, modifier, supportingText, submitLabel, cancelLabel,
        onSecondaryAction, onCancelSubmission, formEnabled, isValid, isSubmitting,
        submissionProgress, submissionStatusText, formErrorMessage, emptyFieldsLabel,
        style, progressStyle, feedbackColors, header, footer,
    )
}
