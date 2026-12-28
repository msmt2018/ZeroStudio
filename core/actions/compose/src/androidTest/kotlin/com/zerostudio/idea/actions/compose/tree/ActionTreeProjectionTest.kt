package com.zerostudio.idea.actions.compose.tree

import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionTreeProjectionTest {

    @Test
    fun flattenProjectionPropagatesDisabledAncestorsAndFiltersSurface() {
        val navigation = action("navigation", setOf(ActionSurface.NAVIGATION))
        val toolbar = action("toolbar", setOf(ActionSurface.TOOLBAR))
        val source = listOf(
            ResolvedActionTreeNode.Group(
                id = ActionNodeId("disabled-group"),
                title = null,
                enabled = false,
                children = listOf(navigation, toolbar),
                order = 0,
                continuation = null,
            ),
        )

        val entries = flattenActionTree(source, ActionSurface.NAVIGATION)
        assertEquals(1, entries.size)
        val projected = entries.single() as ActionTreeProjectionEntry.Action
        assertEquals(navigation.id, projected.node.id)
        assertFalse(projected.ancestorsEnabled)
    }

    @Test
    fun nestedProjectionPrunesEmptyGroupsAndNormalizesSeparators() {
        val visible = action("visible", setOf(ActionSurface.DROPDOWN_MENU))
        val hiddenBySurface = action("hidden", setOf(ActionSurface.TOOLBAR))
        val source = listOf(
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.first"), 0),
            ResolvedActionTreeNode.Group(
                id = ActionNodeId("empty-group"),
                title = null,
                enabled = true,
                children = listOf(hiddenBySurface),
                order = 0,
                continuation = null,
            ),
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.middle"), 2),
            visible,
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.trailing.first"), 4),
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.trailing.second"), 5),
        )

        val projected = projectActionTree(source, ActionSurface.DROPDOWN_MENU)
        assertEquals(1, projected.size)
        assertTrue(projected.single() is ResolvedActionTreeNode.Action)
        assertEquals(visible.id, (projected.single() as ResolvedActionTreeNode.Action).id)
    }

    private fun action(
        id: String,
        surfaces: Set<ActionSurface>,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id-node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("tree-projection-test"),
            title = id,
            surfaces = surfaces,
        ),
        state = ActionState(),
        order = 0,
    )
}
