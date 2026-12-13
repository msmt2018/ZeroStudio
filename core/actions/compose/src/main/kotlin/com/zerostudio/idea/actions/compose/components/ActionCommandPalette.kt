package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.Locale

private data class PaletteAction(
    val node: ResolvedActionTreeNode.Action,
    val state: ActionState,
    val order: Int,
)

/**
 * Searchable command surface backed exclusively by the resolved tree snapshot.
 * Search is local, deterministic and bounded by the already-resolved tree; it never queries
 * feature handlers or performs blocking work on the composition thread.
 */
@Composable
fun ActionCommandPalette(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    maxResults: Int = 200,
    searchLabel: String = "Search actions",
    clearLabel: String = "Clear",
    emptyMessage: String = "No matching actions",
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    require(maxResults in 1..5_000) { "Command palette maxResults must be between 1 and 5000" }
    require(searchLabel.isNotBlank()) { "Command palette search label cannot be blank" }
    require(clearLabel.isNotBlank()) { "Command palette clear label cannot be blank" }
    require(emptyMessage.isNotBlank()) { "Command palette empty message cannot be blank" }
    if (!expanded) return

    var query by remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
    ) {
        mutableStateOf("")
    }
    val focusRequester = remember { FocusRequester() }
    val actions = remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
    ) {
        collectPaletteActions(snapshot.nodes)
            .filter {
                ActionSurface.COMMAND_PALETTE in it.node.definition.surfaces &&
                    it.node.definition.supportsCommandPalette
            }
            .sortedWith(
                compareByDescending<PaletteAction> { it.node.definition.priority }
                    .thenBy { it.order }
                    .thenBy { it.node.definition.id.value },
            )
    }
    val normalizedQuery = query.trim().lowercase(Locale.ROOT)
    val filtered = remember(actions, normalizedQuery, maxResults) {
        val matching = if (normalizedQuery.isEmpty()) {
            actions.asSequence()
        } else {
            val terms = normalizedQuery.split(Regex("\\s+")).filter(String::isNotBlank)
            actions.asSequence().filter { entry ->
                val definition = entry.node.definition
                val searchable = buildString {
                    append(definition.title).append(' ')
                    append(definition.subtitle.orEmpty()).append(' ')
                    append(definition.description.orEmpty()).append(' ')
                    append(definition.keywords.joinToString(" "))
                }.lowercase(Locale.ROOT)
                terms.all { term -> searchable.contains(term) }
            }
        }
        matching.take(maxResults).toList()
    }

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (header != null) header()
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    label = { Text(searchLabel) },
                    singleLine = true,
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            TextButton(onClick = { query = "" }) { Text(clearLabel) }
                        }
                    },
                )
                LaunchedEffect(Unit) { focusRequester.requestFocus() }

                if (filtered.isEmpty()) {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn {
                        items(
                            items = filtered,
                            key = { it.node.definition.id.value },
                        ) { entry ->
                            ActionListItem(
                                definition = entry.node.definition,
                                state = entry.state,
                                onClick = {
                                    onAction(entry.node)
                                    onDismissRequest()
                                },
                                surface = ActionSurface.COMMAND_PALETTE,
                                iconContent = iconContent,
                            )
                        }
                    }
                }
                if (footer != null) footer()
            }
        }
    }
}

private fun collectPaletteActions(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
): List<PaletteAction> = buildList {
    nodes.forEachIndexed { index, node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) {
                    val state = if (ancestorsEnabled) node.state else node.state.copy(
                        enabled = false,
                        disabledReason = node.state.disabledReason ?: "Parent action group is disabled",
                    )
                    add(PaletteAction(node, state, index))
                }
            }
            is ResolvedActionTreeNode.Group ->
                addAll(collectPaletteActions(node.children, ancestorsEnabled && node.enabled))
            is ResolvedActionTreeNode.Submenu ->
                addAll(collectPaletteActions(node.children, ancestorsEnabled && node.enabled))
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
}
