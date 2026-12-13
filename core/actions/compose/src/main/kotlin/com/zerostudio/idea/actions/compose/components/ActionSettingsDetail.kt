package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

data class ActionSettingsDetailSection(
    val id: String, val title: String, val supportingText: String? = null,
    val entries: List<ActionSettingsEntry>,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(entries.map { it.id }.distinct().size == entries.size)
    }
}

/** Grouped, virtualized Material 3 detail screen. Actual preference widgets and state remain host-provided. */
@Composable
fun ActionSettingsDetail(
    title: String, sections: List<ActionSettingsDetailSection>, modifier: Modifier = Modifier,
    supportingText: String? = null, header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null, contentPadding: PaddingValues = PaddingValues(16.dp),
    emptySectionsLabel: String = "No settings available",
) {
    require(title.isNotBlank())
    require(supportingText == null || supportingText.isNotBlank())
    require(emptySectionsLabel.isNotBlank())
    require(sections.map { it.id }.distinct().size == sections.size)
    val ids = sections.flatMap { it.entries.map(ActionSettingsEntry::id) }
    require(ids.distinct().size == ids.size) { "Settings entry ids must be unique across sections" }

    Column(modifier.fillMaxWidth()) {
        header?.invoke()
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "settings-detail-title") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                    supportingText?.let { Text(it, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (sections.isEmpty()) item(key = "settings-detail-empty") {
                Text(emptySectionsLabel, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else items(sections, key = { it.id }) { SectionContent(it) }
        }
        footer?.invoke()
    }
}

@Composable
private fun SectionContent(section: ActionSettingsDetailSection) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(section.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            section.supportingText?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (section.entries.isEmpty()) {
                Text("No settings in this section", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else section.entries.forEachIndexed { index, entry ->
                DetailEntry(entry)
                if (index < section.entries.lastIndex) HorizontalDivider()
            }
        }
    }
}

@Composable
private fun DetailEntry(entry: ActionSettingsEntry) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f).then(if (entry.onClick != null) Modifier.clickable(
            enabled = entry.enabled, onClick = entry.onClick) else Modifier),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleSmall)
            entry.supportingText?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
            entry.validationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error) }
            entry.statusLabel?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary) }
        }
        entry.control?.let { Spacer(Modifier.width(12.dp)); it() }
    }
}
