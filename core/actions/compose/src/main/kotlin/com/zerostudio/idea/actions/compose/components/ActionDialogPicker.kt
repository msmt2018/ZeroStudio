package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

enum class ActionDialogPickerMode { SINGLE, MULTIPLE }

data class ActionDialogPickerOption(
    val id: String,
    val title: String,
    val supportingText: String? = null,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank()) { "Picker option id cannot be blank" }
        require(title.isNotBlank()) { "Picker option title cannot be blank" }
        require(supportingText == null || supportingText.isNotBlank())
    }
}

/** Controlled searchable Material3 picker. Selection and commit semantics belong to the host. */
@Composable
fun ActionDialogPicker(
    title: String,
    options: List<ActionDialogPickerOption>,
    selectedIds: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    mode: ActionDialogPickerMode = ActionDialogPickerMode.SINGLE,
    query: String = "",
    onQueryChange: ((String) -> Unit)? = null,
    supportingText: String? = null,
    confirmLabel: String = "Select",
    dismissLabel: String = "Cancel",
    emptyLabel: String = "No matching items",
    maximumSelection: Int = Int.MAX_VALUE,
) {
    require(title.isNotBlank() && confirmLabel.isNotBlank() && dismissLabel.isNotBlank())
    require(query.length <= 512) { "Picker query cannot exceed 512 characters" }
    require(maximumSelection > 0)
    require(options.map { it.id }.distinct().size == options.size) { "Picker option IDs must be unique" }
    require(selectedIds.all { id -> options.any { it.id == id } }) {
        "Selected picker IDs must exist in the option projection"
    }
    require(mode == ActionDialogPickerMode.MULTIPLE || selectedIds.size <= 1) {
        "Single-select picker cannot contain multiple selected IDs"
    }
    require(selectedIds.size <= maximumSelection) { "Selection exceeds maximumSelection" }

    val visibleOptions = remember(options, query) {
        if (query.isBlank()) options else options.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.supportingText?.contains(query, ignoreCase = true) == true
        }
    }
    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismissRequest,
        title = { Text(title) },
        text = {
            Column {
                if (supportingText != null) Text(supportingText, style = MaterialTheme.typography.bodyMedium)
                if (onQueryChange != null) TextField(
                    value = query, onValueChange = onQueryChange, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search") },
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    if (visibleOptions.isEmpty()) {
                        item(key = "empty") { Text(emptyLabel, Modifier.padding(16.dp)) }
                    } else items(visibleOptions, key = { it.id }) { option ->
                        ListItem(
                            headlineContent = { Text(option.title) },
                            supportingContent = option.supportingText?.let { text -> ({ Text(text) }) },
                            leadingContent = {
                                if (mode == ActionDialogPickerMode.SINGLE) {
                                    RadioButton(option.id in selectedIds, onClick = null, enabled = option.enabled)
                                } else {
                                    Checkbox(option.id in selectedIds, onCheckedChange = null, enabled = option.enabled)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().clickable(
                                enabled = option.enabled && (option.id in selectedIds || selectedIds.size < maximumSelection),
                            ) {
                                val next = when (mode) {
                                    ActionDialogPickerMode.SINGLE -> setOf(option.id)
                                    ActionDialogPickerMode.MULTIPLE -> if (option.id in selectedIds) {
                                        selectedIds - option.id
                                    } else selectedIds + option.id
                                }
                                onSelectionChange(next)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = selectedIds.isNotEmpty()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismissRequest) { Text(dismissLabel) } },
    )
}
