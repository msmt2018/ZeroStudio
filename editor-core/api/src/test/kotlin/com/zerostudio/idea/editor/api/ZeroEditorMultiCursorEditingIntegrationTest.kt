package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ZeroEditorMultiCursorEditingIntegrationTest {

    @Test
    fun imeCommitReplacesPrimaryAndSecondarySelectionsInOneDocumentBatch() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("one two one")
            editor.applySettings(
                ZeroEditorSettings(
                    multiCursor = ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8),
                ),
            )
            editor.text.cursor.setLeft(0, 0)
            editor.text.cursor.setRight(0, 3)
            assertEquals(true, editor.multiCursorController.addSelectionAt(8, 11) != null)

            editor.commitText("X")

            assertEquals("X two X", editor.text.toString())
            assertEquals(true, editor.canUndo())
            editor.undo()
            assertEquals("one two one", editor.text.toString())
        } finally {
            editor.release()
        }
    }

    @Test
    fun backspaceDeletesAtPrimaryAndSecondaryCursors() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("abcd efgh")
            editor.applySettings(
                ZeroEditorSettings(
                    multiCursor = ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8),
                ),
            )
            editor.text.cursor.set(0, 4)
            assertEquals(true, editor.multiCursorController.addCursorAt(9) != null)

            editor.deleteText()

            assertEquals("abc efg", editor.text.toString())
        } finally {
            editor.release()
        }
    }
}
