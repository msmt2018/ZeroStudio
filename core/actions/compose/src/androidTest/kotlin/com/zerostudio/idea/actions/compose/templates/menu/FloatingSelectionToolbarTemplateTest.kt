package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class FloatingSelectionToolbarTemplateTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun visibleToolbarRendersOnlySelectionActionsAndDispatchesOriginalNode() {
        val selectionAction = actionNode("copy", "Copy", setOf(ActionSurface.SELECTION_TOOLBAR))
        val toolbarOnly = actionNode("build", "Build", setOf(ActionSurface.TOOLBAR))
        var dispatched: String? = null

        composeRule.setContent {
            MaterialTheme {
                FloatingSelectionToolbarTemplate(
                    snapshot = snapshot(selectionAction, toolbarOnly),
                    visible = true,
                    anchorBounds = Rect(100f, 100f, 200f, 120f),
                    onAction = { dispatched = it.definition.id.value },
                ) {
                    Text("Editor content")
                }
            }
        }

        composeRule.onNodeWithText("Editor content").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Copy").assertIsDisplayed().performClick()
        composeRule.onAllNodesWithText("Build").assertCountEquals(0)
        composeRule.runOnIdle { assertEquals("selection.copy", dispatched) }
    }

    @Test
    fun hiddenToolbarDoesNotComposeSelectionActions() {
        val copy = actionNode("copy", "Copy", setOf(ActionSurface.SELECTION_TOOLBAR))

        composeRule.setContent {
            MaterialTheme {
                FloatingSelectionToolbarTemplate(
                    snapshot = snapshot(copy),
                    visible = false,
                    anchorBounds = null,
                    onAction = {},
                ) {
                    Text("Editor content")
                }
            }
        }

        composeRule.onNodeWithText("Editor content").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Copy").assertCountEquals(0)
    }


    @Test
    fun visibleSelectionWithoutResolvableActionsDoesNotRenderAnEmptyPill() {
        val hiddenCopy = actionNode(
            "copy",
            "Copy",
            setOf(ActionSurface.SELECTION_TOOLBAR),
        ).copy(state = ActionState(visible = false))

        composeRule.setContent {
            MaterialTheme {
                FloatingSelectionToolbarTemplate(
                    snapshot = snapshot(hiddenCopy),
                    visible = true,
                    anchorBounds = Rect(100f, 100f, 200f, 120f),
                    onAction = {},
                ) {
                    Text("Editor content")
                }
            }
        }

        composeRule.onNodeWithText("Editor content").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Copy").assertCountEquals(0)
    }


    @Test
    fun actionsBeyondInlineLimitAreAvailableFromMoreMenu() {
        val actions = (1..5).map { index ->
            actionNode(
                "action-$index",
                "Action $index",
                setOf(ActionSurface.SELECTION_TOOLBAR),
            )
        }
        var dispatched: String? = null

        composeRule.setContent {
            MaterialTheme {
                FloatingSelectionToolbarTemplate(
                    snapshot = snapshot(*actions.toTypedArray()),
                    visible = true,
                    anchorBounds = Rect(100f, 100f, 200f, 120f),
                    onAction = { dispatched = it.definition.id.value },
                ) {
                    Text("Editor content")
                }
            }
        }

        composeRule.onNodeWithContentDescription("More selection actions")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText("Action 5").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("selection.action-5", dispatched) }
    }

    @Test
    fun positionerPrefersAboveSelectionWhenSpaceIsAvailable() {
        val placement = FloatingSelectionToolbarPositioner.calculate(
            anchorBounds = Rect(100f, 100f, 200f, 140f),
            toolbarSize = IntSize(80, 40),
            viewportBounds = Rect(0f, 0f, 400f, 800f),
            gapPx = 8f,
            edgeInsetPx = 8f,
        )
        assertEquals(IntOffset(110, 52), placement?.offset)
        assertEquals(SelectionToolbarSide.ABOVE, placement?.side)
    }

    @Test
    fun positionerFallsBelowWhenSelectionIsNearTopEdge() {
        val placement = FloatingSelectionToolbarPositioner.calculate(
            anchorBounds = Rect(100f, 10f, 200f, 40f),
            toolbarSize = IntSize(80, 40),
            viewportBounds = Rect(0f, 0f, 400f, 300f),
            gapPx = 8f,
            edgeInsetPx = 8f,
        )
        assertEquals(IntOffset(110, 48), placement?.offset)
        assertEquals(SelectionToolbarSide.BELOW, placement?.side)
    }

    @Test
    fun positionerClampsWhenNeitherSideCanContainToolbar() {
        val placement = FloatingSelectionToolbarPositioner.calculate(
            anchorBounds = Rect(100f, 140f, 200f, 160f),
            toolbarSize = IntSize(300, 260),
            viewportBounds = Rect(0f, 0f, 400f, 300f),
            gapPx = 8f,
            edgeInsetPx = 8f,
        )
        assertEquals(IntOffset(8, 8), placement?.offset)
        assertEquals(SelectionToolbarSide.CLAMPED, placement?.side)
    }

    @Test
    fun positionerRejectsAnAnchorOutsideTheViewport() {
        val placement = FloatingSelectionToolbarPositioner.calculate(
            anchorBounds = Rect(500f, 500f, 600f, 540f),
            toolbarSize = IntSize(80, 40),
            viewportBounds = Rect(0f, 0f, 400f, 300f),
            gapPx = 8f,
            edgeInsetPx = 8f,
        )
        assertNull(placement)
    }

    @Test
    fun positionerClampsToolbarHorizontallyToViewportInsets() {
        val placement = FloatingSelectionToolbarPositioner.calculate(
            anchorBounds = Rect(350f, 50f, 390f, 70f),
            toolbarSize = IntSize(100, 40),
            viewportBounds = Rect(0f, 0f, 400f, 300f),
            gapPx = 8f,
            edgeInsetPx = 8f,
        )
        assertEquals(IntOffset(292, 78), placement?.offset)
        assertEquals(SelectionToolbarSide.BELOW, placement?.side)
    }

    private fun actionNode(
        id: String,
        title: String,
        surfaces: Set<ActionSurface>,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("selection.$id.node"),
        definition = ActionDefinition(
            id = ActionId("selection.$id"),
            providerId = ActionProviderId("selection.toolbar.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = ActionState(),
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("selection.toolbar.test"),
        contextId = ActionContextId("selection.toolbar.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
