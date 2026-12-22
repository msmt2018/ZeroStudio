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

package com.zerostudio.idea.actions.core.context

import com.zerostudio.idea.actions.core.model.ActionRevision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionRevisionTest {

    @Test
    fun zeroAndNextProvideMonotonicRevisions() {
        assertEquals(0L, ActionRevision.ZERO.value)
        assertEquals(1L, ActionRevision.ZERO.next().value)
        assertEquals(3L, ActionRevision.of(1L).next().next().value)
    }

    @Test
    fun comparisonIsStrictAndStable() {
        val older = ActionRevision.of(4L)
        val current = ActionRevision.of(5L)

        assertTrue(current.isNewerThan(older))
        assertTrue(older.isOlderThan(current))
        assertFalse(older.isNewerThan(current))
        assertEquals(0, current.compareTo(ActionRevision.of(5L)))
    }

    @Test
    fun negativeRevisionsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            ActionRevision.of(-1L)
        }
    }

    @Test
    fun incrementFailsInsteadOfOverflowing() {
        assertThrows(IllegalStateException::class.java) {
            ActionRevision.of(Long.MAX_VALUE).next()
        }
    }
}
