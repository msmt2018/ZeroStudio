package com.zerostudio.idea.actions.compose.tree

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * A flattened, presentation-ready entry from an immutable resolved Action tree.
 *
 * [ancestorsEnabled] records the effective enabled state inherited from every parent Group and
 * Submenu. The source Action node is never mutated.
 */
internal sealed interface ActionTreeProjectionEntry {
    data class Action(
        val node: ResolvedActionTreeNode.Action,
        val ancestorsEnabled: Boolean,
    ) : ActionTreeProjectionEntry

    data class Header(val title: String) : ActionTreeProjectionEntry

    data object Separator : ActionTreeProjectionEntry
}

/**
 * Projects an Action tree onto one surface while preserving nested Group/Submenu structure.
 *
 * Invisible or surface-incompatible actions are removed. Empty groups/submenus are pruned
 * (except groups with a continuation), and separators are collapsed and trimmed at each level.
 * The original node identities, order, enabled flags and continuation tokens are preserved.
 */
internal fun projectActionTree(
    nodes: List<ResolvedActionTreeNode>,
    surface: ActionSurface,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
): List<ResolvedActionTreeNode> {
    val projected = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (
                    node.state.visible &&
                    surface in node.definition.surfaces &&
                    requiredSurfaces.all(node.definition.surfaces::contains)
                ) {
                    projected += node
                }
            }

            is ResolvedActionTreeNode.Group -> {
                val children = projectActionTree(node.children, surface, requiredSurfaces)
                if (children.isNotEmpty() || node.continuation != null) {
                    projected += ResolvedActionTreeNode.Group(
                        id = node.id,
                        title = node.title,
                        enabled = node.enabled,
                        children = children,
                        order = node.order,
                        continuation = node.continuation,
                    )
                }
            }

            is ResolvedActionTreeNode.Submenu -> {
                val children = projectActionTree(node.children, surface, requiredSurfaces)
                if (children.isNotEmpty()) {
                    projected += ResolvedActionTreeNode.Submenu(
                        id = node.id,
                        title = node.title,
                        enabled = node.enabled,
                        children = children,
                        order = node.order,
                    )
                }
            }

            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> projected += node
        }
    }
    return normalizeSeparators(projected)
}

/**
 * Flattens visible actions for single-level surfaces, preserving effective ancestor enabled state.
 *
 * [insertGroupSeparators] inserts one visual separator between non-empty Group/Submenu branches.
 * Explicit source separators are also retained and normalized. Headers are omitted unless asked
 * for, because most navigation surfaces do not render group labels.
 */
internal fun flattenActionTree(
    nodes: List<ResolvedActionTreeNode>,
    surface: ActionSurface,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
    insertGroupSeparators: Boolean = false,
    includeHeaders: Boolean = false,
): List<ActionTreeProjectionEntry> {
    val entries = ArrayList<ActionTreeProjectionEntry>()

    fun append(
        source: List<ResolvedActionTreeNode>,
        target: MutableList<ActionTreeProjectionEntry>,
        ancestorsEnabled: Boolean,
    ) {
        source.forEach { node ->
            when (node) {
                is ResolvedActionTreeNode.Action -> {
                    if (
                        node.state.visible &&
                        surface in node.definition.surfaces &&
                        requiredSurfaces.all(node.definition.surfaces::contains)
                    ) {
                        target += ActionTreeProjectionEntry.Action(node, ancestorsEnabled)
                    }
                }

                is ResolvedActionTreeNode.Group -> {
                    val branch = ArrayList<ActionTreeProjectionEntry>()
                    append(node.children, branch, ancestorsEnabled && node.enabled)
                    appendBranch(target, branch, insertGroupSeparators)
                }

                is ResolvedActionTreeNode.Submenu -> {
                    val branch = ArrayList<ActionTreeProjectionEntry>()
                    append(node.children, branch, ancestorsEnabled && node.enabled)
                    appendBranch(target, branch, insertGroupSeparators)
                }

                is ResolvedActionTreeNode.Separator -> {
                    target += ActionTreeProjectionEntry.Separator
                }

                is ResolvedActionTreeNode.Header -> {
                    if (includeHeaders) target += ActionTreeProjectionEntry.Header(node.title)
                }
            }
        }
    }

    append(nodes, entries, ancestorsEnabled = true)
    return normalizeProjectionEntries(entries)
}

private fun appendBranch(
    target: MutableList<ActionTreeProjectionEntry>,
    branch: List<ActionTreeProjectionEntry>,
    insertSeparator: Boolean,
) {
    if (branch.isEmpty()) return
    if (insertSeparator && target.isNotEmpty()) {
        target += ActionTreeProjectionEntry.Separator
    }
    target += branch
}

private fun normalizeSeparators(
    nodes: List<ResolvedActionTreeNode>,
): List<ResolvedActionTreeNode> {
    val normalized = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.forEach { node ->
        if (
            node !is ResolvedActionTreeNode.Separator ||
            normalized.lastOrNull() !is ResolvedActionTreeNode.Separator
        ) {
            normalized += node
        }
    }
    while (normalized.firstOrNull() is ResolvedActionTreeNode.Separator) {
        normalized.removeAt(0)
    }
    while (normalized.lastOrNull() is ResolvedActionTreeNode.Separator) {
        normalized.removeAt(normalized.lastIndex)
    }
    return normalized
}

private fun normalizeProjectionEntries(
    entries: List<ActionTreeProjectionEntry>,
): List<ActionTreeProjectionEntry> {
    val normalized = ArrayList<ActionTreeProjectionEntry>(entries.size)
    entries.forEach { entry ->
        if (
            entry !is ActionTreeProjectionEntry.Separator ||
            normalized.lastOrNull() !is ActionTreeProjectionEntry.Separator
        ) {
            normalized += entry
        }
    }
    while (normalized.firstOrNull() is ActionTreeProjectionEntry.Separator) {
        normalized.removeAt(0)
    }
    while (normalized.lastOrNull() is ActionTreeProjectionEntry.Separator) {
        normalized.removeAt(normalized.lastIndex)
    }
    return normalized
}


/**
 * Remembers the flattened renderer projection for one immutable ActionTreeSnapshot revision.
 * Keys mirror the resolver's revision contract; callback and visual state are deliberately absent.
 */
@Composable
internal fun rememberFlattenedActionTree(
    snapshot: com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot,
    surface: ActionSurface,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
    insertGroupSeparators: Boolean = false,
    includeHeaders: Boolean = false,
): List<ActionTreeProjectionEntry> {
    val requiredSurfaceSnapshot = remember(requiredSurfaces) { requiredSurfaces.toSet() }
    return remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
        surface,
        requiredSurfaceSnapshot,
        insertGroupSeparators,
        includeHeaders,
    ) {
        flattenActionTree(
            nodes = snapshot.nodes,
            surface = surface,
            requiredSurfaces = requiredSurfaceSnapshot,
            insertGroupSeparators = insertGroupSeparators,
            includeHeaders = includeHeaders,
        )
    }
}

/** Remembers a nested projection using the same resolver revision keys as [rememberFlattenedActionTree]. */
@Composable
internal fun rememberProjectedActionTree(
    snapshot: com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot,
    surface: ActionSurface,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
): List<ResolvedActionTreeNode> {
    val requiredSurfaceSnapshot = remember(requiredSurfaces) { requiredSurfaces.toSet() }
    return remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
        surface,
        requiredSurfaceSnapshot,
    ) {
        projectActionTree(snapshot.nodes, surface, requiredSurfaceSnapshot)
    }
}
