package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.Locale

private const val MAX_COMMAND_PALETTE_QUERY_LENGTH = 512

private data class PaletteAction(
    val node: ResolvedActionTreeNode.Action,
    val state: ActionState,
    val order: Int,
    val groupPath: List<Pair<String, String>>,
    val resultIndex: Int = -1,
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
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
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
    var selectedIndex by remember(snapshot.treeId, snapshot.contextId, snapshot.contextRevision,
        snapshot.treeRevision, snapshot.registryVersion, snapshot.dynamicGroupRegistryVersion) {
        mutableStateOf(0)
    }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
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
    val groupedResults = remember(actions, normalizedQuery, maxResults) {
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
        var resultIndex = 0
        matching.take(maxResults)
            .groupBy(PaletteAction::groupPath)
            .mapValues { (_, entries) ->
                entries.map { entry -> entry.copy(resultIndex = resultIndex++) }
            }
    }
    val filtered = remember(groupedResults) { groupedResults.values.flatten() }
    LaunchedEffect(filtered) {
        selectedIndex = filtered.indexOfFirst { it.state.isInteractable }.takeIf { it >= 0 } ?: 0
    }
    val selectedListIndex = if (filtered.isEmpty()) 0 else paletteLazyIndex(groupedResults, selectedIndex)
    LaunchedEffect(selectedListIndex, filtered.isEmpty()) {
        if (filtered.isNotEmpty()) listState.animateScrollToItem(selectedListIndex)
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
                    onValueChange = {
                        query = it.take(MAX_COMMAND_PALETTE_QUERY_LENGTH)
                        selectedIndex = 0
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionDown -> {
                                    nextInteractableIndex(filtered, selectedIndex, 1)?.let { selectedIndex = it }
                                    filtered.isNotEmpty()
                                }
                                Key.DirectionUp -> {
                                    nextInteractableIndex(filtered, selectedIndex, -1)?.let { selectedIndex = it }
                                    filtered.isNotEmpty()
                                }
                                Key.Enter -> {
                                    filtered.getOrNull(selectedIndex)?.takeIf { it.state.isInteractable }?.let { entry ->
                                        onAction(entry.node)
                                        onDismissRequest()
                                        true
                                    } ?: false
                                }
                                Key.Escape -> {
                                    onDismissRequest()
                                    true
                                }
                                else -> false
                            }
                        },
                    label = { Text(searchLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            filtered.getOrNull(selectedIndex)
                                ?.takeIf { it.state.isInteractable }
                                ?.let { entry ->
                                    onAction(entry.node)
                                    onDismissRequest()
                                }
                        },
                    ),
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            TextButton(onClick = { query = ""; selectedIndex = 0 }) { Text(clearLabel) }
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
                    LazyColumn(state = listState) {
                        groupedResults.forEach { (groupPath, entries) ->
                            if (groupPath.isNotEmpty()) {
                                item(key = "group:" + groupPath.joinToString("/") { it.first }) {
                                    Text(
                                        text = groupPath.last().second,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth().padding(
                                            start = 8.dp,
                                            top = 12.dp,
                                            bottom = 4.dp,
                                        ),
                                    )
                                }
                            }
                            items(
                                items = entries,
                                key = { it.node.definition.id.value },
                            ) { entry ->
                                val focused = entry.resultIndex == selectedIndex
                                ActionListItem(
                                    definition = entry.node.definition,
                                    state = entry.state,
                                    onClick = {
                                        onAction(entry.node)
                                        onDismissRequest()
                                    },
                                    modifier = if (focused) Modifier.border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = MaterialTheme.shapes.medium,
                                    ) else Modifier,
                                    surface = ActionSurface.COMMAND_PALETTE,
                                    iconContent = iconContent,
                                    trailingContent = shortcutLabel?.invoke(entry.node.definition)
                                        ?.takeIf { it.isNotBlank() && !entry.state.loading }
                                        ?.let { shortcut ->
                                            {
                                                Text(
                                                    text = shortcut,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
                if (footer != null) footer()
            }
        }
    }
}

private fun paletteLazyIndex(
    groups: Map<List<Pair<String, String>>, List<PaletteAction>>,
    selectedIndex: Int,
): Int {
    var lazyIndex = 0
    var selectedLazyIndex = 0
    groups.forEach { (groupPath, entries) ->
        if (groupPath.isNotEmpty()) lazyIndex++
        val position = entries.indexOfFirst { it.resultIndex == selectedIndex }
        if (position >= 0) selectedLazyIndex = lazyIndex + position
        lazyIndex += entries.size
    }
    return selectedLazyIndex
}

private fun nextInteractableIndex(
    actions: List<PaletteAction>,
    currentIndex: Int,
    direction: Int,
): Int? {
    if (actions.isEmpty()) return null
    require(direction == -1 || direction == 1)
    for (step in 1..actions.size) {
        val candidate = (currentIndex + direction * step).mod(actions.size)
        if (actions[candidate].state.isInteractable) return candidate
    }
    return null
}

private fun collectPaletteActions(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
    groupPath: List<Pair<String, String>> = emptyList(),
): List<PaletteAction> = buildList {
    nodes.forEachIndexed { index, node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) {
                    val state = if (ancestorsEnabled) node.state else node.state.copy(
                        enabled = false,
                        disabledReason = node.state.disabledReason ?: "Parent action group is disabled",
                    )
                    add(PaletteAction(node, state, index, groupPath))
                }
            }
            is ResolvedActionTreeNode.Group ->
                addAll(collectPaletteActions(
                    node.children,
                    ancestorsEnabled && node.enabled,
                    if (node.title.isNullOrBlank()) groupPath else groupPath + (node.id.value to (node.title?.takeIf(String::isNotBlank) ?: node.id.value)),
                ))
            is ResolvedActionTreeNode.Submenu ->
                addAll(collectPaletteActions(
                    node.children,
                    ancestorsEnabled && node.enabled,
                    groupPath + (node.id.value to (node.title?.takeIf(String::isNotBlank) ?: node.id.value)),
                ))
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
}
