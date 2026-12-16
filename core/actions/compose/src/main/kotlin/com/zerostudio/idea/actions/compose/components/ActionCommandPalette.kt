package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.search.AndroidPinyinInitialsProvider
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.search.ActionHistory
import com.zerostudio.idea.actions.core.search.InMemoryActionHistory
import com.zerostudio.idea.actions.core.search.ActionPinyinInitialsProvider
import com.zerostudio.idea.actions.core.search.ActionSearchDocument
import com.zerostudio.idea.actions.core.search.ActionSearchEngine
import com.zerostudio.idea.actions.core.search.ActionSearchFilters
import com.zerostudio.idea.actions.core.search.ActionSearchMatch
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

private data class PaletteAction(
    val node: ResolvedActionTreeNode.Action,
    val categoryPath: List<String>,
    val ancestorsEnabled: Boolean,
) {
    val enabled: Boolean get() = ancestorsEnabled && node.state.isInteractable
    val category: String get() = categoryPath.joinToString(" › ")
}

private data class PaletteResult(
    val action: PaletteAction,
    val match: ActionSearchMatch,
)

/**
 * IDE-style modal command palette over the immutable resolved Action tree.
 *
 * Search, keyboard selection and presentation belong here. The Host remains authoritative for
 * Action execution, successful-use history recording, context capture and navigation. Supply a
 * new [historyRevision] when an external persistent history store publishes changes.
 */
