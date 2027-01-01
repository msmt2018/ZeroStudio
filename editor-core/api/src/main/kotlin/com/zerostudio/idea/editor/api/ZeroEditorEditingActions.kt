package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Editor-local editing operations built on Sora's native Content and cursor APIs.
 *
 * Every content mutation is performed through Sora Content so its undo manager and document
 * listeners continue to observe the edit. This class does not own the editor View.
 */
class ZeroEditorEditingActions(
    private val editor: CodeEditor,
) {

    fun duplicateCurrentLine(): Boolean {
        if (!editor.isEditable) return false
        val content = editor.text
        val line = editor.cursor.leftLine
        if (line !in 0 until content.lineCount) return false

        val value = content.getLineString(line)
        val column = content.getColumnCount(line)
        content.beginBatchEdit()
        try {
            content.insert(line, column, editor.lineSeparator.content + value)
        } finally {
            content.endBatchEdit()
        }
        editor.setSelection(line + 1, column)
        return true
    }

    fun deleteCurrentLine(): Boolean {
        if (!editor.isEditable) return false
        val content = editor.text
        val line = editor.cursor.leftLine
        val lineCount = content.lineCount
        if (line !in 0 until lineCount) return false

        val start = content.getCharIndex(line, 0)
        val end =
            if (line + 1 < lineCount) {
                content.getCharIndex(line + 1, 0)
            } else {
                content.length
            }
        val deleteStart =
            if (line == lineCount - 1 && line > 0) {
                content.getCharIndex(line - 1, content.getColumnCount(line - 1))
            } else {
                start
            }
        if (deleteStart == end) return false

        content.delete(deleteStart, end)
        val targetLine = (line - if (line == lineCount - 1 && line > 0) 1 else 0)
            .coerceIn(0, content.lineCount - 1)
        editor.setSelection(targetLine, 0)
        return true
    }

    /**
     * Sorts the current line or all lines touched by the current selection.
     *
     * A selection ending at column zero does not include the following line, matching the usual
     * editor convention for line-wise actions.
     */
    fun sortCurrentOrSelectedLines(
        ascending: Boolean = true,
        caseSensitive: Boolean = true,
    ): Boolean {
        if (!editor.isEditable) return false
        val content = editor.text
        val range = selectedLineRange() ?: return false
        if (range.first !in 0 until content.lineCount || range.last !in range.first until content.lineCount) {
            return false
        }
        if (range.first == range.last) return false

        val lines = (range.first..range.last).map(content::getLineString)
        val sorted = ZeroEditorLineSorting.sort(lines, ascending, caseSensitive)
        if (sorted == lines) return false

        val start = content.getCharIndex(range.first, 0)
        val end = content.getCharIndex(range.last, content.getColumnCount(range.last))
        content.replace(start, end, sorted.joinToString(editor.lineSeparator.content))
        return true
    }

    /** Moves the caret to a one-based line number and a zero-based column. */
    fun goToLine(lineNumber: Int, column: Int = 0): Boolean {
        if (lineNumber !in 1..editor.text.lineCount || column < 0) return false
        val line = lineNumber - 1
        editor.setSelection(line, column.coerceAtMost(editor.text.getColumnCount(line)))
        return true
    }

    private fun selectedLineRange(): IntRange? {
        val content = editor.text
        if (!editor.isTextSelected) {
            val line = editor.cursor.leftLine
            return if (line in 0 until content.lineCount) line..line else null
        }

        val range = editor.cursorRange
        val start = content.indexer.getCharPosition(range.startIndex)
        val end = content.indexer.getCharPosition(range.endIndex)
        val lastLine = if (end.line > start.line && end.column == 0) end.line - 1 else end.line
        if (lastLine < start.line) return null
        return start.line..lastLine
    }

    fun indentCurrentOrSelectedLines(): Boolean {
        if (!editor.isEditable) return false
        editor.indentLines(false)
        return true
    }

    fun unindentCurrentOrSelectedLines(): Boolean {
        if (!editor.isEditable) return false
        editor.unindentSelection()
        return true
    }

    fun transformSelectedText(transform: ZeroEditorTextTransform): Boolean {
        if (!editor.isEditable || !editor.isTextSelected) return false
        val range = editor.cursorRange
        val start = range.startIndex
        val end = range.endIndex
        if (start < 0 || end <= start || end > editor.text.length) return false

        val selected = editor.text.substring(start, end)
        val replacement = ZeroEditorTextTransforms.apply(selected, transform)

        editor.text.replace(start, end, replacement)
        val newEnd = start + replacement.length
        val startPosition = editor.text.indexer.getCharPosition(start)
        val endPosition = editor.text.indexer.getCharPosition(newEnd)
        editor.setSelectionRegion(
            startPosition.line,
            startPosition.column,
            endPosition.line,
            endPosition.column,
        )
        return true
    }
}

enum class ZeroEditorTextTransform {
    UPPERCASE,
    LOWERCASE,
    TOGGLE_CASE,
    REVERSE,
}

/** Pure text transformations, kept separate so they can be tested without an Android View. */
internal object ZeroEditorTextTransforms {

    fun apply(value: String, transform: ZeroEditorTextTransform): String =
        when (transform) {
            ZeroEditorTextTransform.UPPERCASE -> value.uppercase()
            ZeroEditorTextTransform.LOWERCASE -> value.lowercase()
            ZeroEditorTextTransform.TOGGLE_CASE -> value.map { character ->
                when {
                    character.isLowerCase() -> character.uppercaseChar()
                    character.isUpperCase() -> character.lowercaseChar()
                    else -> character
                }
            }.joinToString(separator = "")
            ZeroEditorTextTransform.REVERSE -> value.reversed()
        }
}


/** Stable, locale-independent line sorting shared by the editor action and JVM tests. */
internal object ZeroEditorLineSorting {

    fun sort(
        lines: List<String>,
        ascending: Boolean = true,
        caseSensitive: Boolean = true,
    ): List<String> {
        val comparator = if (caseSensitive) {
            Comparator.naturalOrder<String>()
        } else {
            String.CASE_INSENSITIVE_ORDER
        }
        return lines.sortedWith(if (ascending) comparator else comparator.reversed())
    }
}
