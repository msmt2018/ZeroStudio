package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ZeroEditorLineContentOperationsTest {

    @Test
    fun splitsAtRequestedColumnAndPreservesFollowingLines() {
        val content = Content("abcd\nnext")
        assertTrue(ZeroEditorLineContentOperations.split(content, 0, 2, "\n"))
        assertEquals("ab\ncd\nnext", content.toString())
    }

    @Test
    fun rejectsInvalidSplitCoordinatesAndSeparator() {
        val content = Content("line")
        assertFalse(ZeroEditorLineContentOperations.split(content, 1, 0, "\n"))
        assertFalse(ZeroEditorLineContentOperations.split(content, 0, 5, "\n"))
        assertFalse(ZeroEditorLineContentOperations.split(content, 0, 0, ""))
        assertEquals("line", content.toString())
    }

    @Test
    fun joinsAdjacentLinesWithoutTrimmingByDefault() {
        val content = Content("first\n  second")
        val target = ZeroEditorLineContentOperations.join(content, 0, false)
        assertEquals("first  second", content.toString())
        assertEquals(ZeroEditorLineContentOperations.CursorTarget(0, 5), target)
    }

    @Test
    fun joinsAndTrimsLeadingWhitespaceWhenRequested() {
        val content = Content("first\n  second")
        ZeroEditorLineContentOperations.join(content, 0, true)
        assertEquals("firstsecond", content.toString())
    }

    @Test
    fun joinRejectsLastLine() {
        val content = Content("only")
        assertNull(ZeroEditorLineContentOperations.join(content, 0, false))
        assertEquals("only", content.toString())
    }

    @Test
    fun movesLineDownAndUp() {
        val content = Content("alpha\nbeta\ngamma")
        val down = ZeroEditorLineContentOperations.move(content, 0, 1, "\n", 3)
        assertEquals("beta\nalpha\ngamma", content.toString())
        assertEquals(ZeroEditorLineContentOperations.CursorTarget(1, 3), down)

        val up = ZeroEditorLineContentOperations.move(content, 2, -1, "\n", 2)
        assertEquals("beta\ngamma\nalpha", content.toString())
        assertEquals(ZeroEditorLineContentOperations.CursorTarget(1, 2), up)
    }

    @Test
    fun preservesCrLfWhenMovingLines() {
        val content = Content("first\r\nsecond")
        ZeroEditorLineContentOperations.move(content, 0, 1, "\r\n", 20)
        assertEquals("second\r\nfirst", content.toString())
    }

    @Test
    fun moveRejectsDocumentBoundariesAndInvalidDirections() {
        val content = Content("first\nsecond")
        assertNull(ZeroEditorLineContentOperations.move(content, 0, -1, "\n", 0))
        assertNull(ZeroEditorLineContentOperations.move(content, 1, 1, "\n", 0))
        assertNull(ZeroEditorLineContentOperations.move(content, 0, 0, "\n", 0))
        assertNull(ZeroEditorLineContentOperations.move(content, 0, 1, "", 0))
        assertEquals("first\nsecond", content.toString())
    }

    @Test
    fun clampsCaretColumnAfterLineMove() {
        val content = Content("very-long-line\nx")
        val target = ZeroEditorLineContentOperations.move(content, 0, 1, "\n", 100)
        assertEquals(14, target?.column)
    }

    @Test
    fun movesSelectedLineBlockUpAndPreservesSelectionColumns() {
        val content = Content("before\nfirst\nsecond\nafter")
        val target = ZeroEditorLineContentOperations.moveSelectedLines(
            content = content,
            startLine = 1,
            endLine = 2,
            direction = -1,
            separator = "\n",
            startColumn = 1,
            endColumn = 3,
            endColumnIsNextLineStart = false,
        )

        assertEquals("first\nsecond\nbefore\nafter", content.toString())
        assertEquals(
            ZeroEditorLineContentOperations.SelectionTarget(0, 1, 1, 3),
            target,
        )
        content.undo()
        assertEquals("before\nfirst\nsecond\nafter", content.toString())
    }

    @Test
    fun movesSelectedLineBlockDownAndPreservesNextLineBoundary() {
        val content = Content("before\nfirst\nsecond\nafter")
        val target = ZeroEditorLineContentOperations.moveSelectedLines(
            content = content,
            startLine = 1,
            endLine = 2,
            direction = 1,
            separator = "\n",
            startColumn = 0,
            endColumn = 0,
            endColumnIsNextLineStart = true,
        )

        assertEquals("before\nafter\nfirst\nsecond", content.toString())
        assertEquals(
            ZeroEditorLineContentOperations.SelectionTarget(2, 0, 3, 6),
            target,
        )
        content.undo()
        assertEquals("before\nfirst\nsecond\nafter", content.toString())
    }

    @Test
    fun selectedLineMoveRejectsDocumentBoundariesWithoutMutation() {
        val content = Content("first\nsecond")
        assertNull(
            ZeroEditorLineContentOperations.moveSelectedLines(
                content, 0, 0, -1, "\n", 0, 3, false,
            ),
        )
        assertNull(
            ZeroEditorLineContentOperations.moveSelectedLines(
                content, 1, 1, 1, "\n", 0, 3, false,
            ),
        )
        assertEquals("first\nsecond", content.toString())
    }

}