@Composable
fun ActionCommandPalette(
    snapshot: ActionTreeSnapshot,
    history: ActionHistory,
    visible: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    maxResults: Int = 200,
    clearLabel: String = "Clear",
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    historyRevision: Long = 0L,
    pinyinInitialsProvider: ActionPinyinInitialsProvider? = null,
    searchEngine: ActionSearchEngine? = null,
    initialShortcutScope: ShortcutScope? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    title: String = "Command Palette",
    searchPlaceholder: String = "Search commands by name, alias or category",
    emptyLabel: String = "No matching commands",
    closeHint: String = "Esc to close",
    runHint: String = "Enter to run",
    categoryLabel: String = "Category",
    scopeLabel: String = "Shortcut scope",
) {
    require(maxResults in 1..5_000) { "Command palette maxResults must be between 1 and 5000" }
    require(clearLabel.isNotBlank())
    if (!visible) return

    val actions = remember(snapshot) { collectPaletteActions(snapshot.nodes) }
    val documents = remember(actions) {
        actions.map { action ->
            ActionSearchDocument(
                definition = action.node.definition,
                categoryPath = action.categoryPath,
                aliases = action.node.definition.aliases,
                tags = action.node.definition.keywords,
                pinyinInitials = action.node.definition.pinyinInitials,
                scopes = action.node.definition.shortcuts.map { it.scope },
                instanceKey = action.node.id.value,
            )
        }
    }
    val resolvedPinyinProvider = remember(pinyinInitialsProvider) {
        pinyinInitialsProvider ?: AndroidPinyinInitialsProvider()
    }
    val engine = remember(searchEngine, resolvedPinyinProvider) {
        searchEngine ?: ActionSearchEngine(pinyinInitialsProvider = resolvedPinyinProvider)
    }
    val searchIndex = remember(documents, engine) { engine.index(documents) }
    val historySnapshot = remember(history, historyRevision) { history.snapshot() }
    val categories = remember(actions) { actions.map(PaletteAction::category).distinct().sorted() }
    val scopes = remember(documents) {
        documents.flatMap { it.scopes }.distinct().sortedBy { it.toString() }
    }
    val actionByInstanceKey = remember(actions) { actions.associateBy { it.node.id.value } }

    var query by remember(snapshot.treeId) { mutableStateOf("") }
    var selectedCategory by remember(snapshot.treeId) { mutableStateOf<String?>(null) }
    var selectedScope by remember(snapshot.treeId, initialShortcutScope) {
        mutableStateOf(initialShortcutScope)
    }
    var selectedIndex by remember(snapshot.treeId) { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val filters = ActionSearchFilters(
        categoryPath = selectedCategory,
        shortcutScope = selectedScope,
    )
    val matches = remember(query, searchIndex, historySnapshot, filters, engine) {
        engine.search(query, searchIndex, historySnapshot, filters)
    }
    val results = remember(matches, actionByInstanceKey) {
        matches.distinctBy { it.document.definition.id }.take(maxResults).mapNotNull { match ->
            actionByInstanceKey[match.document.instanceKey]?.let { PaletteResult(it, match) }
        }
    }

    LaunchedEffect(visible) {
        if (visible) focusRequester.requestFocus()
    }
    LaunchedEffect(query, selectedCategory, selectedScope, results.size) {
        selectedIndex = results.indexOfFirst { it.action.enabled }.takeIf { it >= 0 } ?: 0
    }
    LaunchedEffect(selectedIndex, results.size) {
        if (results.isNotEmpty()) listState.animateScrollToItem(selectedIndex.coerceIn(0, results.lastIndex))
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 760.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(vertical = 14.dp)
                    .onPaletteKeyEvent(
                        results = results,
                        selectedIndex = selectedIndex,
                        onSelectedIndexChange = { selectedIndex = it },
                        onRun = { result ->
                            if (result.action.enabled) {
                                onAction(result.action.node)
                                onDismissRequest()
                            }
                        },
                        onDismiss = onDismissRequest,
                    ),
            ) {
                header?.invoke(this)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text(closeHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextField(
                    value = query,
                    onValueChange = { query = it.take(256) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .focusRequester(focusRequester)
                        .testTag("action-command-palette-search"),
                    singleLine = true,
                    placeholder = { Text(searchPlaceholder) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            TextButton(onClick = { query = "" }) { Text(clearLabel) }
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                if (categories.isNotEmpty()) {
                    Text(
                        categoryLabel,
                        modifier = Modifier.padding(start = 18.dp, top = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "category.all") {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null },
                                label = { Text("All") },
                            )
                        }
                        items(categories, key = { it }) { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = {
                                    selectedCategory = if (selectedCategory == category) null else category
                                },
                                label = { Text(category, maxLines = 1) },
                            )
                        }
                    }
                }
                if (scopes.isNotEmpty()) {
                    Text(
                        scopeLabel,
                        modifier = Modifier.padding(start = 18.dp, top = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "scope.all") {
                            FilterChip(
                                selected = selectedScope == null,
                                onClick = { selectedScope = null },
                                label = { Text("All scopes") },
                            )
                        }
                        items(scopes, key = { it.toString() }) { scope ->
                            FilterChip(
                                selected = selectedScope == scope,
                                onClick = {
                                    selectedScope = if (selectedScope == scope) null else scope
                                },
                                label = { Text(scopeLabel(scope), maxLines = 1) },
                            )
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                if (results.isEmpty()) {
                    Text(
                        emptyLabel,
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f, fill = false).heightIn(max = 420.dp),
                    ) {
                        items(results, key = { it.action.node.definition.id.value }) { result ->
                            val index = results.indexOf(result)
                            PaletteCommandRow(
                                result = result,
                                selected = index == selectedIndex,
                                iconContent = iconContent,
                                shortcutLabel = shortcutLabel?.invoke(result.action.node.definition)
                                    ?: primaryShortcutLabel(result.action.node.definition.shortcuts.firstOrNull()),
                                onClick = {
                                    if (result.action.enabled) {
                                        onAction(result.action.node)
                                        onDismissRequest()
                                    }
                                },
                            )
                        }
                    }
                }
                HorizontalDivider()
                footer?.invoke(this)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        runHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}


/**
 * Source-compatible overload for the original Command Palette template API.
 * New hosts should pass a shared persistent ActionHistory through the primary overload.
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
    val transientHistory = remember { InMemoryActionHistory() }
    ActionCommandPalette(
        snapshot = snapshot,
        history = transientHistory,
        visible = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        iconContent = iconContent,
        maxResults = maxResults,
        clearLabel = clearLabel,
        searchPlaceholder = searchLabel,
        emptyLabel = emptyMessage,
        header = header,
        footer = footer,
        shortcutLabel = shortcutLabel,
    )
}

@Composable
private fun PaletteCommandRow(
    result: PaletteResult,
    selected: Boolean,
    iconContent: ActionIconContent?,
    shortcutLabel: String?,
    onClick: () -> Unit,
) {
    val node = result.action.node
    val definition = node.definition
    val state = node.state
    val enabled = result.action.enabled
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { this.selected = selected },
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = definition.icon
            if (icon != null && iconContent != null) {
                iconContent.Content(
                    icon = icon,
                    modifier = Modifier.size(24.dp),
                    contentDescription = definition.accessibilityLabel ?: definition.title,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = highlightedTitle(
                        definition.title,
                        result.match.matchedTitleIndices,
                        MaterialTheme.colorScheme.primary,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                val supporting = listOfNotNull(
                    state.subtitle ?: definition.subtitle ?: definition.description,
                    state.disabledReason.takeIf { !enabled },
                ).joinToString(" · ")
                if (supporting.isNotBlank()) {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            shortcutLabel?.takeIf(String::isNotBlank)?.let { label ->
                Spacer(Modifier.width(10.dp))
                ActionBadge(style = ActionBadgeStyle.LABEL, label = label)
            }
        }
    }
}

private fun highlightedTitle(
    title: String,
    indices: Set<Int>,
    highlightColor: Color,
): AnnotatedString = buildAnnotatedString {
    title.forEachIndexed { index, char ->
        if (index in indices) {
            pushStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold))
            append(char)
            pop()
        } else append(char)
    }
}

private fun collectPaletteActions(
    nodes: List<ResolvedActionTreeNode>,
    categoryPath: List<String> = emptyList(),
    ancestorsEnabled: Boolean = true,
): List<PaletteAction> = buildList {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                val definition = node.definition
                if (
                    node.state.visible &&
                    definition.supportsCommandPalette &&
                    ActionSurface.COMMAND_PALETTE in definition.surfaces
                ) {
                    add(
                        PaletteAction(
                            node = node,
                            categoryPath = categoryPath.ifEmpty { listOf("General") },
                            ancestorsEnabled = ancestorsEnabled,
                        ),
                    )
                }
            }
            is ResolvedActionTreeNode.Group -> addAll(
                collectPaletteActions(
                    node.children,
                    categoryPath + listOfNotNull(node.title?.takeIf(String::isNotBlank)),
                    ancestorsEnabled && node.enabled,
                ),
            )
            is ResolvedActionTreeNode.Submenu -> addAll(
                collectPaletteActions(
                    node.children,
                    categoryPath + node.title,
                    ancestorsEnabled && node.enabled,
                ),
            )
            is ResolvedActionTreeNode.Header -> Unit
            is ResolvedActionTreeNode.Separator -> Unit
        }
    }
}

private fun scopeLabel(scope: ShortcutScope): String =
    "${scope.level.name.lowercase()}: ${scope.id}"

private fun primaryShortcutLabel(shortcut: Shortcut?): String? = shortcut?.let { value ->
    value.strokes.joinToString("  ") { stroke ->
        (stroke.modifiers.map(::modifierLabel) + keyLabel(stroke.key)).joinToString("+")
    }
}

private fun modifierLabel(modifier: ShortcutModifier): String = when (modifier) {
    ShortcutModifier.CTRL -> "Ctrl"
    ShortcutModifier.ALT -> "Alt"
    ShortcutModifier.SHIFT -> "Shift"
    ShortcutModifier.META -> "Meta"
    ShortcutModifier.ALT_GRAPH -> "AltGr"
}

private fun keyLabel(key: ShortcutKey): String = when (key) {
    in ShortcutKey.A..ShortcutKey.Z -> key.name
    in ShortcutKey.DIGIT_0..ShortcutKey.DIGIT_9 -> key.name.removePrefix("DIGIT_")
    else -> key.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
}

private fun Modifier.onPaletteKeyEvent(
    results: List<PaletteResult>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    onRun: (PaletteResult) -> Unit,
    onDismiss: () -> Unit,
): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    when (event.key) {
        Key.DirectionDown -> {
            nextInteractableIndex(results, selectedIndex, 1)?.let(onSelectedIndexChange)
            results.isNotEmpty()
        }
        Key.DirectionUp -> {
            nextInteractableIndex(results, selectedIndex, -1)?.let(onSelectedIndexChange)
            results.isNotEmpty()
        }
        Key.Enter -> {
            results.getOrNull(selectedIndex)?.let(onRun)
            results.isNotEmpty()
        }
        Key.Escape -> {
            onDismiss()
            true
        }
        else -> false
    }
}


private fun nextInteractableIndex(
    results: List<PaletteResult>,
    currentIndex: Int,
    direction: Int,
): Int? {
    if (results.isEmpty()) return null
    require(direction == -1 || direction == 1)
    for (step in 1..results.size) {
        val candidate = (currentIndex + direction * step).mod(results.size)
        if (results[candidate].action.enabled) return candidate
    }
    return null
}
