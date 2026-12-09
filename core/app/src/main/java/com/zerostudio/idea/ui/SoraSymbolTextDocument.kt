/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.zerostudio.idea.ui

import com.zerostudio.idea.editor.ui.IDEEditor
import com.zerostudio.idea.widget.drawer.action.SymbolTextDocument
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.event.SelectionChangeEvent

/**
 * Adapts Sora's Content and cursor to the symbol module's editor-neutral UTF-16
 * document contract. The provider is evaluated for every operation so the
 * toolbar always targets the currently active editor after tab changes.
 */
internal class SoraSymbolTextDocument(
    private val editorProvider: () -> IDEEditor?,
) : SymbolTextDocument {

    private fun editor(): IDEEditor? = editorProvider()?.takeUnless { it.isReleased }
    private fun content(): Content? = editor()?.text

    override val isEditable: Boolean
        get() = editor()?.isEditable == true

    override val textLength: Int
        get() = content()?.length ?: 0

    override val lineCount: Int
        get() = content()?.lineCount ?: 0

    override val cursorOffset: Int
        get() = editor()?.cursor?.left ?: 0

    override val selectionStart: Int
        get() = editor()?.cursor?.left ?: 0

    override val selectionEnd: Int
        get() = editor()?.cursor?.right ?: 0

    override fun lineForOffset(offset: Int): Int {
        val text = content() ?: return 0
        return text.indexer.getCharPosition(offset.coerceIn(0, text.length)).line
    }

    override fun lineStartOffset(line: Int): Int {
        val text = content() ?: return 0
        val safeLine = line.coerceIn(0, text.lineCount - 1)
        return text.getCharIndex(safeLine, 0)
    }

    override fun lineEndOffset(line: Int): Int {
        val text = content() ?: return 0
        val safeLine = line.coerceIn(0, text.lineCount - 1)
        return text.getCharIndex(safeLine, text.getColumnCount(safeLine))
    }

    override fun lineText(line: Int): String {
        val text = content() ?: return ""
        if (line !in 0 until text.lineCount) return ""
        return text.getLineString(line)
    }

    override fun textBetween(start: Int, end: Int): String {
        val text = content() ?: return ""
        val safeStart = start.coerceIn(0, text.length)
        val safeEnd = end.coerceIn(safeStart, text.length)
        return text.subSequence(safeStart, safeEnd).toString()
    }

    override fun charAt(offset: Int): Char {
        val text = content() ?: return '\u0000'
        require(offset in 0 until text.length) { "Character offset is outside the document" }
        val position = text.indexer.getCharPosition(offset.coerceIn(0, text.length))
        if (position.line !in 0 until text.lineCount) return '\u0000'
        val column = position.column.coerceIn(0, text.getColumnCount(position.line))
        if (column == text.getColumnCount(position.line)) return '\n'
        return text.charAt(position.line, column)
    }

    override fun replace(start: Int, end: Int, replacement: String): Boolean {
        val activeEditor = editor() ?: return false
        if (!activeEditor.isEditable) return false
        val text = activeEditor.text
        if (start !in 0..text.length || end !in start..text.length) return false
        text.replace(start, end, replacement)
        return true
    }

    override fun setSelection(start: Int, end: Int) {
        val activeEditor = editor() ?: return
        val text = activeEditor.text
        val safeStart = start.coerceIn(0, text.length)
        val safeEnd = end.coerceIn(safeStart, text.length)
        val startPosition = text.indexer.getCharPosition(safeStart)
        val endPosition = text.indexer.getCharPosition(safeEnd)
        activeEditor.setSelectionRegion(
            startPosition.line,
            startPosition.column,
            endPosition.line,
            endPosition.column,
            false,
            SelectionChangeEvent.CAUSE_UNKNOWN,
        )
    }

    override fun beginEditTransaction() {
        editor()?.text?.beginBatchEdit()
    }

    override fun endEditTransaction(commit: Boolean) {
        editor()?.text?.endBatchEdit()
    }
}
