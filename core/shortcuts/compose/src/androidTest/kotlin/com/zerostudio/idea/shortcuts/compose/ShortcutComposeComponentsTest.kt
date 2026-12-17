package com.zerostudio.idea.shortcuts.compose

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutRegistry
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ShortcutComposeComponentsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun recorderAppliesTheCapturedInitialSequence() {
        val scope = ShortcutScope.GLOBAL
        val expected = Shortcut(listOf(ShortcutStroke(ShortcutKey.S, setOf(ShortcutModifier.CTRL))), scope)
        val recorded = mutableStateOf<Shortcut?>(null)
        composeRule.setContent {
            MaterialTheme {
                ShortcutRecorder(scope = scope, initial = expected.strokes, onRecorded = { recorded.value = it })
            }
        }
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.runOnIdle { assertEquals(expected, recorded.value) }
    }

    @Test
    fun hudShowsOnlyBindingsVisibleInTheActiveScopeWhileModifierIsHeld() {
        val app = ShortcutScope.application("test")
        val projectA = ShortcutScope.project(app, "a")
        val projectB = ShortcutScope.project(app, "b")
        val registry = ShortcutRegistry()
        registry.register(
            ShortcutCommandId("editor.save"),
            Shortcut(listOf(ShortcutStroke(ShortcutKey.S, setOf(ShortcutModifier.CTRL))), projectA),
        )
        registry.register(
            ShortcutCommandId("other.close"),
            Shortcut(listOf(ShortcutStroke(ShortcutKey.W, setOf(ShortcutModifier.CTRL))), projectB),
        )
        val snapshot = registry.snapshot()
        composeRule.setContent {
            MaterialTheme {
                ShortcutKeymapHudHost(
                    snapshot = snapshot,
                    activeScope = ShortcutScope.editor(projectA, "editor"),
                    commandLabel = { it.value },
                    commandCategory = { "Editor" },
                    holdMillis = 300L,
                    modifier = Modifier.testTag("shortcut-hud").focusable(),
                ) {
                    Box { }
                }
            }
        }
        composeRule.onNodeWithTag("shortcut-hud").performKeyInput { keyDown(Key.CtrlLeft) }
        composeRule.mainClock.advanceTimeBy(350L)
        composeRule.onNodeWithText("Keyboard shortcuts").assertIsDisplayed()
        composeRule.onNodeWithText("editor.save").assertIsDisplayed()
        composeRule.onNodeWithText("other.close").assertDoesNotExist()
        composeRule.onNodeWithTag("shortcut-hud").performKeyInput { keyUp(Key.CtrlLeft) }
        registry.close()
    }
}
