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

/**
 * Deterministic priority allocator for adaptive toolbars.
 *
 * Width arithmetic is performed in Long and converted only at the public Int-pixel boundary.
 * This prevents subtraction/addition overflow when callers supply extreme but valid pixel
 * measurements, while preserving source order for equally prioritized actions.
 */
object ActionToolbarLayoutPlanner {
    fun plan(
        items: List<ActionToolbarItemMeasure>,
        availableWidthPx: Int,
        overflowTriggerWidthPx: Int,
        itemSpacingPx: Int,
    ): ActionToolbarLayout {
        require(availableWidthPx >= 0)
        require(overflowTriggerWidthPx > 0)
        require(itemSpacingPx >= 0)
        require(items.map { it.nodeId }.distinct().size == items.size) { "Toolbar node IDs must be unique" }
        if (items.isEmpty()) return ActionToolbarLayout(emptyList(), emptyList(), 0, 0, false)

        val mandatory = items.indices.filterNot { items[it].overflowable }
        val optional = items.indices.filter { items[it].overflowable }
        val allWidth = widthOf(items.indices.map(items::get), itemSpacingPx)
        if (allWidth <= availableWidthPx.toLong()) {
            val width = allWidth.toSupportedWidth("Toolbar content width")
            return ActionToolbarLayout(items.map { it.nodeId }, emptyList(), width, width, false)
        }

        val mandatoryWidth = widthOf(mandatory.map(items::get), itemSpacingPx)
        val primaryBudget = (
            availableWidthPx.toLong() -
                overflowTriggerWidthPx.toLong() -
                itemSpacingPx.toLong()
            ).coerceAtLeast(0L)
        val selected = LinkedHashSet<Int>()
        mandatory.forEach(selected::add)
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
        val allocatedWidth = primaryWidth + if (overflowIndices.isEmpty()) {
            0L
        } else {
            overflowTriggerWidthPx.toLong() +
                if (primaryIndices.isEmpty()) 0L else itemSpacingPx.toLong()
        }

        return ActionToolbarLayout(
            primaryNodeIds = primaryIndices.map { items[it].nodeId },
            overflowNodeIds = overflowIndices.map { items[it].nodeId },
            requiredPrimaryWidthPx = primaryWidth.toSupportedWidth("Primary toolbar width"),
            totalAllocatedWidthPx = allocatedWidth.toSupportedWidth("Allocated toolbar width"),
            requiresPrimaryScrolling = mandatoryCannotFit || primaryWidth > primaryBudget,
        )
    }

    private fun widthOf(items: List<ActionToolbarItemMeasure>, spacingPx: Int): Long {
        if (items.isEmpty()) return 0L
        val itemWidth = items.fold(0L) { total, item ->
            Math.addExact(total, item.widthPx.toLong())
        }
        val spacingWidth = Math.multiplyExact(spacingPx.toLong(), (items.size - 1).toLong())
        return Math.addExact(itemWidth, spacingWidth)
    }

    private fun Long.toSupportedWidth(label: String): Int {
        require(this in 0L..Int.MAX_VALUE.toLong()) {
            "$label exceeds the supported pixel range"
        }
        return toInt()
    }
}
