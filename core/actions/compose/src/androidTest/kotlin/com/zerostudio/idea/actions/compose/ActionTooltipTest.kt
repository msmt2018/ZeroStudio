package com.zerostudio.idea.actions.compose

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.assertExists
import com.zerostudio.idea.actions.compose.components.ActionTooltip
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3Api::class)
class ActionTooltipTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun longPressOnActionControlRevealsItsTooltip() {
        composeRule.setContent {
            MaterialTheme {
                ActionTooltip(text = "Open settings") {
                    Text("Settings")
                }
            }
        }

        composeRule.onNodeWithText("Settings").assertExists().performTouchInput {
            longClick()
        }
        composeRule.onNodeWithText("Open settings").assertExists()
    }
}
