package com.zerostudio.idea.actions.compose.components

import com.zerostudio.idea.actions.core.model.ActionNodeId

data class ActionToolbarItemMeasure(
    val nodeId: ActionNodeId,
    val widthPx: Int,
    val priority: Int = 0,
    val overflowable: Boolean,
) {
    init { require(widthPx > 0) { "Toolbar item width must be positive" } }
}

data class ActionToolbarLayout(
    val primaryNodeIds: List<ActionNodeId>,
    val overflowNodeIds: List<ActionNodeId>,
    val requiredPrimaryWidthPx: Int,
    val totalAllocatedWidthPx: Int,
    val requiresPrimaryScrolling: Boolean,
) {
    val hasOverflow: Boolean get() = overflowNodeIds.isNotEmpty()
}

/** Deterministic width allocation. Mandatory actions never move; optional actions use priority then source order. */
object ActionToolbarLayoutPlanner {
    fun plan(
        items: List<ActionToolbarItemMeasure>,
        availableWidthPx: Int,
        overflowTriggerWidthPx: Int,
        itemSpacingPx: Int,
    ): ActionToolbarLayout {
        require(availableWidthPx >= 0) { "Available width cannot be negative" }
        require(overflowTriggerWidthPx > 0) { "Overflow trigger width must be positive" }
        require(itemSpacingPx >= 0) { "Item spacing cannot be negative" }
        require(items.map { it.nodeId }.distinct().size == items.size) {
            "Toolbar node IDs must be unique"
        }
        if (items.isEmpty()) return ActionToolbarLayout(emptyList(), emptyList(), 0, 0, false)

        val mandatory = items.indices.filterNot { items[it].overflowable }
        val optional = items.indices.filter { items[it].overflowable }
        val allWidth = widthOf(items.indices.map(items::get), itemSpacingPx)
        if (allWidth <= availableWidthPx) {
            return ActionToolbarLayout(items.map { it.nodeId }, emptyList(), allWidth, allWidth, false)
        }

        val mandatoryWidth = widthOf(mandatory.map(items::get), itemSpacingPx)
        val primaryBudget = (availableWidthPx - overflowTriggerWidthPx - itemSpacingPx).coerceAtLeast(0)
        val selected = LinkedHashSet<Int>()
        mandatory.forEach { index -> selected.add(index) }
        val mandatoryCannotFit = mandatoryWidth > primaryBudget

        if (!mandatoryCannotFit) {
            optional.sortedWith(compareByDescending<Int> { items[it].priority }.thenBy { it })
                .forEach { index ->
                    val candidate = selected.map(items::get) + items[index]
                    if (widthOf(candidate, itemSpacingPx) <= primaryBudget) selected += index
                }
        }

        val primaryIndices = selected.sorted()
        val overflowIndices = items.indices.filterNot(selected::contains)
        val primaryWidth = widthOf(primaryIndices.map(items::get), itemSpacingPx)
        val allocated = primaryWidth + if (overflowIndices.isEmpty()) 0 else {
            overflowTriggerWidthPx + if (primaryIndices.isEmpty()) 0 else itemSpacingPx
        }
        return ActionToolbarLayout(
            primaryNodeIds = primaryIndices.map { items[it].nodeId },
            overflowNodeIds = overflowIndices.map { items[it].nodeId },
            requiredPrimaryWidthPx = primaryWidth,
            totalAllocatedWidthPx = allocated,
            requiresPrimaryScrolling = mandatoryCannotFit || primaryWidth > primaryBudget,
        )
    }

    private fun widthOf(items: List<ActionToolbarItemMeasure>, spacingPx: Int): Int {
        if (items.isEmpty()) return 0
        val width = items.sumOf { it.widthPx.toLong() } + spacingPx.toLong() * (items.size - 1)
        require(width <= Int.MAX_VALUE) { "Toolbar measured width exceeds supported range" }
        return width.toInt()
    }
}
