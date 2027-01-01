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
            content.insert(line, column, "\n$value")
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
