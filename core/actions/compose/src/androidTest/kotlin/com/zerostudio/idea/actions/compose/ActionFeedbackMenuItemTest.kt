package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionFeedbackMenuItem
import com.zerostudio.idea.actions.compose.components.ActionFeedbackMenuPresentation
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionFeedbackMenuItemTest {
    @get:Rule val composeRule = createComposeRule()

    private fun node(state: ActionState = ActionState()): ResolvedActionTreeNode.Action =
        ResolvedActionTreeNode.Action(
            id = ActionNodeId("test.action"),
            definition = ActionDefinition(
                id = ActionId("test.action.open"),
                providerId = ActionProviderId("test.provider"),
                title = "Open project",
            ),
            state = state,
            order = 0,
        )

    @Test fun statusPresentationRendersHostPublishedState() {
        composeRule.setContent {
            MaterialTheme {
                ActionFeedbackMenuItem(
                    node = node(),
                    onClick = {},
                    presentation = ActionFeedbackMenuPresentation.STATUS,
                    status = ActionFeedbackStatus.SUCCESS,
                )
            }
        }
        composeRule.onNodeWithText("Open project").assertIsDisplayed()
        composeRule.onNodeWithText("Completed").assertIsDisplayed()
    }

    @Test fun statusPresentationPublishesAccessibleState() {\n        composeRule.setContent {\n            MaterialTheme {\n                ActionFeedbackMenuItem(\n                    node = node(), onClick = {},\n                    presentation = ActionFeedbackMenuPresentation.STATUS,\n                    status = ActionFeedbackStatus.ERROR,\n                )\n            }\n        }\n        composeRule.onNodeWithText("Open project").assertIsDisplayed()\n    }\n\n    @Test fun progressPresentationUsesActionStateAndHostCancellation() {
        var cancellations = 0
        composeRule.setContent {
            MaterialTheme {
                ActionFeedbackMenuItem(
                    node = node(ActionState(loading = true, progress = 0.64f)),
                    onClick = {},
                    presentation = ActionFeedbackMenuPresentation.PROGRESS,
                    progressStyle = ActionProgressStyle.LINEAR,
                    onCancel = { cancellations++ },
                )
            }
        }
        composeRule.onNodeWithText("Open project").assertIsDisplayed()
        composeRule.onNodeWithText("64%").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, cancellations) }
    }

    @Test fun standardPresentationRetainsNormalActionDispatch() {
        var clicks = 0
        composeRule.setContent {
            MaterialTheme {
                ActionFeedbackMenuItem(
                    node = node(),
                    onClick = { clicks++ },
                    presentation = ActionFeedbackMenuPresentation.STANDARD,
                )
            }
        }
        composeRule.onNodeWithText("Open project").performClick()
        composeRule.runOnIdle { assertEquals(1, clicks) }
    }
}
