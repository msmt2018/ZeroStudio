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
package com.zerostudio.idea.actions.core.context

import com.zerostudio.idea.actions.core.identity.ActionTaskId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionContextIdentityTest {
    @Test
    fun contextIdsAcceptCanonicalNamespacedValues() {
        assertEquals("project.main", ActionContextId.of("project.main").value)
        assertEquals("editor.session_1", ActionContextId.of("editor.session_1").value)
    }

    @Test
    fun contextIdsRejectInvalidValues() {
        listOf("", "Project.main", "project..main", "project/main", "project main").forEach {
            invalid -> assertThrows(IllegalArgumentException::class.java) {
                ActionContextId.of(invalid)
            }
        }
    }

    @Test
    fun taskIdsAreUniqueAndRoundTripThroughCanonicalRepresentation() {
        val first = ActionTaskId.newId()
        val second = ActionTaskId.newId()

        assertNotEquals(first, second)
        assertEquals(first, ActionTaskId.parse(first.toString()))
        assertEquals(36, first.toString().length)
    }

    @Test
    fun taskIdsRejectNonCanonicalUuidValues() {
        listOf(
            "",
            "not-a-uuid",
            "AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA",
            "00000000-0000-0000-0000-000000000000",
            "00000000-0000-4000-7000-000000000000",
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                ActionTaskId.parse(invalid)
            }
        }
    }

    @Test
    fun revisionsAreNonNegativeAndAdvanceWithoutWrapping() {
        assertEquals(ActionRevision.ZERO, ActionRevision.of(0))
        assertEquals(ActionRevision.of(2), ActionRevision.of(1).next())
        assertTrue(ActionRevision.of(2) > ActionRevision.of(1))
        assertThrows(IllegalArgumentException::class.java) { ActionRevision.of(-1) }
        assertThrows(IllegalStateException::class.java) {
            ActionRevision.of(Long.MAX_VALUE).next()
        }
    }
}
