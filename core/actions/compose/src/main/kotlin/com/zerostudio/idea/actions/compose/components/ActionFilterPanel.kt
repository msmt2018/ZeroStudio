package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

data class ActionFilterFacet(
    val id: String,
    val label: String,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val onSelectionChange: (Boolean) -> Unit,
) {
    init { require(id.isNotBlank() && label.isNotBlank()) }
}

/**
 * Controlled filter surface. Query draft/commit, criteria persistence and result computation are
 * owned by the host; this renderer emits only explicit query/facet/reset intents.
 */
@Composable
fun ActionFilterPanel(
    title: String,
    query: String,
    onQueryChange: (String) -> Unit,
    facets: List<ActionFilterFacet>,
    modifier: Modifier = Modifier,
    queryLabel: String = "Search",
    applyLabel: String = "Apply",
    resetLabel: String = "Reset",
    resultCountLabel: String? = null,
    onApply: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    advancedFilters: (@Composable () -> Unit)? = null,
    queryEnabled: Boolean = true,
) {
    require(title.isNotBlank() && queryLabel.isNotBlank() && applyLabel.isNotBlank() && resetLabel.isNotBlank())
    require(resultCountLabel == null || resultCountLabel.isNotBlank())
    require(facets.map(ActionFilterFacet::id).distinct().size == facets.size) {
        "Filter facet IDs must be unique"
    }
    require(facets.all { it.selected || !it.selected }) // State is explicit; callbacks own transitions.
    require(onApply != null || applyLabel.isBlank()) { "Apply label requires an apply callback" }
    require(onReset != null || resetLabel.isBlank()) { "Reset label requires a reset callback" }

    Column(modifier.fillMaxWidth().then(modifier), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        header?.invoke()
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(queryLabel) },
            enabled = queryEnabled,
            singleLine = true,
        )
        if (facets.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                facets.forEach { facet ->
                    FilterChip(
                        selected = facet.selected,
                        onClick = { if (facet.enabled) facet.onSelectionChange(!facet.selected) },
                        enabled = facet.enabled,
                        label = { Text(facet.label) },
                    )
                }
            }
        }
        advancedFilters?.invoke()
        resultCountLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically) {
            if (onReset != null) OutlinedButton(onClick = onReset) { Text(resetLabel) }
            if (onApply != null) Button(onClick = onApply) { Text(applyLabel) }
        }
        footer?.invoke()
    }
}
