package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class ActionRecentItem(
    val id: String,
    val title: String,
    val section: String = "Recent",
    val supportingText: String? = null,
    val timestampLabel: String? = null,
    val pinned: Boolean = false,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank() && section.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(timestampLabel == null || timestampLabel.isNotBlank())
    }
}

/** Host-projected recent destinations/files/commands with explicit user intents. */
@Composable
fun ActionRecentItems(
    items: List<ActionRecentItem>,
    onOpen: (ActionRecentItem) -> Unit,
    modifier: Modifier = Modifier,
    query: String = "",
    onQueryChange: ((String) -> Unit)? = null,
    onPinChange: ((ActionRecentItem, Boolean) -> Unit)? = null,
    onRemove: ((ActionRecentItem) -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    emptyLabel: String = "No recent items",
) {
    require(items.map { it.id }.distinct().size == items.size) { "Recent item IDs must be unique" }
    require(query.length <= 512)
    val filtered = remember(items, query) {
        if (query.isBlank()) items else items.filter {
            it.title.contains(query, true) || it.supportingText?.contains(query, true) == true ||
                it.section.contains(query, true)
        }
    }
    val sections = remember(filtered) { filtered.groupBy { it.section } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onQueryChange != null) TextField(
                value = query, onValueChange = onQueryChange, modifier = Modifier.weight(1f),
                singleLine = true, placeholder = { Text("Search recent items") },
            )
            if (onClear != null) TextButton(onClick = onClear, enabled = items.isNotEmpty()) { Text("Clear all") }
        }
        if (filtered.isEmpty()) {
            Text(emptyLabel, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        } else {
            LazyColumn {
                sections.forEach { (section, entries) ->
                    item(key = "section:" + section) {
                        Text(
                            section, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    items(entries, key = { it.id }) { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surface,
                            onClick = { if (item.enabled) onOpen(item) },
                            enabled = item.enabled,
                        ) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.bodyLarge)
                                    item.supportingText?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    item.timestampLabel?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (onPinChange != null) TextButton(
                                    onClick = { onPinChange(item, !item.pinned) }, enabled = item.enabled,
                                ) { Text(if (item.pinned) "Unpin" else "Pin") }
                                if (onRemove != null) TextButton(
                                    onClick = { onRemove(item) }, enabled = item.enabled,
                                ) { Text("Remove") }
                            }
                        }
                    }
                }
            }
        }
    }
}
