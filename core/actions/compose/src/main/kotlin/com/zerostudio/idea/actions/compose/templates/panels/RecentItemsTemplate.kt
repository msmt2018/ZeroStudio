package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionRecentItem
import com.zerostudio.idea.actions.compose.components.ActionRecentItems

@Composable
fun RecentItemsTemplate(
    items: List<ActionRecentItem>, onOpen: (ActionRecentItem) -> Unit,
    modifier: Modifier = Modifier, query: String = "", onQueryChange: ((String) -> Unit)? = null,
    onPinChange: ((ActionRecentItem, Boolean) -> Unit)? = null,
    onRemove: ((ActionRecentItem) -> Unit)? = null, onClear: (() -> Unit)? = null,
    emptyLabel: String = "No recent items",
) = ActionRecentItems(items, onOpen, modifier, query, onQueryChange, onPinChange, onRemove, onClear, emptyLabel)
