package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.semantics.Role
import com.zerostudio.idea.actions.compose.haptics.ActionHapticType
import com.zerostudio.idea.actions.compose.haptics.LocalActionHapticFeedback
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
    val haptics = LocalActionHapticFeedback.current
    val dispatchSelection: (ActionDialogPickerOption, Boolean) -> Unit = { option, checked ->
        val nextSelection = when (mode) {
            ActionDialogPickerMode.SINGLE -> if (checked) setOf(option.id) else selectedIds - option.id
            ActionDialogPickerMode.MULTIPLE -> if (checked) selectedIds + option.id else selectedIds - option.id
        }
        if (nextSelection != selectedIds) {
            val haptic = when (mode) {
                ActionDialogPickerMode.SINGLE -> ActionHapticType.SEGMENT_TICK
                ActionDialogPickerMode.MULTIPLE -> if (checked) {
                    ActionHapticType.TOGGLE_ON
                } else {
                    ActionHapticType.TOGGLE_OFF
                }
            }
            haptics?.perform(haptic)
            onSelectionChange(nextSelection)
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
                LazyColumn(
                    Modifier.fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .then(if (mode == ActionDialogPickerMode.SINGLE) Modifier.selectableGroup() else Modifier),
                ) {
                    if (visibleOptions.isEmpty()) {
                        item(key = "empty") { Text(emptyLabel, Modifier.padding(16.dp)) }
                    } else items(visibleOptions, key = { it.id }) { option ->
                        val selected = option.id in selectedIds
                        val canSelect = option.enabled && (selected || selectedIds.size < maximumSelection)
                        val selectionModifier = when (mode) {
                            ActionDialogPickerMode.SINGLE -> Modifier.selectable(
                                selected = selected,
                                enabled = canSelect,
                                role = Role.RadioButton,
                            ) { checked -> dispatchSelection(option, checked) }
                            ActionDialogPickerMode.MULTIPLE -> Modifier.toggleable(
                                value = selected,
                                enabled = canSelect,
                                role = Role.Checkbox,
                            ) { checked -> dispatchSelection(option, checked) }
                        }
                        ListItem(
                            headlineContent = { Text(option.title) },
                            supportingContent = option.supportingText?.let { text -> ({ Text(text) }) },
                            leadingContent = {
                                if (mode == ActionDialogPickerMode.SINGLE) {
                                    RadioButton(selected, onClick = null, enabled = canSelect)
                                } else {
                                    Checkbox(selected, onCheckedChange = null, enabled = canSelect)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().then(selectionModifier),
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
