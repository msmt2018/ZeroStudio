package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Additional line-level operations. All mutations use Sora Content so undo and document events
 * remain part of the editor's normal transaction pipeline.
 */
class ZeroEditorLineActions(
    private val editor: CodeEditor,
) {

    fun splitAtCursor(): Boolean {
        if (!editor.isEditable) return false
        val cursor = editor.cursor
        val position = editor.text.indexer.getCharPosition(cursor.left)
        editor.text.insert(position.line, position.column, editor.lineSeparator.content)
        return true
    }

    fun joinWithNextLine(trimLeadingWhitespace: Boolean = false): Boolean {
        if (!editor.isEditable) return false
        val content = editor.text
        val line = editor.cursor.leftLine
        if (line < 0 || line + 1 >= content.lineCount) return false

        val currentEndColumn = content.getColumnCount(line)
        val nextLine = content.getLineString(line + 1)
        val nextStartColumn = if (trimLeadingWhitespace) {
            nextLine.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) nextLine.length else it }
        } else {
            0
        }

        val separatorStart = content.getCharIndex(line, currentEndColumn)
        val nextLineStart = content.getCharIndex(line + 1, 0)
        val nextTextStart = content.getCharIndex(line + 1, nextStartColumn)
        content.beginBatchEdit()
        try {
            content.delete(separatorStart, nextTextStart)
        } finally {
            content.endBatchEdit()
        }
        editor.setSelection(line, currentEndColumn)
        return true
    }
}
