package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Collections

enum class ActionFormStyle { INLINE, CARD, OUTLINED_CARD }

class ActionFormField(
    val id: String,
    val label: String,
    val supportingText: String? = null,
    val required: Boolean = false,
    val enabled: Boolean = true,
    val validationMessage: String? = null,
    val content: @Composable (enabled: Boolean) -> Unit,
) {
    init {
        require(id.isNotBlank() && label.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(validationMessage == null || validationMessage.isNotBlank())
    }
}

class ActionFormSection(
    val id: String,
    val title: String,
    val supportingText: String? = null,
    fields: List<ActionFormField>,
) {
    val fields: List<ActionFormField> = Collections.unmodifiableList(fields.toList())
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(this.fields.map(ActionFormField::id).distinct().size == this.fields.size)
    }
}

/**
 * Controlled Material 3 form renderer. Field values, validation, focus/IME policy, submission,
 * cancellation, persistence and result publication remain host-owned. Progress never implies success.
 */
@Composable
fun ActionForm(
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
    require(title.isNotBlank() && submitLabel.isNotBlank() && cancelLabel.isNotBlank())
    require(supportingText == null || supportingText.isNotBlank())
    require(submissionStatusText == null || submissionStatusText.isNotBlank())
    require(formErrorMessage == null || formErrorMessage.isNotBlank())
    require(emptyFieldsLabel.isNotBlank())
    require(submissionProgress == null || (submissionProgress.isFinite() && submissionProgress in 0f..1f))
    require(isSubmitting || submissionProgress == null)
    require(isSubmitting || submissionStatusText == null)
    require(onCancelSubmission == null || isSubmitting)

    val sectionIds = sections.map(ActionFormSection::id)
    require(sectionIds.distinct().size == sectionIds.size) { "Form section IDs must be unique" }
    val fieldIds = sections.flatMap { it.fields.map(ActionFormField::id) }
    require(fieldIds.distinct().size == fieldIds.size) { "Form field IDs must be unique across sections" }

    val containerColor = when (style) {
        ActionFormStyle.INLINE -> MaterialTheme.colorScheme.surface
        ActionFormStyle.CARD -> MaterialTheme.colorScheme.surfaceContainerLow
        ActionFormStyle.OUTLINED_CARD -> MaterialTheme.colorScheme.surface
    }
    val border = if (style == ActionFormStyle.OUTLINED_CARD)
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null

    Surface(modifier, color = containerColor, contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large, border = border) {
        Column(Modifier.fillMaxWidth().padding(if (style == ActionFormStyle.INLINE) 0.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header?.invoke()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() })
                supportingText?.let { Text(it, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (sections.isEmpty()) item(key = "form-empty") {
                    Text(emptyFieldsLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else sections.forEach { section ->
                    item(key = "form-section:" + section.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(section.title, style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() })
                            section.supportingText?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    items(section.fields, key = { "form-field:" + section.id + ":" + it.id }) {
                        FormFieldContent(it, formEnabled)
                    }
                }
            }
            formErrorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (isSubmitting) ActionProgressIndicator(
                progress = submissionProgress, label = submissionStatusText, style = progressStyle,
                status = ActionFeedbackStatus.RUNNING, feedbackColors = feedbackColors, showPercentage = true,
            )
            footer?.invoke()
            if (onSubmit != null || onSecondaryAction != null || onCancelSubmission != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    val cancelAction = if (isSubmitting) onCancelSubmission else onSecondaryAction
                    if (cancelAction != null) OutlinedButton(
                        onClick = cancelAction, enabled = formEnabled, modifier = Modifier.padding(end = 8.dp),
                    ) { Text(cancelLabel) }
                    if (onSubmit != null) Button(
                        onClick = onSubmit, enabled = formEnabled && isValid && !isSubmitting,
                    ) { Text(submitLabel) }
                }
            }
        }
    }
}

@Composable
private fun FormFieldContent(field: ActionFormField, formEnabled: Boolean) {
    val enabled = formEnabled && field.enabled
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(field.label, style = MaterialTheme.typography.titleSmall)
            if (field.required) Text(" *", color = MaterialTheme.colorScheme.error)
        }
        field.supportingText?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        field.content(enabled)
        field.validationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error) }
    }
}
