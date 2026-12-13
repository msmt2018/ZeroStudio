package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Stable, semantically grouped property rows projected from the host's immutable inspector state. */
data class ActionPropertyInspectorGroup(
    val id: String,
    val title: String,
    val supportingText: String? = null,
    val properties: List<ActionPropertyInspectorItem>,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(properties.map(ActionPropertyInspectorItem::id).distinct().size == properties.size) {
            "Property IDs must be unique within a group"
        }
    }
}

/**
 * Property projection contract. The value/status strings are host-localized and already formatted.
 * The editor slot is the only control surface; the component does not own property values,
 * validation, persistence, type conversion or mutation.
 */
data class ActionPropertyInspectorItem(
    val id: String,
    val label: String,
    val value: String? = null,
    val supportingText: String? = null,
    val statusLabel: String? = null,
    val validationMessage: String? = null,
    val enabled: Boolean = true,
    val readOnly: Boolean = false,
    val onActivate: (() -> Unit)? = null,
    val editor: (@Composable (enabled: Boolean) -> Unit)? = null,
) {
    init {
        require(id.isNotBlank() && label.isNotBlank())
        require(value == null || value.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(statusLabel == null || statusLabel.isNotBlank())
        require(validationMessage == null || validationMessage.isNotBlank())
        require(!readOnly || onActivate == null) {
            "Read-only property rows cannot expose activation callbacks"
        }
        require(editor == null || value == null) {
            "Editor slots and display values are mutually exclusive"
        }
    }
}

/** Virtualized Material 3 properties inspector with explicit host-owned controls. */
@Composable
fun ActionPropertiesInspector(
    title: String,
    groups: List<ActionPropertyInspectorGroup>,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    emptyLabel: String = "No properties available",
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(16.dp),
) {
    require(title.isNotBlank())
    require(supportingText == null || supportingText.isNotBlank())
    require(emptyLabel.isNotBlank())
    require(groups.map(ActionPropertyInspectorGroup::id).distinct().size == groups.size) {
        "Property group IDs must be unique"
    }
    val allIds = groups.flatMap { it.properties.map(ActionPropertyInspectorItem::id) }
    require(allIds.distinct().size == allIds.size) { "Property IDs must be unique across groups" }

    Column(modifier.fillMaxWidth()) {
        header?.invoke()
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "properties-inspector-title") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() })
                    supportingText?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (groups.isEmpty()) {
                item(key = "properties-inspector-empty") {
                    Text(emptyLabel, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else groups.forEach { group ->
                item(key = "property-group:" + group.id) {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(group.title, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() })
                        group.supportingText?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (group.properties.isEmpty()) {
                    item(key = "property-group-empty:" + group.id) {
                        Text(emptyLabel, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else items(group.properties, key = { "property:" + group.id + ":" + it.id }) { property ->
                    PropertyInspectorRow(property)
                }
            }
        }
        footer?.invoke()
    }
}

@Composable
private fun PropertyInspectorRow(property: ActionPropertyInspectorItem) {
    val clickable = property.onActivate != null && property.enabled && !property.readOnly
    Surface(
        modifier = Modifier.fillMaxWidth().then(
            if (property.onActivate != null) Modifier.clickable(
                enabled = clickable, role = Role.Button, onClick = property.onActivate,
            ) else Modifier,
        ),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(property.label, style = MaterialTheme.typography.titleSmall)
                property.value?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium,
                        color = if (property.enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                property.supportingText?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                property.validationMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
            property.statusLabel?.let {
                Spacer(Modifier.width(8.dp))
                Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer) { Text(it) }
            }
            property.editor?.let { editor ->
                Spacer(Modifier.width(12.dp))
                editor(property.enabled && !property.readOnly)
            }
        }
    }
}
