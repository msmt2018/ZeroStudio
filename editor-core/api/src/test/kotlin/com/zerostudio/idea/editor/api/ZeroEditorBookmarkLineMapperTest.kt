package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroEditorBookmarkLineMapperTest {

    @Test
    fun insertionAfterBookmarkKeepsItAndShiftsFollowingLines() {
        assertEquals(
            setOf(1, 4, 5),
            ZeroEditorBookmarkLineMapper.afterInsert(setOf(1, 2, 3), 2, 4, 5),
        )
    }

    @Test
    fun insertionAtLineStartMovesBookmarkWithOriginalLine() {
        assertEquals(
            setOf(3, 4),
            ZeroEditorBookmarkLineMapper.afterInsert(setOf(2, 3), 2, 0, 4),
        )
    }

    @Test
    fun deletionCollapsesRemovedLineBookmarksAndShiftsFollowingLines() {
        assertEquals(
            setOf(1, 2, 4),
            ZeroEditorBookmarkLineMapper.afterDelete(setOf(1, 2, 3, 4, 6), 2, 4),
        )
    }

    @Test
    fun sameLineEditsDoNotChangeBookmarkLines() {
        assertEquals(
            setOf(1, 3),
            ZeroEditorBookmarkLineMapper.afterDelete(setOf(1, 3), 2, 2),
        )
        assertEquals(
            setOf(1, 3),
            ZeroEditorBookmarkLineMapper.afterInsert(setOf(1, 3), 2, 2, 2),
        )
    }
}
