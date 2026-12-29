package com.zerostudio.idea.actions.compose.menubar.providers.editor

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.registry.DefaultActionMenuBarRegistry
import com.zerostudio.idea.actions.core.feature.editor.EditorActionIds
import com.zerostudio.idea.actions.core.tree.ActionNode
import com.zerostudio.idea.actions.core.tree.GroupNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorEditMenuProviderTest {
    @Test
    fun registersEditMenuUsingCanonicalEditorActionIds() {
        val registry = DefaultActionMenuBarRegistry()
        val registration = EditorEditMenuProvider.register(registry)

        try {
            val definition = requireNotNull(
                registry.find(ActionMenuBarMenuId("ide.editor.menu.edit")),
            )
            assertEquals("Edit", definition.title)
            assertEquals("ide.editor.menu.edit.tree", definition.tree.id.value)

            val groups = definition.tree.children.filterIsInstance<GroupNode>()
            val actions = groups.flatMap { it.children }.filterIsInstance<ActionNode>()
            assertEquals(
                listOf(
                    EditorActionIds.UNDO,
                    EditorActionIds.REDO,
                    EditorActionIds.SELECT_ALL,
                    EditorActionIds.CLEAR_SELECTION,
                    EditorActionIds.COPY,
                    EditorActionIds.CUT,
                    EditorActionIds.PASTE,
                ),
                actions.map(ActionNode::actionId),
            )
            assertTrue(definition.tree.children.any { it is com.zerostudio.idea.actions.core.tree.SeparatorNode })
        } finally {
            registration.close()
            registry.close()
        }
    }
}
