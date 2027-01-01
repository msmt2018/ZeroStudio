package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content

/**
 * Applies multi-cursor edits through Sora Content so document listeners and the native undo manager
 * observe every mutation. All edits are performed from the end of the document toward the start.
 */
object ZeroEditorMultiCursorEditing {

    /** Inserts [text] at every collapsed cursor in one Sora batch-edit transaction. */
    fun insertAtAllCursors(
        content: Content,
        controller: ZeroEditorMultiCursorController,
        text: CharSequence,
    ): Boolean {
        require(text.isNotEmpty()) { "Inserted text must not be empty" }
        val offsets = controller.allCursorIndices(content) ?: return false
        if (offsets.isEmpty() || offsets.any { it !in 0..content.length }) return false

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

    /** Deletes every non-empty primary or secondary selection, merging overlapping ranges. */
    fun deleteSelectionsAtAllCursors(
        content: Content,
        controller: ZeroEditorMultiCursorController,
    ): Boolean {
        val ranges = normalizedSelectionRanges(content, controller) ?: return false
        if (ranges.isEmpty()) return false

        content.beginBatchEdit()
        try {
            ranges.asReversed().forEach { range -> content.delete(range.first, range.second) }
        } finally {
            content.endBatchEdit()
        }
        return true
    }

    /**
     * Replaces every non-empty primary or secondary selection with [replacement].
     *
     * Overlapping or adjacent ranges are merged to avoid deleting or replacing the same document
     * region more than once. Empty replacement is equivalent to [deleteSelectionsAtAllCursors].
     */
    fun replaceSelectionsAtAllCursors(
        content: Content,
        controller: ZeroEditorMultiCursorController,
        replacement: CharSequence,
    ): Boolean {
        val ranges = normalizedSelectionRanges(content, controller) ?: return false
        if (ranges.isEmpty()) return false

        content.beginBatchEdit()
        try {
            ranges.asReversed().forEach { (start, end) ->
                content.delete(start, end)
                if (replacement.isNotEmpty()) {
                    val position = content.indexer.getCharPosition(start)
                    content.insert(position.line, position.column, replacement)
                }
            }
        } finally {
            content.endBatchEdit()
        }
        return true
    }

    private fun normalizedSelectionRanges(
        content: Content,
        controller: ZeroEditorMultiCursorController,
    ): List<Pair<Int, Int>>? {
        val ranges = controller.selectionRanges(content) ?: return null
        if (ranges.any { it.startIndex < 0 || it.endIndex > content.length || it.startIndex >= it.endIndex }) {
            return null
        }
        if (ranges.isEmpty()) return emptyList()

        val sorted = ranges.map { it.startIndex to it.endIndex }.sortedBy { it.first }
        val merged = ArrayList<Pair<Int, Int>>(sorted.size)
        sorted.forEach { range ->
            val previous = merged.lastOrNull()
            if (previous != null && range.first <= previous.second) {
                merged[merged.lastIndex] = previous.first to maxOf(previous.second, range.second)
            } else {
                merged += range
            }
        }
        return merged
    }
}
