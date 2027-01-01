package com.zerostudio.idea.editor.api

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroEditorFoldingModelTest {

    @Test
    fun nestedFoldHiddenLinesResolveToAnOutermostVisibleHeader() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(1, 8))
        model.fold(ZeroEditorFoldingRange(3, 10))

        assertEquals(1, model.visibleAnchorLine(7))
        assertEquals(1, model.visibleAnchorLine(9))
        assertEquals(0, model.visibleAnchorLine(0))
        assertEquals(11, model.visibleAnchorLine(11))
    }

    @Test
    fun foldsHideOnlyLinesAfterTheirHeaders() {
        val model = ZeroEditorFoldingModel()
        assertTrue(model.fold(ZeroEditorFoldingRange(2, 5)))

        assertFalse(model.isHidden(2))
        assertTrue(model.isHidden(3))
        assertTrue(model.isHidden(5))
        assertFalse(model.isHidden(6))
        assertArrayEquals(intArrayOf(3, 5), model.hiddenLineRanges())
    }

    @Test
    fun nestedAndTouchingFoldsMergeHiddenIntervals() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(1, 6))
        model.fold(ZeroEditorFoldingRange(3, 8))
        model.fold(ZeroEditorFoldingRange(9, 11))

        assertArrayEquals(intArrayOf(2, 8, 10, 11), model.hiddenLineRanges())
        assertEquals(9, model.nextVisibleLine(7))
        assertEquals(9, model.previousVisibleLine(10))
    }

    @Test
    fun hiddenLineNavigationPreservesVisibleLinesOutsideFoldBodies() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(3, 7))

        assertEquals(3, model.previousVisibleLine(5))
        assertEquals(8, model.nextVisibleLine(5))
        assertEquals(2, model.previousVisibleLine(2))
        assertEquals(9, model.nextVisibleLine(9))
    }

    @Test
    fun revealOpensAllRangesHidingRequestedLine() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(1, 8))
        model.fold(ZeroEditorFoldingRange(3, 5))

        assertTrue(model.reveal(4))
        assertTrue(model.ranges().isEmpty())
        assertFalse(model.isHidden(4))
        assertFalse(model.isHidden(7))
    }

    @Test
    fun revealDoesNotOpenFoldWhenRequestedLineIsItsVisibleHeader() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(1, 8))

        assertFalse(model.reveal(1))
        assertEquals(listOf(ZeroEditorFoldingRange(1, 8)), model.ranges())
    }

    @Test
    fun editAboveFoldShiftsItByNetLineDelta() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(5, 9))

        assertTrue(
            model.onLinesChanged(
                startLine = 1,
                endLine = 2,
                startColumn = 0,
                insertedLineCount = 4,
                deletedLineCount = 2,
            ),
        )

        assertEquals(listOf(ZeroEditorFoldingRange(7, 11)), model.ranges())
        assertArrayEquals(intArrayOf(8, 11), model.hiddenLineRanges())
    }

    @Test
    fun headerTextEditWithoutLineChangesPreservesFold() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(4, 10))

        assertFalse(
            model.onLinesChanged(
                startLine = 4,
                endLine = 4,
                startColumn = 3,
                insertedLineCount = 0,
                deletedLineCount = 0,
            ),
        )

        assertEquals(listOf(ZeroEditorFoldingRange(4, 10)), model.ranges())
    }

    @Test
    fun editInsideFoldOpensIt() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(2, 9))

        assertTrue(
            model.onLinesChanged(
                startLine = 5,
                endLine = 6,
                startColumn = 0,
                insertedLineCount = 1,
                deletedLineCount = 1,
            ),
        )

        assertTrue(model.isEmpty)
    }

    @Test
    fun editBelowFoldDoesNotChangeFoldVersion() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(2, 7))
        val version = model.version

        assertFalse(
            model.onLinesChanged(
                startLine = 9,
                endLine = 10,
                startColumn = 0,
                insertedLineCount = 2,
                deletedLineCount = 1,
            ),
        )

        assertEquals(version, model.version)
        assertEquals(listOf(ZeroEditorFoldingRange(2, 7)), model.ranges())
    }

    @Test
    fun returnedHiddenRangesCannotMutateModelCache() {
        val model = ZeroEditorFoldingModel()
        model.fold(ZeroEditorFoldingRange(0, 3))

        val external = model.hiddenLineRanges()
        external[0] = 99

        assertArrayEquals(intArrayOf(1, 3), model.hiddenLineRanges())
    }

    @Test
    fun versionChangesOnlyWhenFoldStateChanges() {
        val model = ZeroEditorFoldingModel()
        assertEquals(0L, model.version)
        assertTrue(model.fold(ZeroEditorFoldingRange(0, 2)))
        assertEquals(1L, model.version)
        assertFalse(model.fold(ZeroEditorFoldingRange(0, 2)))
        assertEquals(1L, model.version)
        assertTrue(model.unfold(0))
        assertEquals(2L, model.version)
    }
}
