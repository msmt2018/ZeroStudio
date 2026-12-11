package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionListItem
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.state.ActionState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionListItemTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun enabledActionExposesLabelAndInvokesCallbackOnce() {
        var invocations = 0
        val definition = ActionDefinition(
            id = ActionId("editor.copy"),
            providerId = ActionProviderId("editor.core"),
            title = "Copy",
        )

        composeRule.setContent {
            MaterialTheme {
                ActionListItem(
                    definition = definition,
                    state = ActionState(),
                    onClick = { invocations++ },
                )
            }
        }

        composeRule.onNodeWithText("Copy").assertExists().assertHasClickAction().assertIsEnabled()
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.runOnIdle { assertEquals(1, invocations) }
    }

    @Test
    fun disabledAndCheckedActionExposeStateWithoutInvokingCallback() {
        var invocations = 0
        val definition = ActionDefinition(
            id = ActionId("editor.paste"),
            providerId = ActionProviderId("editor.core"),
            title = "Paste",
        )

        composeRule.setContent {
            MaterialTheme {
                ActionListItem(
                    definition = definition,
                    state = ActionState(enabled = false, checked = true, disabledReason = "Read only"),
                    onClick = { invocations++ },
                )
            }
        }

        composeRule.onNodeWithText("Paste").assertIsNotEnabled().assertIsSelected()
        composeRule.onNodeWithText("Paste").performClick()
        composeRule.runOnIdle { assertEquals(0, invocations) }
    }
}
