package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.completion.snippet.CodeSnippet
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Small lifecycle-neutral facade over Sora's native SnippetController.
 *
 * Sora owns placeholder tracking and tab-stop navigation. This facade only handles selection
 * replacement and exposes the native controller's supported navigation operations.
 */
class ZeroEditorSnippetController(
    private val editor: CodeEditor,
) {

    val isActive: Boolean
        get() = editor.snippetController.isInSnippet()

    val tabStopCount: Int
        get() = editor.snippetController.getTabStopCount()

    /**
     * Insert a validated snippet at the current cursor or replace the current selection.
     *
     * Validation deliberately precedes every document mutation. Sora's startSnippet() validates
     * again internally, but it cannot restore a selection already deleted by the caller.
     */
    fun insert(snippet: CodeSnippet, replaceSelection: Boolean = true): Boolean {
        if (!editor.isEditable) return false
        if (!snippet.checkContent() || snippet.items.isEmpty()) return false

        val cursor = editor.cursor
        val start = cursor.left().index
        val end = cursor.right().index
        if (start < 0 || end < start || end > editor.text.length) return false

        val selectedText = if (start < end) editor.text.substring(start, end) else ""
        if (start < end && !replaceSelection) return false

        val text = editor.text
        text.beginBatchEdit()
        try {
            if (start < end) {
                text.delete(start, end)
            }
            editor.snippetController.startSnippet(start, snippet, selectedText)
        } finally {
            text.endBatchEdit()
        }
        return true
    }

    fun nextTabStop(): Boolean {
        if (!isActive) return false
        editor.snippetController.shiftToNextTabStop()
        return true
    }

    fun previousTabStop(): Boolean {
        if (!isActive) return false
        editor.snippetController.shiftToPreviousTabStop()
        return true
    }

    fun cancel() {
        editor.snippetController.stopSnippet()
    }
}
