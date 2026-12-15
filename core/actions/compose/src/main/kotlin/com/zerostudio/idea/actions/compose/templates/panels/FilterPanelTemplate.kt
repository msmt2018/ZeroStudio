package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionFilterFacet
import com.zerostudio.idea.actions.compose.components.ActionFilterPanel

/** Canonical view.filter.panel template; criteria state and result computation remain host-owned. */
@Composable
fun FilterPanelTemplate(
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
    ActionFilterPanel(
        title = title, query = query, onQueryChange = onQueryChange, facets = facets,
        modifier = modifier, queryLabel = queryLabel, applyLabel = applyLabel, resetLabel = resetLabel,
        resultCountLabel = resultCountLabel, onApply = onApply, onReset = onReset,
        header = header, footer = footer, advancedFilters = advancedFilters, queryEnabled = queryEnabled,
    )
}
