package com.zerostudio.idea.actions.compose.menubar.registry

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionMenuBarMenuProviderTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun providerRegistrationIsClosedWhenItsCompositionScopeIsDisposed() {
        val registry = DefaultActionMenuBarRegistry()
        val definition = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("file"),
            title = "File",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.provider.file"),
                children = emptyList(),
            ),
        )
        val provider = ActionMenuBarMenuProvider { target ->
            target.register(definition)
        }

        composeRule.setContent {
            MaterialTheme {
                RegisterActionMenuBarProvider(
                    registry = registry,
                    provider = provider,
                )
            }
        }
        composeRule.runOnIdle {
            assertEquals(listOf(definition), registry.menus.value)
        }

        composeRule.setContent { MaterialTheme {} }
        composeRule.runOnIdle {
            assertEquals(emptyList<ActionMenuBarMenuDefinition>(), registry.menus.value)
            registry.close()
        }
    }
}
