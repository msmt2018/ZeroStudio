package com.zerostudio.idea.actions.compose.menubar

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.actions.compose.menubar.components.actionMenuBarMenu
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionNode
import com.zerostudio.idea.actions.core.tree.DynamicGroupNode
import com.zerostudio.idea.actions.core.tree.GroupNode
import com.zerostudio.idea.actions.core.tree.HeaderNode
import com.zerostudio.idea.actions.core.tree.SeparatorNode
import com.zerostudio.idea.actions.core.tree.SubmenuNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActionMenuBarMenuScopeTest {
    @Test
    fun buildsCanonicalRecursiveActionTreeNodes() {
        val tree = actionMenuBarMenu(
            treeId = ActionTreeId("ide.menu.file"),
            revision = 3L,
        ) {
            header(ActionNodeId("file.header"), "File", order = 0)
            action(
                nodeId = ActionNodeId("file.open"),
                actionId = ActionId("ide.file.open"),
                order = 10,
            )
            separator(ActionNodeId("file.separator"), order = 20)
            group(
                nodeId = ActionNodeId("file.new.group"),
                title = "New",
                order = 30,
            ) {
                submenu(
                    nodeId = ActionNodeId("file.new.project.submenu"),
                    title = "Project",
                ) {
                    action(
                        nodeId = ActionNodeId("file.new.project"),
                        actionId = ActionId("ide.project.create"),
                    )
                }
                dynamicGroup(
                    nodeId = ActionNodeId("file.new.templates"),
                    providerId = ActionProviderId("ide.templates"),
                    groupKey = "project.templates",
                )
            }
        }

        assertEquals(ActionTreeId("ide.menu.file"), tree.id)
        assertEquals(3L, tree.revision)
        assertTrue(tree.children[0] is HeaderNode)
        assertTrue(tree.children[1] is ActionNode)
        assertTrue(tree.children[2] is SeparatorNode)

        val group = tree.children[3] as GroupNode
        val submenu = group.children[0] as SubmenuNode
        assertEquals(ActionId("ide.project.create"), (submenu.children.single() as ActionNode).actionId)
        assertTrue(group.children[1] is DynamicGroupNode)
    }

    @Test
    fun rejectsDuplicateNodeIdsAcrossNestedMenuLevels() {
        val failure = runCatching {
            actionMenuBarMenu(ActionTreeId("ide.menu.invalid")) {
                action(
                    nodeId = ActionNodeId("ide.menu.same"),
                    actionId = ActionId("ide.file.open"),
                )
                submenu(
                    nodeId = ActionNodeId("ide.menu.submenu"),
                    title = "Nested",
                ) {
                    action(
                        nodeId = ActionNodeId("ide.menu.same"),
                        actionId = ActionId("ide.file.save"),
                    )
                }
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun rejectsNegativeTreeRevision() {
        val failure = runCatching {
            actionMenuBarMenu(
                treeId = ActionTreeId("ide.menu.invalid.revision"),
                revision = -1L,
            ) {}
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }
}
