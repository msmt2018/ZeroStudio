package com.zerostudio.idea.actions.compose.templates.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionSettingsDetailSection
import com.zerostudio.idea.actions.compose.components.ActionSettingsDetail

/** Canonical view.settings.detail template for grouped settings and typed host-owned control slots. */
@Composable
fun SettingsDetailTemplate(
    title: String, sections: List<ActionSettingsDetailSection>, modifier: Modifier = Modifier,
    supportingText: String? = null, header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null, contentPadding: PaddingValues = PaddingValues(16.dp),
    emptySectionsLabel: String = "No settings available",
) {
    ActionSettingsDetail(title, sections, modifier, supportingText, header, footer, contentPadding, emptySectionsLabel)
}
