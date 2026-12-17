package com.zerostudio.idea.actions.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionAdaptiveToolbar
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionAdaptiveToolbarTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun constrainedWidthMovesEligibleActionToControlledOverflow() {
        val expanded = mutableStateOf(false)
        var dispatches = 0
        val copy = action("editor.copy","Copy")
        val paste = action("editor.paste","Paste")
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.width(180.dp)) {
                    ActionAdaptiveToolbar(
                        snapshot=snapshot(copy,paste),
                        overflowExpanded=expanded.value,
                        onOverflowExpandedChange={expanded.value=it},
                        onAction={dispatches++},
                        actionWidth={100.dp},
                        overflowTriggerWidth=48.dp,
                    )
                }
            }
        }
        composeRule.onNodeWithText("Copy").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("More actions").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Paste").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1,dispatches) }
    }

    private fun action(id:String,title:String)=ResolvedActionTreeNode.Action(
        id=ActionNodeId("$id.node"),
        definition=ActionDefinition(
            id=ActionId(id),
            providerId=ActionProviderId("tests.adaptive-toolbar"),
            title=title,
            surfaces=setOf(ActionSurface.TOOLBAR,ActionSurface.OVERFLOW_MENU),
        ),
        state=ActionState(),
        order=0,
    )
    private fun snapshot(vararg nodes:ResolvedActionTreeNode)=ActionTreeSnapshot(
        treeId=ActionTreeId("tests.adaptive-toolbar"),
        contextId=ActionContextId("tests.context"),
        contextRevision=ActionRevision(0L),
        registryVersion=0L,
        nodes=nodes.toList(),
        failures=emptyList(),
    )
}
