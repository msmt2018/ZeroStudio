package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class ActionSettingsCategory(
    val id: String, val title: String, val supportingText: String? = null,
    val badge: String? = null, val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(badge == null || badge.isNotBlank())
    }
}

data class ActionSettingsEntry(
    val id: String, val title: String, val supportingText: String? = null,
    val enabled: Boolean = true, val statusLabel: String? = null,
    val validationMessage: String? = null, val onClick: (() -> Unit)? = null,
    val control: (@Composable (enabled: Boolean) -> Unit)? = null,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(statusLabel == null || statusLabel.isNotBlank())
        require(validationMessage == null || validationMessage.isNotBlank())
        require(onClick != null || control != null) {
            "Settings entry must expose an interaction callback or control slot"
        }
    }
}

enum class ActionSettingsCategoryLayout { TWO_PANE, SINGLE_PANE }

/** Host-controlled category navigation with a virtualized settings list and composable control slots. */
@Composable
fun ActionSettingsCategory(
    categories: List<ActionSettingsCategory>,
    selectedCategoryId: String,
    entries: List<ActionSettingsEntry>,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    layout: ActionSettingsCategoryLayout = ActionSettingsCategoryLayout.TWO_PANE,
    categoryPaneWidth: Dp = 240.dp,
    title: String = "Settings",
    emptyEntriesLabel: String = "No settings in this category",
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
) {
    require(categories.isNotEmpty())
    require(categories.map { it.id }.distinct().size == categories.size)
    require(selectedCategoryId in categories.map { it.id })
    require(categories.first { it.id == selectedCategoryId }.enabled)
    require(entries.map { it.id }.distinct().size == entries.size)
    require(categoryPaneWidth.value.isFinite() && categoryPaneWidth >= 160.dp)
    require(title.isNotBlank() && emptyEntriesLabel.isNotBlank())

    val selected = categories.first { it.id == selectedCategoryId }
    Column(modifier.fillMaxWidth()) {
        header?.invoke()
        when (layout) {
            ActionSettingsCategoryLayout.TWO_PANE -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                LazyColumn(
                    Modifier.width(categoryPaneWidth),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item(key = "settings-categories-heading") {
                        Text(title, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() })
                    }
                    items(categories, key = { it.id }) { category ->
                        CategoryNavigationItem(category, category.id == selectedCategoryId, onCategorySelected)
                    }
                }
                VerticalDivider()
                SettingsEntries(selected, entries, emptyEntriesLabel, contentPadding, Modifier.weight(1f))
            }
            ActionSettingsCategoryLayout.SINGLE_PANE -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(8.dp)) {
                    items(categories, key = { it.id }) { category ->
                        FilterChip(
                            selected = category.id == selectedCategoryId,
                            onClick = { if (category.enabled) onCategorySelected(category.id) },
                            enabled = category.enabled,
                            label = { Text(category.title) },
                        )
                    }
                }
                SettingsEntries(selected, entries, emptyEntriesLabel, contentPadding)
            }
        }
        footer?.invoke()
    }
}

@Composable
private fun CategoryNavigationItem(
    category: ActionSettingsCategory, selected: Boolean, onSelected: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected; role = Role.Tab }
            .clickable(enabled = category.enabled) { if (!selected) onSelected(category.id) },
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(category.title, style = MaterialTheme.typography.titleSmall)
                category.supportingText?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            category.badge?.let { Badge { Text(it) } }
        }
    }
}

@Composable
private fun SettingsEntries(
    category: ActionSettingsCategory, entries: List<ActionSettingsEntry>, emptyLabel: String,
    padding: PaddingValues, modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "category-" + category.id + "-heading") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(category.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                category.supportingText?.let { Text(it, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (entries.isEmpty()) item(key = "category-" + category.id + "-empty") {
            Text(emptyLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else items(entries, key = { it.id }) { SettingsEntryRow(it) }
    }
}

@Composable
private fun SettingsEntryRow(entry: ActionSettingsEntry) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).then(if (entry.onClick != null) Modifier.clickable(
                enabled = entry.enabled, role = Role.Button, onClick = entry.onClick) else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleSmall)
                entry.supportingText?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
                entry.validationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error) }
                entry.statusLabel?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary) }
            }
            entry.control?.let { control -> Spacer(Modifier.width(12.dp)); control(entry.enabled) }
        }
    }
}
