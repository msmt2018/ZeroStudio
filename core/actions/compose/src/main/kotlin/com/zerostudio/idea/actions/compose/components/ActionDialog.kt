package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerostudio.idea.actions.core.result.ConfirmationRequest
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback

/**
 * General Material3 dialog container for action-owned input/detail content.
 * Business state and form validation stay in the host; the dialog owns no long-lived task.
 */
@Composable
fun ActionDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(content = content)
        }
    }
}

/** Standard destructive/non-destructive confirmation renderer for ActionResult requests. */
@Composable
fun ActionConfirmationDialog(
    request: ConfirmationRequest,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    confirmLabel: String = "Confirm",
    dismissLabel: String = "Cancel",
) {
    val haptics = LocalActionHapticFeedback.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(request.title) },
        text = { Text(request.message) },
        confirmButton = {
            TextButton(onClick = {
                haptics?.perform(ActionHapticEvent.CONFIRMED_ACTION)
                onConfirm()
            }) {
                Text(
                    text = confirmLabel,
                    color = if (request.destructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) { Text(dismissLabel) }
        },
    )
}
