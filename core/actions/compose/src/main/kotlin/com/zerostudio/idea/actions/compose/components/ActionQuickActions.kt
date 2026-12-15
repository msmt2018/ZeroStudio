package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import java.util.Collections

/**
 * Host-owned ordering metadata for the Quick Actions surface.
 *
 * The component never persists usage, pins, or ranking. The host supplies a snapshot of those
 * decisions and replaces it when the user's recent/pinned/frequent data changes.
 */
class ActionQuickActionRanking(
    pinned: Collection<ActionNodeId> = emptyList(),
    recent: Collection<ActionNodeId> = emptyList(),
    frequent: Collection<ActionNodeId> = emptyList(),
    suggested: Collection<ActionNodeId> = emptyList(),
) {
    val pinned: List<ActionNodeId> = immutableIds(pinned, "pinned")
    val recent: List<ActionNodeId> = immutableIds(recent, "recent")
    val frequent: List<ActionNodeId> = immutableIds(frequent, "frequent")
    val suggested: List<ActionNodeId> = immutableIds(suggested, "suggested")

    private companion object {
        fun immutableIds(values: Collection<ActionNodeId>, section: String): List<ActionNodeId> {
            val copy = values.toList()
            require(copy.distinct().size == copy.size) {
                "Quick Actions $section ranking contains duplicate node identities"
            }
            return Collections.unmodifiableList(copy)
        }
    }
}

/** Localizable section and empty-state copy supplied by the host. */
data class ActionQuickActionsLabels(
    val pinned: String = "Pinned",
    val recent: String = "Recent",
    val frequent: String = "Frequent",
    val suggested: String = "Suggested",
    val empty: String = "No quick actions available",
) {
    init {
        require(listOf(pinned, recent, frequent, suggested, empty).all(String::isNotBlank)) {
            "Quick Actions labels cannot be blank"
        }
    }
}

private data class QuickActionEntry(
    val node: ResolvedActionTreeNode.Action,
    val ancestorsEnabled: Boolean,
)

private data class QuickActionSection(
    val title: String,
    val entries: List<QuickActionEntry>,
)

/**
 * Renders pinned, recent, frequent and suggested actions from an immutable resolved tree.
 *
 * Ranking and persistence belong to the host. The renderer:
 * - resolves only visible actions explicitly targeting [ActionSurface.QUICK_ACTIONS];
 * - preserves host ranking order within each section;
 * - assigns an action appearing in multiple buckets to the first section (Pinned > Recent >
 *   Frequent > Suggested), so the same command is never duplicated in the panel;
 * - ignores stale ranking IDs that are absent from the current tree;
 * - inherits disabled state from every containing group/submenu; and
 * - dispatches the original resolved node without mutating ActionState.
 */
@Composable
fun ActionQuickActions(
    snapshot: ActionTreeSnapshot,
    ranking: ActionQuickActionRanking,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    labels: ActionQuickActionsLabels = ActionQuickActionsLabels(),
    maxItemsPerSection: Int = 5,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    emptyContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    require(maxItemsPerSection in 1..20) {
        "maxItemsPerSection must be between 1 and 20"
    }

    val entriesById = collectQuickActionEntries(snapshot.nodes)
    val used = HashSet<ActionNodeId>()
    val sections = listOf(
        QuickActionSection(labels.pinned, resolveSection(ranking.pinned, entriesById, used, maxItemsPerSection)),
        QuickActionSection(labels.recent, resolveSection(ranking.recent, entriesById, used, maxItemsPerSection)),
        QuickActionSection(labels.frequent, resolveSection(ranking.frequent, entriesById, used, maxItemsPerSection)),
        QuickActionSection(labels.suggested, resolveSection(ranking.suggested, entriesById, used, maxItemsPerSection)),
    ).filter { it.entries.isNotEmpty() }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        header?.invoke(this)
        if (sections.isEmpty()) {
            if (emptyContent != null) emptyContent() else {
                Text(
                    text = labels.empty,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            sections.forEach { section ->
                Text(
                    text = section.title,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                section.entries.forEach { entry ->
                    ActionListItem(
                        definition = entry.node.definition,
                        state = entry.node.state,
                        onClick = if (entry.ancestorsEnabled) {
                            { onAction(entry.node) }
                        } else {
                            null
                        },
                        surface = ActionSurface.QUICK_ACTIONS,
                        iconContent = iconContent,
                    )
                }
            }
        }
        footer?.invoke(this)
    }
}

private fun collectQuickActionEntries(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
): Map<ActionNodeId, QuickActionEntry> {
    val result = LinkedHashMap<ActionNodeId, QuickActionEntry>()
    fun visit(children: List<ResolvedActionTreeNode>, parentEnabled: Boolean) {
        children.forEach { child ->
            when (child) {
                is ResolvedActionTreeNode.Action -> {
                    if (child.state.visible && ActionSurface.QUICK_ACTIONS in child.definition.surfaces) {
                        val previous = result.put(
                            child.id,
                            QuickActionEntry(child, parentEnabled),
                        )
                        require(previous == null) {
                            "Quick Actions tree contains duplicate node identity '${child.id}'"
                        }
                    }
                }
                is ResolvedActionTreeNode.Group ->
                    visit(child.children, parentEnabled && child.enabled)
                is ResolvedActionTreeNode.Submenu ->
                    visit(child.children, parentEnabled && child.enabled)
                is ResolvedActionTreeNode.Separator,
                is ResolvedActionTreeNode.Header -> Unit
            }
        }
    }
    visit(nodes, ancestorsEnabled)
    return result
}

private fun resolveSection(
    orderedIds: List<ActionNodeId>,
    entriesById: Map<ActionNodeId, QuickActionEntry>,
    used: MutableSet<ActionNodeId>,
    maximum: Int,
): List<QuickActionEntry> = buildList {
    orderedIds.forEach { id ->
        if (size >= maximum) return@buildList
        val entry = entriesById[id] ?: return@forEach
        if (used.add(id)) add(entry)
    }
}
