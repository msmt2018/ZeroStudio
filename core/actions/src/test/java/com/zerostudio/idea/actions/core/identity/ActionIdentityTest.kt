/*
 * This file is part of ZeroStudio.
 *
 * ZeroStudio is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * ZeroStudio is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with ZeroStudio. If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.actions.core.identity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionIdentityTest {
    @Test
    fun acceptsCanonicalNamespacedIdentifiers() {
        assertEquals("editor.selection.selectAll", ActionId.of("editor.selection.selectAll").value)
        assertEquals("editor.selection", ActionGroupId.of("editor.selection").value)
        assertEquals("core.editor", ActionProviderId.of("core.editor").value)
    }

    @Test
    fun identityDomainsRemainTypeDistinct() {
        val actionId = ActionId.of("editor.selection")
        val groupId = ActionGroupId.of("editor.selection")
        val providerId = ActionProviderId.of("editor.selection")

        assertEquals(actionId.value, groupId.value)
        assertEquals(groupId.value, providerId.value)
    }

    @Test
    fun rejectsNonCanonicalIdentifiers() {
        val invalidValues = listOf(
            "",
            " ",
            " Editor.select",
            "Editor.select",
            "editor..select",
            ".editor.select",
            "editor.select.",
            "editor/selection",
            "editor selection",
            "1editor.select",
            "editor.\$select",
            "editor." + "a".repeat(192),
        )

        invalidValues.forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { ActionId.of(value) }
            assertThrows(IllegalArgumentException::class.java) { ActionGroupId.of(value) }
            assertThrows(IllegalArgumentException::class.java) { ActionProviderId.of(value) }
        }
    }

    @Test
    fun acceptsMaximumLengthIdentifier() {
        val value = "a." + "b".repeat(190)
        assertEquals(192, ActionId.of(value).value.length)
    }

    @Test
    fun preservesCanonicalValueWithoutNormalization() {
        val value = "editor.file.open"
        assertEquals(value, ActionId.of(value).toString())
    }
}
