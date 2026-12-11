/*
 * Copyright (C) 2026 ZeroStudio
 *
 * This file is part of ZeroStudio.
 *
 * ZeroStudio is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, version 3 only.
 *
 * ZeroStudio is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with ZeroStudio. If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.actions.core.identity

import com.zerostudio.idea.actions.core.context.ActionContextId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionIdentityTest {

    @Test
    fun actionIdAcceptsNamespacedIdentifiersWithoutNormalization() {
        val id = ActionId.of("editor.selection.selectAll")

        assertEquals("editor.selection.selectAll", id.value)
        assertEquals("editor.selection.selectAll", id.toString())
    }

    @Test
    fun actionGroupAndProviderIdsUseTheSameCanonicalGrammar() {
        assertEquals("editor.selection", ActionGroupId.of("editor.selection").value)
        assertEquals("feature.editor", ActionProviderId.of("feature.editor").value)
        assertEquals("provider:plugin-name", ActionProviderId.of("provider:plugin-name").value)
    }

    @Test
    fun malformedIdentifiersAreRejectedAndParseReturnsNull() {
        val invalidValues = listOf("", " ", ".editor", "editor.", "editor..selection", "editor/selection", "editor selection")

        invalidValues.forEach { value ->
            assertNull(ActionId.parse(value))
            assertNull(ActionGroupId.parse(value))
            assertNull(ActionProviderId.parse(value))
            assertThrows(IllegalArgumentException::class.java) {
                ActionId.of(value)
            }
        }
    }

    @Test
    fun identifierLengthIsBounded() {
        assertEquals(256, ActionId.of("a".repeat(256)).value.length)
        assertNull(ActionId.parse("a".repeat(257)))
        assertThrows(IllegalArgumentException::class.java) {
            ActionProviderId.of("a".repeat(257))
        }
    }

    @Test
    fun taskAndContextIdsGenerateIndependentOpaqueIdentities() {
        val taskA = ActionTaskId.generate()
        val taskB = ActionTaskId.generate()
        val contextA = ActionContextId.generate()
        val contextB = ActionContextId.generate()

        assertNotEquals(taskA, taskB)
        assertNotEquals(contextA, contextB)
        assertEquals(taskA, ActionTaskId.parse(taskA.value))
        assertEquals(contextA, ActionContextId.parse(contextA.value))
        assertEquals(36, taskA.value.length)
        assertEquals(36, contextA.value.length)
    }

    @Test
    fun taskAndContextIdsRejectMalformedValues() {
        listOf("", " ", "../context", "context/", "context id").forEach { value ->
            assertNull(ActionTaskId.parse(value))
            assertNull(ActionContextId.parse(value))
            assertThrows(IllegalArgumentException::class.java) { ActionTaskId.of(value) }
            assertThrows(IllegalArgumentException::class.java) { ActionContextId.of(value) }
        }
    }

    @Test
    fun orderingIsLexicographicAndIdentityTypesRemainDistinct() {
        assertEquals(
            listOf("editor.a", "editor.b"),
            listOf(ActionId.of("editor.b"), ActionId.of("editor.a")).sorted().map(ActionId::value),
        )
        assertNotEquals(ActionId.of("editor.selection"), ActionGroupId.of("editor.selection"))
        assertNotEquals(ActionId.of("editor.selection"), ActionProviderId.of("editor.selection"))
    }
}
