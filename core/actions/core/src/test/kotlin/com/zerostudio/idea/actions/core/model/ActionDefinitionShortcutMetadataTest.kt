package com.zerostudio.idea.actions.core.model

import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionDefinitionShortcutMetadataTest {
    @Test
    fun actionDefinitionOrdersShortcutAlternativesAndEnforcesCapability() {
        val scope = ShortcutScope.application("zerostudio")
        val low = Shortcut(listOf(ShortcutStroke(ShortcutKey.P)), scope, priority = 1)
        val high = Shortcut(listOf(ShortcutStroke(ShortcutKey.O)), scope, priority = 10)
        val definition = ActionDefinition(
            id = ActionId("editor.open"),
            providerId = ActionProviderId("editor.core"),
            title = "Open",
            shortcuts = listOf(low, high),
        )
        assertEquals(listOf(high, low), definition.shortcuts)

        assertThrows(IllegalArgumentException::class.java) {
            ActionDefinition(
                id = ActionId("editor.disabled"),
                providerId = ActionProviderId("editor.core"),
                title = "Disabled",
                supportsShortcut = false,
                shortcuts = listOf(low),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionDefinition(
                id = ActionId("editor.ambiguous"),
                providerId = ActionProviderId("editor.core"),
                title = "Ambiguous",
                shortcuts = listOf(low, Shortcut(listOf(ShortcutStroke(
                    ShortcutKey.P, setOf(ShortcutModifier.SHIFT),
                )), scope, priority = 2)),
            )
        }
    }
}
