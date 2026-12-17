package com.zerostudio.idea.actions.compose.templates.forms

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import com.zerostudio.idea.actions.compose.components.ActionDestructiveConfirmationDialog

/** Canonical view.confirmation.destructive template; all operation and dialog state is host-owned. */
@Composable
fun DestructiveConfirmationTemplate(
    visible: Boolean,
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmLabel: String = "Delete",
    cancelLabel: String = "Cancel",
    riskSummary: String? = null,
    confirmationPhrase: String? = null,
    confirmationInput: String = "",
    onConfirmationInputChange: (String) -> Unit = {},
    isConfirmEnabled: Boolean = true,
    isBusy: Boolean = false,
    busyMessage: String? = null,
    errorMessage: String? = null,
    properties: DialogProperties = DialogProperties(),
    detailsContent: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    ActionDestructiveConfirmationDialog(
        visible = visible,
        title = title,
        message = message,
        onConfirm = onConfirm,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        confirmLabel = confirmLabel,
        cancelLabel = cancelLabel,
        riskSummary = riskSummary,
        confirmationPhrase = confirmationPhrase,
        confirmationInput = confirmationInput,
        onConfirmationInputChange = onConfirmationInputChange,
        isConfirmEnabled = isConfirmEnabled,
        isBusy = isBusy,
        busyMessage = busyMessage,
        errorMessage = errorMessage,
        properties = properties,
        detailsContent = detailsContent,
        footer = footer,
    )
}
