package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content

/**
 * Applies a single insertion to every collapsed cursor in one Sora batch-edit transaction.
 *
 * Cursor offsets are captured before mutation and edits are applied from the end of the document
 * toward the beginning. This keeps every not-yet-processed offset stable while Sora updates the
 * canonical cursor and [ZeroEditorMultiCursorController] maps secondary cursors.
 */
object ZeroEditorMultiCursorEditing {

    /**
     * Inserts [text] at the primary and all secondary cursors.
     *
     * Returns false when cursors are selected, overlap, the controller is bound to another Content,
     * or multi-cursor settings are disabled. Empty text is rejected because it would create a
     * meaningless undo transaction.
     */
    fun insertAtAllCursors(
        content: Content,
        controller: ZeroEditorMultiCursorController,
        text: CharSequence,
    ): Boolean {
        require(text.isNotEmpty()) { "Inserted text must not be empty" }

        val offsets = controller.allCursorIndices(content) ?: return false
        if (offsets.isEmpty()) return false
        if (offsets.any { it !in 0..content.length }) return false

        content.beginBatchEdit()
        try {
            offsets.asReversed().forEach { offset ->
                val position = content.indexer.getCharPosition(offset)
                content.insert(position.line, position.column, text)
            }
        } finally {
            content.endBatchEdit()
        }
        return true
    }
}
