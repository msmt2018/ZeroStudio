package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import java.util.Collections

/** Immutable selectable row metadata. Selection itself is always published by the host. */
data class ActionSelectionItem(
    val id: String,
    val title: String,
    val supportingText: String? = null,
    val metadataLabel: String? = null,
    val enabled: Boolean = true,
    val selectable: Boolean = true,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank()) {
            "Selection item identity and title cannot be blank"
        }
        require(supportingText == null || supportingText.isNotBlank())
        require(metadataLabel == null || metadataLabel.isNotBlank())
    }
}

/** A stable group with defensive ownership of its item list. */
class ActionSelectionGroup(
    val id: String,
    val title: String,
    val supportingText: String? = null,
    items: Collection<ActionSelectionItem>,
) {
    val items: List<ActionSelectionItem> =
        Collections.unmodifiableList(items.toList())

    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(this.items.map(ActionSelectionItem::id).distinct().size == this.items.size) {
            "Selection item IDs must be unique within a group"
        }
    }
}

/**
 * Virtualized, host-controlled multi-selection manager.
 *
 * The renderer never mutates selection, creates batch transactions or invokes business handlers.
 * Bulk operations apply only to currently displayed selectable rows; selected IDs outside the
 * displayed projection are preserved by select-visible and invert-visible operations. Clear
 * selection intentionally clears the complete host selection, including IDs outside the projection.
 */
@Composable
fun ActionSelectionManager(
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
    require(title.isNotBlank())
    require(supportingText == null || supportingText.isNotBlank())
    require(selectVisibleLabel.isNotBlank() && invertVisibleLabel.isNotBlank())
    require(clearSelectionLabel.isNotBlank() && emptyLabel.isNotBlank())
    require(maxSelection == null || maxSelection > 0) {
        "maxSelection must be positive when supplied"
    }
    require(selectedIds.none(String::isBlank)) { "Selected item IDs cannot be blank" }
    require(groups.map(ActionSelectionGroup::id).distinct().size == groups.size) {
        "Selection group IDs must be unique"
    }

    val allItems = remember(groups) { groups.flatMap(ActionSelectionGroup::items) }
    require(allItems.map(ActionSelectionItem::id).distinct().size == allItems.size) {
        "Selection item IDs must be unique across groups"
    }

    val selection = remember(selectedIds) { LinkedHashSet(selectedIds) }
    require(maxSelection == null || selection.size <= maxSelection) {
        "The host selection exceeds maxSelection"
    }
    val selectedLabel = selectedCountLabel(selection.size)
    require(selectedLabel.isNotBlank()) { "Selected count label cannot be blank" }
    val selectableIds = remember(allItems) {
        allItems.filter { it.enabled && it.selectable }.map(ActionSelectionItem::id)
    }
    val selectedVisibleCount = selectableIds.count(selection::contains)
    val selectAllState = when {
        selectableIds.isEmpty() || selectedVisibleCount == 0 -> ToggleableState.Off
        selectedVisibleCount == selectableIds.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }

    fun publish(next: Collection<String>) {
        val normalized = LinkedHashSet(next)
        if (normalized != selection) {
            onSelectionChange(Collections.unmodifiableSet(normalized))
        }
    }

    fun selectVisible() {
        val next = LinkedHashSet(selection)
        selectableIds.forEach { id ->
            if (id !in next && (maxSelection == null || next.size < maxSelection)) {
                next += id
            }
        }
        publish(next)
    }

    fun toggleVisibleSelection() {
        val next = LinkedHashSet(selection)
        if (selectedVisibleCount == selectableIds.size) {
            next.removeAll(selectableIds.toSet())
        } else {
            selectableIds.forEach { id ->
                if (id !in next && (maxSelection == null || next.size < maxSelection)) {
                    next += id
                }
            }
        }
        publish(next)
    }

    fun invertVisible() {
        val next = LinkedHashSet(selection)
        selectableIds.forEach { id ->
            if (!next.remove(id) && (maxSelection == null || next.size < maxSelection)) {
                next += id
            }
        }
        publish(next)
    }

    fun toggleItem(item: ActionSelectionItem, checked: Boolean) {
        if (!item.enabled || !item.selectable) return
        val next = LinkedHashSet(selection)
        if (checked) {
            if (maxSelection == null || next.size < maxSelection) next += item.id
        } else {
            next -= item.id
        }
        publish(next)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        header?.invoke()
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            supportingText?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TriStateCheckbox(
                modifier = Modifier.semantics {
                    contentDescription = selectVisibleLabel
                    stateDescription = selectedCountLabel(selectedVisibleCount)
                },
                state = selectAllState,
                onClick = if (selectableIds.isEmpty()) null else ::toggleVisibleSelection,
            )
            Text(
                selectedLabel,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            if (selectableIds.isNotEmpty()) {
                TextButton(onClick = ::selectVisible) { Text(selectVisibleLabel) }
                TextButton(onClick = ::invertVisible) { Text(invertVisibleLabel) }
            }
            if (selection.isNotEmpty()) {
                TextButton(onClick = { publish(emptySet()) }) { Text(clearSelectionLabel) }
            }
        }
        if (selection.isNotEmpty()) selectionActions?.invoke(selection.size)

        if (allItems.isEmpty()) {
            Text(
                emptyLabel,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                groups.forEach { group ->
                    if (group.items.isNotEmpty()) {
                        item(key = "selection-group:" + group.id) {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(
                                    group.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.semantics { heading() },
                                )
                                group.supportingText?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(group.items, key = { "selection-item:" + it.id }) { item ->
                            val checked = item.id in selection
                            val canAdd = checked || maxSelection == null || selection.size < maxSelection
                            val rowEnabled = item.enabled && item.selectable && canAdd
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = checked,
                                        enabled = rowEnabled,
                                        role = Role.Checkbox,
                                        onValueChange = { toggleItem(item, it) },
                                    ),
                                color = if (checked) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(
                                        horizontal = 12.dp,
                                        vertical = 8.dp,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = null,
                                        enabled = rowEnabled,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = if (rowEnabled) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                        )
                                        item.supportingText?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    item.metadataLabel?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        footer?.invoke()
    }
}
