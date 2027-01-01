package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Inserts a matching closing tag after a newly typed '>' for a simple opening HTML/XML tag.
 *
 * It deliberately does not attempt to parse a full document: only the current line prefix is
 * inspected, bounded by the line length, and void/self-closing/declaration/closing tags are ignored.
 */
class ZeroEditorHtmlTagAutoCloser(
    private val editor: CodeEditor,
) : ZeroEditorIntelligentFeature {

    private val closed = AtomicBoolean(false)

    @Volatile
    override var isEnabled: Boolean = true

    private val subscription = editor.subscribeEvent<ContentChangeEvent> { event, _ ->
        if (closed.get() || !isEnabled || !editor.isEditable) return@subscribeEvent
        if (event.action != ContentChangeEvent.ACTION_INSERT) return@subscribeEvent
        if (event.isCausedByUndoManager) return@subscribeEvent
        if (event.changedText.toString() != ">") return@subscribeEvent

        val insertionIndex = event.changeStart.index
        val expectedCursor = insertionIndex + 1
        editor.post {
            if (closed.get() || !isEnabled || !editor.isEditable) return@post
            if (editor.cursor.left != expectedCursor) return@post

            val content = editor.text
            if (expectedCursor > content.length) return@post
            val position = content.indexer.getCharPosition(insertionIndex)
            val line = content.getLineString(position.line)
            val prefixEnd = position.column
            if (prefixEnd > line.length) return@post

            val tagName = ZeroEditorHtmlTagParser.openingTagName(line.substring(0, prefixEnd))
                ?: return@post
            val suffix = content.substring(expectedCursor, minOf(content.length, expectedCursor + tagName.length + 3))
            if (suffix.startsWith("</$tagName>")) return@post

            val closingTag = "</$tagName>"
            content.insert(position.line, position.column + 1, closingTag)
            editor.setSelection(position.line, position.column + 1)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        subscription.unsubscribe()
    }
}

/** Pure bounded parser used by the HTML tag auto-closer and its JVM tests. */
internal object ZeroEditorHtmlTagParser {

    private val openingTag = Regex("^([A-Za-z][A-Za-z0-9:_-]*)(?:\\s+[^<>]*)?$")

    private val voidElements = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link",
        "meta", "param", "source", "track", "wbr",
    )

    private fun hasUnclosedAttributeQuote(value: String): Boolean {
        var quote: Char? = null
        var escaped = false
        for (character in value) {
            if (escaped) {
                escaped = false
                continue
            }
            if (character == '\\' && quote != null) {
                escaped = true
                continue
            }
            if (quote == null && (character == '"' || character == '\\'')) {
                quote = character
            } else if (quote == character) {
                quote = null
            }
        }
        return quote != null
    }

    fun openingTagName(linePrefix: String): String? {
        if (linePrefix.isEmpty() || linePrefix.length > 8_192) return null
        val open = linePrefix.lastIndexOf('<')
        if (open < 0 || open + 1 >= linePrefix.length) return null
        val candidate = linePrefix.substring(open + 1)
        if (candidate.startsWith("/") || candidate.startsWith("!") || candidate.startsWith("?")) return null
        if (candidate.trimEnd().endsWith("/")) return null
        if (hasUnclosedAttributeQuote(candidate)) return null
        val match = openingTag.matchEntire(candidate) ?: return null
        val name = match.groupValues[1]
        if (name.lowercase() in voidElements) return null
        return name
    }
}
