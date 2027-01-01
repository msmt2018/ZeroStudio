package com.zerostudio.idea.editor.api

import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import io.github.rosemoe.sora.util.IntPair
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ZeroEditorFoldingLayoutTest {

    @Test
    fun foldingFiltersVisibleRowsAndPreservesLineRows() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setWordwrap(false)
            editor.setText("zero\none\ntwo\nthree\nfour")
            val initialRows = editor.layout.rowCount

            assertTrue(editor.foldLines(1, 3))
            awaitLayout(editor)

            val layout = editor.layout
            assertEquals(initialRows - 2, layout.rowCount)
            assertEquals(0, layout.getRowCountForLine(2))
            assertEquals(0, layout.getRowCountForLine(3))
            assertEquals(4, layout.getLineNumberForRow(2))

            val rowHeight = editor.getRowHeight()
            val hit = layout.getVisualPositionForLayoutOffset(0f, rowHeight * 2f + 1f)
            assertEquals(4, hit.line)
            assertEquals(4, IntPair.getFirst(layout.getDownPosition(1, 3)))
            assertEquals(1, IntPair.getFirst(layout.getUpPosition(4, 0)))

            val iterator = layout.obtainRowIterator(0)
            val visibleLines = buildList {
                while (iterator.hasNext()) add(iterator.next().lineIndex)
            }
            assertEquals(listOf(0, 1, 4), visibleLines)
        } finally {
            editor.release()
        }
    }

    @Test
    fun hiddenLineGeometryMapsToVisibleFoldHeader() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setWordwrap(false)
            editor.setText("zero\none\ntwo\nthree\nfour")
            assertTrue(editor.foldLines(1, 3))
            awaitLayout(editor)

            val layout = editor.layout
            val hiddenLineOffset = layout.getCharLayoutOffset(2, 0)
            val foldHeaderEndOffset = layout.getCharLayoutOffset(1, 3)
            assertEquals(foldHeaderEndOffset[0], hiddenLineOffset[0], 0.01f)
            assertEquals(foldHeaderEndOffset[1], hiddenLineOffset[1], 0.01f)

            val hiddenIndex = editor.text.getCharIndex(2, 0)
            val headerEndIndex = editor.text.getCharIndex(1, 3)
            assertEquals(
                layout.getRowIndexForPosition(headerEndIndex),
                layout.getRowIndexForPosition(hiddenIndex),
            )
        } finally {
            editor.release()
        }
    }

    @Test
    fun insertingLinesBeforeFoldMovesFoldAndRebuildsLayout() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setWordwrap(false)
            editor.setText("zero\none\ntwo\nthree\nfour")
            assertTrue(editor.foldLines(2, 3))
            awaitLayout(editor)

            editor.text.insert(0, 0, "new\n")
            shadowOf(Looper.getMainLooper()).idle()
            awaitLayout(editor)

            assertEquals(listOf(ZeroEditorFoldingRange(3, 4)), editor.foldingModel.ranges())
            assertEquals(0, editor.layout.getRowCountForLine(4))
            assertEquals(5, editor.layout.getLineNumberForRow(4))
        } finally {
            editor.release()
        }
    }

    @Test
    fun editsInsideFoldExpandItToAvoidStaleHiddenRows() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setWordwrap(false)
            editor.setText("zero\none\ntwo\nthree\nfour")
            assertTrue(editor.foldLines(1, 3))
            awaitLayout(editor)

            editor.text.insert(2, 0, "changed")
            shadowOf(Looper.getMainLooper()).idle()
            awaitLayout(editor)

            assertTrue(editor.foldingModel.isEmpty)
            assertTrue((0 until editor.layout.rowCount).any { editor.layout.getLineNumberForRow(it) == 2 })
        } finally {
            editor.release()
        }
    }

    @Test
    fun replacingDocumentClearsFoldState() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("zero\none\ntwo\nthree")
            assertTrue(editor.foldLines(1, 3))
            awaitLayout(editor)

            editor.setText("replacement\ndocument")
            shadowOf(Looper.getMainLooper()).idle()
            awaitLayout(editor)

            assertTrue(editor.foldingModel.isEmpty)
            assertEquals(2, editor.layout.rowCount)
            assertFalse(editor.layout.getRowCountForLine(1) == 0)
        } finally {
            editor.release()
        }
    }

    private fun awaitLayout(editor: ZeroEditor) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!editor.isEditable && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Sora layout measurement did not finish", editor.isEditable)
    }
}
