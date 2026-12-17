package com.zerostudio.idea.actions.compose.templates.forms

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionDialogPicker
import com.zerostudio.idea.actions.compose.components.ActionDialogPickerMode
import com.zerostudio.idea.actions.compose.components.ActionDialogPickerOption

@Composable
fun DialogPickerTemplate(
    title: String, options: List<ActionDialogPickerOption>, selectedIds: Set<String>,
    onSelectionChange: (Set<String>) -> Unit, onConfirm: () -> Unit, onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier, mode: ActionDialogPickerMode = ActionDialogPickerMode.SINGLE,
    query: String = "", onQueryChange: ((String) -> Unit)? = null, supportingText: String? = null,
    confirmLabel: String = "Select", dismissLabel: String = "Cancel",
    emptyLabel: String = "No matching items", maximumSelection: Int = Int.MAX_VALUE,
) = ActionDialogPicker(title, options, selectedIds, onSelectionChange, onConfirm, onDismissRequest,
    modifier, mode, query, onQueryChange, supportingText, confirmLabel, dismissLabel, emptyLabel, maximumSelection)
