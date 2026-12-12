package com.zerostudio.idea.actions.compose.keyboard

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.key.Key
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistry
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionShortcutHandlerTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dispatchesRegisteredSingleStrokeToHostCallback() {
        val registry = ShortcutRegistry()
        val actionId = ActionId("editor.test.action")
        val scope = ShortcutScope.application("zerostudio")
        val registration = registry.register(
            actionId,
            Shortcut(listOf(ShortcutStroke(ShortcutKey.A)), scope),
        )
        val snapshot = (registration as com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrationResult.Registered).snapshot
        val observed = mutableStateOf<ActionId?>(null)

        val focusRequester = FocusRequester()
        composeRule.setContent {
            Box(
                Modifier
                    .testTag("shortcut-focus-host")
                    .focusRequester(focusRequester)
                    .focusable()
                    .actionShortcutHandler(snapshot, scope, onAction = { observed.value = it }),
            )
        }

        composeRule.runOnIdle { focusRequester.requestFocus() }
        composeRule.onNodeWithTag("shortcut-focus-host").performKeyInput {
            keyDown(Key.A)
            keyUp(Key.A)
        }

        composeRule.runOnIdle {
            assertEquals(actionId, observed.value)
        }
        registry.close()
    }    
    @Test
    fun dispatchesDeferredExactBindingWhenChordContinuationDoesNotMatch() {
        val registry = ShortcutRegistry()
        val fallbackActionId = ActionId("editor.test.fallback")
        val continuationActionId = ActionId("editor.test.continuation")
        val scope = ShortcutScope.application("zerostudio")
        registry.register(
            fallbackActionId,
            Shortcut(listOf(ShortcutStroke(ShortcutKey.A)), scope, priority = 1),
        )
        val registeredContinuation = registry.register(
            continuationActionId,
            Shortcut(
                listOf(ShortcutStroke(ShortcutKey.A), ShortcutStroke(ShortcutKey.B)),
                scope,
            ),
        )
        val snapshot = (registeredContinuation as com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrationResult.Registered).snapshot
        val observed = mutableStateOf<ActionId?>(null)
        val focusRequester = FocusRequester()

        composeRule.setContent {
            Box(
                Modifier
                    .testTag("shortcut-fallback-host")
                    .focusRequester(focusRequester)
                    .focusable()
                    .actionShortcutHandler(snapshot, scope, onAction = { observed.value = it }),
            )
        }

        composeRule.runOnIdle { focusRequester.requestFocus() }
        composeRule.onNodeWithTag("shortcut-fallback-host").performKeyInput {
            keyDown(Key.A)
            keyUp(Key.A)
        }
        composeRule.onNodeWithTag("shortcut-fallback-host").performKeyInput {
            keyDown(Key.C)
            keyUp(Key.C)
        }

        composeRule.runOnIdle {
            assertEquals(fallbackActionId, observed.value)
        }
        registry.close()
    }

}
