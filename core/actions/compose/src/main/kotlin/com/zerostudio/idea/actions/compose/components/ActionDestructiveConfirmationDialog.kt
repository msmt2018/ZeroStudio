package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback
import androidx.compose.ui.window.DialogProperties

/**
 * Destructive confirmation surface with a safe initial focus target and optional exact-phrase
 * challenge. It only emits host intents; it never starts or owns the destructive operation.
 *
 * When [isBusy] is true, confirmation, cancellation, Back and outside dismissal are blocked.
 * The host must publish [isBusy] before starting the operation and close the dialog when its
 * operation lifecycle reaches a terminal state.
 */
@Composable
fun ActionDestructiveConfirmationDialog(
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
    destructiveStatusLabel: String = "Destructive action",
    confirmationInstruction: (String) -> String = { "Type exactly: $it" },
    confirmationInputLabel: String = "Confirmation phrase",
    defaultBusyMessage: String = "Working…",
    detailsContent: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    require(title.isNotBlank() && message.isNotBlank())
    require(confirmLabel.isNotBlank() && cancelLabel.isNotBlank())
    require(destructiveStatusLabel.isNotBlank() && confirmationInputLabel.isNotBlank() && defaultBusyMessage.isNotBlank())
    require(riskSummary == null || riskSummary.isNotBlank())
    require(confirmationPhrase == null || confirmationPhrase.isNotBlank())
    require(busyMessage == null || busyMessage.isNotBlank())
    require(errorMessage == null || errorMessage.isNotBlank())

    val haptics = LocalActionHapticFeedback.current
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(visible, isBusy) {
        if (visible && !isBusy) cancelFocusRequester.requestFocus()
    }

    if (!visible) return

    val phraseMatches = confirmationPhrase == null || confirmationInput == confirmationPhrase
    val confirmEnabled = isConfirmEnabled && !isBusy && phraseMatches
    AlertDialog(
        modifier = modifier,
        onDismissRequest = { if (!isBusy) onDismissRequest() },
        properties = properties,
        title = {
            Text(title, style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActionStatusIndicator(
                        status = ActionFeedbackStatus.WARNING,
                        style = ActionStatusIndicatorStyle.BADGE,
                        label = destructiveStatusLabel,
                    )
                }
                Text(message, style = MaterialTheme.typography.bodyMedium)
                riskSummary?.let {
                    Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
                detailsContent?.invoke()
                if (confirmationPhrase != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            confirmationInstruction(confirmationPhrase),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        OutlinedTextField(
                            value = confirmationInput,
                            onValueChange = onConfirmationInputChange,
                            modifier = Modifier.fillMaxWidth().testTag("destructive-confirmation-input"),
                            enabled = !isBusy,
                            singleLine = true,
                            label = { Text(confirmationInputLabel) },
                            isError = confirmationInput.isNotEmpty() && !phraseMatches,
                        )
                    }
                }
                if (isBusy) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ActionProgressIndicator(
                            progress = null,
                            modifier = Modifier.size(18.dp),
                            style = ActionProgressStyle.CIRCULAR,
                            showPercentage = false,
                            indicatorSize = 18.dp,
                            strokeWidth = 2.dp,
                        )
                        Text(busyMessage ?: defaultBusyMessage, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                footer?.invoke()
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (confirmEnabled) {
                        haptics?.perform(ActionHapticEvent.CONFIRMED_ACTION)
                        onConfirm()
                    }
                },
                enabled = confirmEnabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag("destructive-confirmation-confirm"),
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!isBusy) onDismissRequest() },
                enabled = !isBusy,
                modifier = Modifier
                    .focusRequester(cancelFocusRequester)
                    .testTag("destructive-confirmation-cancel"),
            ) { Text(cancelLabel) }
        },
    )
}
