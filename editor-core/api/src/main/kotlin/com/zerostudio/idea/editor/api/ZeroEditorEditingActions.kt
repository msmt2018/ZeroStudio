package com.zerostudio.idea.editor.api

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import io.github.rosemoe.sora.text.Content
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

    fun copyCurrentOrSelectedLines(): Boolean {
        val range = selectedLineRange() ?: return false
        val content = editor.text
        val copied = ZeroEditorLineRangeOperations.extract(content, range, editor.lineSeparator.content)
            ?: return false
        val clipboard = editor.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("ZeroEditor lines", copied))
        return true
    }

    fun duplicateCurrentLine(): Boolean = duplicateCurrentOrSelectedLines()

    fun duplicateCurrentOrSelectedLines(): Boolean {
        if (!editor.isEditable) return false
        val content = editor.text
        val range = selectedLineRange() ?: return false
        if (!ZeroEditorLineRangeOperations.duplicate(content, range, editor.lineSeparator.content)) {
            return false
        }
        val first = range.first + (range.last - range.first + 1)
        val last = range.last + (range.last - range.first + 1)
        editor.setSelectionRegion(first, 0, last, content.getColumnCount(last))
        return true
    }

    fun deleteCurrentLine(): Boolean = deleteCurrentOrSelectedLines()

    fun deleteCurrentOrSelectedLines(): Boolean {
        if (!editor.isEditable) return false
        val content = editor.text
        val range = selectedLineRange() ?: return false
        val targetLine = ZeroEditorLineRangeOperations.delete(content, range) ?: return false
        editor.setSelection(targetLine.coerceIn(0, content.lineCount - 1), 0)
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

internal object ZeroEditorLineRangeOperations {

    fun extract(content: Content, range: IntRange, separator: String): String? {
        if (!isValid(content, range) || separator.isEmpty()) return null
        return (range.first..range.last).joinToString(separator) { content.getLineString(it) }
    }

    fun duplicate(content: Content, range: IntRange, separator: String): Boolean {
        if (!isValid(content, range) || separator.isEmpty()) return false
        val copied = extract(content, range, separator) ?: return false
        val insertion = content.getCharIndex(range.last, content.getColumnCount(range.last))
        content.beginBatchEdit()
        try {
            content.insert(insertion, separator + copied)
        } finally {
            content.endBatchEdit()
        }
        return true
    }

    /**
     * Deletes a complete line range and returns the line that should receive the caret.
     * When deleting through EOF, the preceding line separator is included to avoid leaving an
     * artificial empty line; deleting the whole document leaves Sora's required empty line.
     */
    fun delete(content: Content, range: IntRange): Int? {
        if (!isValid(content, range)) return null
        val removesDocumentTail = range.last == content.lineCount - 1
        val start = content.getCharIndex(range.first, 0)
        val end: Int
        val deleteStart: Int
        if (!removesDocumentTail) {
            deleteStart = start
            end = content.getCharIndex(range.last + 1, 0)
        } else {
            deleteStart = if (range.first > 0) {
                content.getCharIndex(range.first - 1, content.getColumnCount(range.first - 1))
            } else {
                start
            }
            end = content.length
        }
        if (deleteStart == end) return null
        content.beginBatchEdit()
        try {
            content.delete(deleteStart, end)
        } finally {
            content.endBatchEdit()
        }
        val preferredLine = if (removesDocumentTail && range.first > 0) range.first - 1 else range.first
        return preferredLine.coerceIn(0, content.lineCount - 1)
    }

    private fun isValid(content: Content, range: IntRange): Boolean =
        range.first >= 0 &&
            range.last >= range.first &&
            range.last < content.lineCount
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
