package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.zerostudio.idea.actions.compose.search.AndroidPinyinInitialsProvider
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.search.InMemoryActionHistory
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionCommandPaletteTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun paletteFindsAcronymAndDispatchesSelectedCommand() {
        val command = action("git.commit.push", "Git Commit & Push")
        var dispatched: ActionId? = null
        composeRule.setContent {
            MaterialTheme {
                ActionCommandPalette(
                    snapshot = snapshot(command),
                    history = InMemoryActionHistory(),
                    visible = true,
                    onDismissRequest = {},
                    onAction = { dispatched = it.definition.id },
                )
            }
        }

        composeRule.onNodeWithTag("action-command-palette-search").performTextInput("gcp")
        composeRule.onNodeWithText("Git Commit & Push").assertExists().performClick()
        composeRule.runOnIdle {
            assertEquals(ActionId("palette.git.commit.push"), dispatched)
        }
    }

    @Test
    fun paletteFiltersByCategoryPath() {
        val git = ResolvedActionTreeNode.Group(
            id = ActionNodeId("git.group"),
            title = "Git",
            children = listOf(action("git.commit", "Commit Changes")),
            order = 0,
        )
        val files = ResolvedActionTreeNode.Group(
            id = ActionNodeId("files.group"),
            title = "Files",
            children = listOf(action("file.open", "Open File")),
            order = 1,
        )
        composeRule.setContent {
            MaterialTheme {
                ActionCommandPalette(
                    snapshot = snapshot(git, files),
                    history = InMemoryActionHistory(),
                    visible = true,
                    onDismissRequest = {},
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("Git").assertExists().performClick()
        composeRule.onNodeWithText("Commit Changes").assertExists()
        composeRule.onNodeWithText("Open File").assertDoesNotExist()
    }

    @Test
    fun paletteUsesAndroidPinyinProviderByDefault() {
        val command = action("settings.open", "打开设置")
        composeRule.setContent {
            MaterialTheme {
                ActionCommandPalette(
                    snapshot = snapshot(command),
                    history = InMemoryActionHistory(),
                    visible = true,
                    onDismissRequest = {},
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithTag("action-command-palette-search").performTextInput("dksz")
        composeRule.onNodeWithText("打开设置").assertExists()
    }

    @Test
    fun androidIcuProviderGeneratesChinesePinyinInitials() {
        val initials = AndroidPinyinInitialsProvider().initials("打开设置")
        assertTrue(initials.contains("dksz"))
    }

    private fun action(id: String, title: String) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId("palette.$id"),
            providerId = ActionProviderId("palette.test"),
            title = title,
            surfaces = setOf(ActionSurface.COMMAND_PALETTE),
            shortcuts = listOf(
                Shortcut(
                    strokes = listOf(
                        ShortcutStroke(
                            ShortcutKey.P,
                            setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT),
                        ),
                    ),
                    scope = ShortcutScope.application("palette.test"),
                ),
            ),
        ),
        state = ActionState(),
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("palette.test"),
        contextId = ActionContextId("palette.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
