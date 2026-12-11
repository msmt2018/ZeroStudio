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
package com.zerostudio.idea.actions.core.definition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionDefinitionContractsTest {
    @Test
    fun capabilitiesAreImmutableAndValueBased() {
        val source = mutableListOf(ActionCapability.BATCH_EXECUTION)
        val capabilities = ActionCapabilities.from(source)
        source += ActionCapability.COMMAND_PALETTE

        assertTrue(ActionCapability.BATCH_EXECUTION in capabilities)
        assertFalse(ActionCapability.COMMAND_PALETTE in capabilities)
        assertEquals(
            ActionCapabilities.of(ActionCapability.BATCH_EXECUTION),
            capabilities,
        )
        assertNotSame(ActionCapabilities.NONE, ActionCapabilities.from(emptyList()))
        assertEquals(ActionCapabilities.NONE, ActionCapabilities.from(emptyList()))
    }

    @Test
    fun capabilitiesSupportImmutableAddAndRemove() {
        val initial = ActionCapabilities.of(ActionCapability.KEYBOARD_SHORTCUT)
        val expanded = initial + ActionCapability.COMMAND_PALETTE

        assertFalse(ActionCapability.COMMAND_PALETTE in initial)
        assertTrue(ActionCapability.COMMAND_PALETTE in expanded)
        assertEquals(initial, expanded - ActionCapability.COMMAND_PALETTE)
    }

    @Test
    fun parametersProvideTypedLookupAndImmutableSnapshots() {
        val title = ActionParameterKey.of<String>("editor.title")
        val line = ActionParameterKey.of<Int>("editor.line")
        val builder = ActionParameters.builder()
            .put(title, "MainActivity")
            .put(line, 42)

        val parameters = builder.build()

        assertEquals("MainActivity", parameters[title])
        assertEquals(42, parameters.require(line))
        assertEquals(2, parameters.size)
        assertTrue(title in parameters)
        assertThrows(IllegalStateException::class.java) { builder.put(line, 43) }
    }

    @Test
    fun parameterIdsCannotBeReusedWithDifferentTypes() {
        val stringKey = ActionParameterKey.of<String>("editor.value")
        val integerKey = ActionParameterKey.of<Int>("editor.value")

        assertThrows(IllegalArgumentException::class.java) {
            ActionParameters.builder()
                .put(stringKey, "value")
                .put(integerKey, 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionParameters.builder().put(stringKey, "value").build()[integerKey]
        }
    }

    @Test
    fun missingRequiredParameterFailsExplicitly() {
        val key = ActionParameterKey.of<String>("editor.file")
        assertThrows(NoSuchElementException::class.java) {
            ActionParameters.EMPTY.require(key)
        }
        assertFalse(key in ActionParameters.EMPTY)
    }

    @Test
    fun parameterKeyValidationUsesCanonicalIdentifierRules() {
        assertThrows(IllegalArgumentException::class.java) {
            ActionParameterKey.of<String>("Editor.File")
        }
    }
}
