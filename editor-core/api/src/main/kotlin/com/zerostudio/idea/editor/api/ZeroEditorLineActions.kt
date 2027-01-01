package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Line-level editing operations. All mutations use Sora Content so undo and document listeners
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

    fun moveCurrentLineUp(): Boolean = moveCurrentLine(-1)

    fun moveCurrentLineDown(): Boolean = moveCurrentLine(1)

    private fun moveCurrentLine(direction: Int): Boolean {
        if (!editor.isEditable || direction !in -1..1 || direction == 0) return false
        val cursor = editor.cursor
        if (cursor.isSelected) return false

        val content = editor.text
        val line = cursor.leftLine
        val adjacentLine = line + direction
        if (line !in 0 until content.lineCount || adjacentLine !in 0 until content.lineCount) {
            return false
        }

        val firstLine = minOf(line, adjacentLine)
        val secondLine = maxOf(line, adjacentLine)
        val startIndex = content.getCharIndex(firstLine, 0)
        val endIndex = content.getCharIndex(secondLine, content.getColumnCount(secondLine))
        val firstText = content.getLineString(firstLine)
        val secondText = content.getLineString(secondLine)
        val separator = editor.lineSeparator.content
        val replacement = if (direction < 0) {
            secondText + separator + firstText
        } else {
            secondText + separator + firstText
        }

        content.replace(startIndex, endIndex, replacement)
        val targetLine = line + direction
        val targetColumn = cursor.leftColumn.coerceAtMost(content.getColumnCount(targetLine))
        editor.setSelection(targetLine, targetColumn)
        return true
    }
}
