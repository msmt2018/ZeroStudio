package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionSelectionGroup
import com.zerostudio.idea.actions.compose.components.ActionSelectionManager

/** Canonical view.selection.manager template; selection and batch execution remain host-owned. */
@Composable
fun SelectionManagerTemplate(
    title: String,
    groups: List<ActionSelectionGroup>,
    selectedIds: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    selectedCountLabel: (Int) -> String = { "$it selected" },
    selectVisibleLabel: String = "Select visible",
    invertVisibleLabel: String = "Invert visible",
    clearSelectionLabel: String = "Clear selection",
    emptyLabel: String = "No selectable items",
    maxSelection: Int? = null,
    contentPadding: PaddingValues = PaddingValues(vertical = 4.dp),
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    selectionActions: (@Composable (selectedCount: Int) -> Unit)? = null,
) {
    ActionSelectionManager(
        title = title,
        groups = groups,
        selectedIds = selectedIds,
        onSelectionChange = onSelectionChange,
        modifier = modifier,
        supportingText = supportingText,
        selectedCountLabel = selectedCountLabel,
        selectVisibleLabel = selectVisibleLabel,
        invertVisibleLabel = invertVisibleLabel,
        clearSelectionLabel = clearSelectionLabel,
        emptyLabel = emptyLabel,
        maxSelection = maxSelection,
        contentPadding = contentPadding,
        header = header,
        footer = footer,
        selectionActions = selectionActions,
    )
}
