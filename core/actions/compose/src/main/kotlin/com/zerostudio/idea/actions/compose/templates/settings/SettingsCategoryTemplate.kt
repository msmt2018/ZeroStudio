package com.zerostudio.idea.actions.compose.templates.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionSettingsCategory
import com.zerostudio.idea.actions.compose.components.ActionSettingsCategoryLayout
import com.zerostudio.idea.actions.compose.components.ActionSettingsEntry

/** Canonical view.settings.category template; all selected identity and preference state is host-owned. */
@Composable
fun SettingsCategoryTemplate(
    categories: List<ActionSettingsCategory>, selectedCategoryId: String,
    entries: List<ActionSettingsEntry>, onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier, layout: ActionSettingsCategoryLayout = ActionSettingsCategoryLayout.TWO_PANE,
    categoryPaneWidth: Dp = 240.dp, title: String = "Settings",
    emptyEntriesLabel: String = "No settings in this category",
    header: (@Composable () -> Unit)? = null, footer: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
) {
    ActionSettingsCategory(categories, selectedCategoryId, entries, onCategorySelected, modifier,
        layout, categoryPaneWidth, title, emptyEntriesLabel, header, footer, contentPadding)
}
