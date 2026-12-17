package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.recommendation.ActionRecommendation
import com.zerostudio.idea.actions.core.recommendation.ActionRecommendationSnapshot
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionFloatingToolbarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun recommendationsPromoteRelevantSelectionActionsAndOverflowKeepsRemainingActions() {
        val copy = action("copy", "Copy")
        val quickFix = action("quick-fix", "Quick Fix")
        val format = action("format", "Format")
        val rename = action("rename", "Rename")
        val nodes = listOf(copy, quickFix, format, rename)
        val snapshot = snapshot(nodes)
        val recommendations = ActionRecommendationSnapshot(
            contextId = snapshot.contextId,
            contextRevision = snapshot.contextRevision,
            recommendations = listOf(
                ActionRecommendation(
                    actionId = quickFix.definition.id,
                    score = 0.99,
                    reasonCode = "diagnostic.quick-fix",
                    explanation = "A diagnostic is active",
                    recommenderId = "test",
                ),
                ActionRecommendation(
                    actionId = rename.definition.id,
                    score = 0.90,
                    reasonCode = "ast.rename",
                    explanation = "A symbol is selected",
                    recommenderId = "test",
                ),
            ),
        )
        var invoked: String? = null
        val overflowExpanded = mutableStateOf(false)

        composeRule.setContent {
            MaterialTheme {
                ActionFloatingToolbar(
                    snapshot = snapshot,
                    visible = true,
                    anchorBounds = Rect(100f, 100f, 200f, 120f),
                    overflowExpanded = overflowExpanded.value,
                    onOverflowExpandedChange = { overflowExpanded.value = it },
                    onAction = { invoked = it.definition.id.value },
                    recommendations = recommendations,
                    maxVisibleActions = 2,
                ) {
                    Text("Editor")
                }
            }
        }

        composeRule.onNodeWithText("Editor").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Quick Fix").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Rename").assertIsDisplayed()
        composeRule.onNodeWithText("⋯").assertIsDisplayed()
        composeRule.onNodeWithText("⋯").performClick()
        composeRule.onNodeWithText("Copy").assertIsDisplayed()
        composeRule.onNodeWithText("Format").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(null, invoked) }
    }

    private fun action(id: String, title: String) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("selection." + id + ".node"),
        definition = ActionDefinition(
            id = ActionId("selection." + id),
            providerId = ActionProviderId("selection.test"),
            title = title,
            surfaces = setOf(ActionSurface.SELECTION_TOOLBAR),
        ),
        state = ActionState(),
        order = 0,
    )

    private fun snapshot(nodes: List<ResolvedActionTreeNode.Action>) = ActionTreeSnapshot(
        treeId = ActionTreeId("selection.test"),
        contextId = ActionContextId("editor.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes,
        failures = emptyList(),
    )
}
