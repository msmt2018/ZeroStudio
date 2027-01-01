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

    fun insert(snippet: CodeSnippet, replaceSelection: Boolean = true): Boolean {
        if (!editor.isEditable) return false

        val cursor = editor.cursor
        val start = cursor.left
        val end = cursor.right
        val selectedText = if (start < end) editor.text.substring(start, end) else ""

        if (start < end) {
            if (!replaceSelection) return false
            editor.text.delete(start, end)
        }

        if (!snippet.checkContent() || snippet.items.isEmpty()) return false
        editor.snippetController.startSnippet(start, snippet, selectedText)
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
