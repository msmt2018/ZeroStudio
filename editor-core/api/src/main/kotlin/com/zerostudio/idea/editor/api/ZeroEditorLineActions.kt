package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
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
        val position = editor.text.indexer.getCharPosition(editor.cursor.left)
        return ZeroEditorLineContentOperations.split(
            editor.text,
            position.line,
            position.column,
            editor.lineSeparator.content,
        )
    }

    fun joinWithNextLine(trimLeadingWhitespace: Boolean = false): Boolean {
        if (!editor.isEditable) return false
        val target = ZeroEditorLineContentOperations.join(
            editor.text,
            editor.cursor.leftLine,
            trimLeadingWhitespace,
        ) ?: return false
        editor.setSelection(target.line, target.column)
        return true
    }

    fun moveCurrentLineUp(): Boolean = moveCurrentLine(-1)

    fun moveCurrentLineDown(): Boolean = moveCurrentLine(1)

    private fun moveCurrentLine(direction: Int): Boolean {
        if (!editor.isEditable || direction !in -1..1 || direction == 0) return false

        if (editor.cursor.isSelected) {
            val cursor = editor.cursor
            val startLine = cursor.leftLine
            val endLine = if (cursor.rightLine > startLine && cursor.rightColumn == 0) {
                cursor.rightLine - 1
            } else {
                cursor.rightLine
            }
            val target = ZeroEditorLineContentOperations.moveSelectedLines(
                content = editor.text,
                startLine = startLine,
                endLine = endLine,
                direction = direction,
                separator = editor.lineSeparator.content,
                startColumn = cursor.leftColumn,
                endColumn = cursor.rightColumn,
                endColumnIsNextLineStart = endLine != cursor.rightLine,
            ) ?: return false
            editor.setSelectionRegion(
                target.startLine,
                target.startColumn,
                target.endLine,
                target.endColumn,
            )
            return true
        }

        val target = ZeroEditorLineContentOperations.move(
            content = editor.text,
            line = editor.cursor.leftLine,
            direction = direction,
            separator = editor.lineSeparator.content,
            column = editor.cursor.leftColumn,
        ) ?: return false
        editor.setSelection(target.line, target.column)
        return true
    }
}

/** Content-only operations are independently testable without constructing an Android View. */
internal object ZeroEditorLineContentOperations {

    data class SelectionTarget(
        val startLine: Int,
        val startColumn: Int,
        val endLine: Int,
        val endColumn: Int,
    )

    data class CursorTarget(
        val line: Int,
        val column: Int,
    )

    fun split(
        content: Content,
        line: Int,
        column: Int,
        separator: String,
    ): Boolean {
        if (line !in 0 until content.lineCount || column !in 0..content.getColumnCount(line)) return false
        if (separator.isEmpty()) return false
        content.insert(line, column, separator)
        return true
    }

    fun join(
        content: Content,
        line: Int,
        trimLeadingWhitespace: Boolean,
    ): CursorTarget? {
        if (line !in 0 until content.lineCount || line + 1 >= content.lineCount) return null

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
        return CursorTarget(line, currentEndColumn)
    }

    fun moveSelectedLines(
        content: Content,
        startLine: Int,
        endLine: Int,
        direction: Int,
        separator: String,
        startColumn: Int,
        endColumn: Int,
        endColumnIsNextLineStart: Boolean,
    ): SelectionTarget? {
        if (direction !in -1..1 || direction == 0 || separator.isEmpty()) return null
        if (startLine !in 0 until content.lineCount || endLine !in startLine until content.lineCount) return null
        if (startColumn !in 0..content.getColumnCount(startLine)) return null
        if (endColumn < 0) return null

        val adjacentLine = if (direction < 0) startLine - 1 else endLine + 1
        if (adjacentLine !in 0 until content.lineCount) return null

        val selectedLines = ArrayList<String>(endLine - startLine + 1)
        for (line in startLine..endLine) {
            selectedLines.add(content.getLineString(line))
        }
        val selectedText = selectedLines.joinToString(separator)
        val adjacentText = content.getLineString(adjacentLine)

        val regionStartLine = minOf(startLine, adjacentLine)
        val regionEndLine = maxOf(endLine, adjacentLine)
        val regionStartColumn = 0
        val regionEndColumn = content.getColumnCount(regionEndLine)
        val replacement = if (direction < 0) {
            selectedText + separator + adjacentText
        } else {
            adjacentText + separator + selectedText
        }

        content.beginBatchEdit()
        try {
            content.replace(
                regionStartLine,
                regionStartColumn,
                regionEndLine,
                regionEndColumn,
                replacement,
            )
        } finally {
            content.endBatchEdit()
        }

        val movedStartLine = startLine + direction
        val movedEndLine = endLine + direction
        val safeStartColumn = startColumn.coerceIn(0, content.getColumnCount(movedStartLine))
        val requestedEndLine = if (endColumnIsNextLineStart) movedEndLine + 1 else movedEndLine
        val safeEndLine = requestedEndLine.coerceAtMost(content.lineCount - 1)
        val safeEndColumn = when {
            endColumnIsNextLineStart && requestedEndLine >= content.lineCount ->
                content.getColumnCount(safeEndLine)
            endColumnIsNextLineStart -> 0
            else -> endColumn.coerceIn(0, content.getColumnCount(safeEndLine))
        }
        return SelectionTarget(movedStartLine, safeStartColumn, safeEndLine, safeEndColumn)
    }

    fun move(
        content: Content,
        line: Int,
        direction: Int,
        separator: String,
        column: Int,
    ): CursorTarget? {
        if (direction !in -1..1 || direction == 0 || separator.isEmpty()) return null
        val adjacentLine = line + direction
        if (line !in 0 until content.lineCount || adjacentLine !in 0 until content.lineCount) return null

        val firstLine = minOf(line, adjacentLine)
        val secondLine = maxOf(line, adjacentLine)
        val startIndex = content.getCharIndex(firstLine, 0)
        val endIndex = content.getCharIndex(secondLine, content.getColumnCount(secondLine))
        val firstText = content.getLineString(firstLine)
        val secondText = content.getLineString(secondLine)
        content.replace(startIndex, endIndex, secondText + separator + firstText)

        val targetLine = line + direction
        return CursorTarget(targetLine, column.coerceIn(0, content.getColumnCount(targetLine)))
    }
}
