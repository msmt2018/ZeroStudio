package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionPropertiesInspector
import com.zerostudio.idea.actions.compose.components.ActionPropertyInspectorGroup

/** Canonical view.inspector.properties template; values, editor state and mutations stay host-owned. */
@Composable
fun PropertiesInspectorTemplate(
    title: String,
    groups: List<ActionPropertyInspectorGroup>,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    emptyLabel: String = "No properties available",
    contentPadding: PaddingValues = PaddingValues(16.dp),
) {
    ActionPropertiesInspector(
        title = title, groups = groups, modifier = modifier, supportingText = supportingText,
        header = header, footer = footer, emptyLabel = emptyLabel, contentPadding = contentPadding,
    )
}
