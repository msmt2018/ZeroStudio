package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent

/**
 * Adds Markdown list and blockquote continuation to a Sora editor without replacing its input
 * pipeline. Sora requires content mutations to be deferred out of ContentChangeEvent dispatch,
 * so continuation edits are posted to the editor View queue.
 */
class ZeroEditorMarkdownEditing(
    private val editor: CodeEditor,
) : ZeroEditorIntelligentFeature {

    override var isEnabled: Boolean = true

    private var disposed = false

    private val subscription = editor.subscribeEvent<ContentChangeEvent> { event, _ ->
        if (disposed || !isEnabled || !editor.isEditable) return@subscribeEvent
        if (event.action != ContentChangeEvent.ACTION_INSERT) return@subscribeEvent
        if (event.isCausedByUndoManager) return@subscribeEvent
        if (!ZeroEditorMarkdownPrefix.isSingleLineBreak(event.changedText.toString())) return@subscribeEvent

        val sourceLine = event.changeStart.line
        editor.post {
            if (disposed || !isEnabled || !editor.isEditable) return@post
            continueAt(sourceLine)
        }
    }

    private fun continueAt(sourceLine: Int) {
        val content = editor.text
        val targetLine = sourceLine + 1
        if (sourceLine !in 0 until content.lineCount || targetLine !in 0 until content.lineCount) return

        val sourceText = content.getLineString(sourceLine)
        val continuation = ZeroEditorMarkdownPrefix.parse(sourceText) ?: return
        if (continuation.body.isBlank()) {
            if (continuation.emptyLineRemovalStart < sourceText.length) {
                content.delete(
                    content.getCharIndex(sourceLine, continuation.emptyLineRemovalStart),
                    content.getCharIndex(sourceLine, sourceText.length),
                )
            }
            return
        }

        content.insert(targetLine, 0, continuation.nextPrefix)
    }

    override fun close() {
        if (disposed) return
        disposed = true
        subscription.unsubscribe()
    }
}

/** Pure Markdown prefix parsing, intentionally independent of Android and editor state. */
internal object ZeroEditorMarkdownPrefix {

    data class Continuation(
        val indentation: String,
        val marker: String,
        val spacing: String,
        val taskMarker: String?,
        val body: String,
        val nextPrefix: String,
        /** Start offset of the prefix to remove when Enter is pressed on an empty item. */
        val emptyLineRemovalStart: Int = indentation.length,
    )

    private const val MAX_NESTING_DEPTH = 64

    private val unordered = Regex("^([ \\t]*)([-*+])([ \\t]+)(.*)$")
    private val ordered = Regex("^([ \\t]*)([0-9]+)([.)])([ \\t]+)(.*)$")
    private val task = Regex("^\\[([ xX])\\]([ \\t]+)(.*)$")

    fun isSingleLineBreak(value: String): Boolean =
        value == "\n" || value == "\r" || value == "\r\n"

    fun parse(line: String): Continuation? = parse(line, 0)

    private fun parse(line: String, depth: Int): Continuation? {
        if (depth > MAX_NESTING_DEPTH) return null

        val quote = parseBlockquotePrefix(line)
        if (quote != null) {
            val nested = parse(line.substring(quote.length), depth + 1)
            if (nested != null) {
                return Continuation(
                    indentation = "",
                    marker = quote,
                    spacing = "",
                    taskMarker = nested.taskMarker,
                    body = nested.body,
                    nextPrefix = quote + nested.nextPrefix,
                    emptyLineRemovalStart = 0,
                )
            }
            return Continuation(
                indentation = "",
                marker = quote,
                spacing = "",
                taskMarker = null,
                body = line.substring(quote.length),
                nextPrefix = quote,
                emptyLineRemovalStart = 0,
            )
        }

        unordered.matchEntire(line)?.let { match ->
            val indentation = match.groupValues[1]
            val marker = match.groupValues[2]
            val spacing = match.groupValues[3]
            val rawBody = match.groupValues[4]
            val taskMatch = task.matchEntire(rawBody)
            val taskMarker = taskMatch?.let { "[ ]" + it.groupValues[2] }
            val body = taskMatch?.groupValues?.get(3) ?: rawBody
            val nextPrefix = indentation + marker + spacing + (taskMarker ?: "")
            return Continuation(indentation, marker, spacing, taskMarker, body, nextPrefix)
        }

        ordered.matchEntire(line)?.let { match ->
            val indentation = match.groupValues[1]
            val number = match.groupValues[2].toIntOrNull() ?: return null
            if (number == Int.MAX_VALUE) return null
            val delimiter = match.groupValues[3]
            val spacing = match.groupValues[4]
            val rawBody = match.groupValues[5]
            val taskMatch = task.matchEntire(rawBody)
            val taskMarker = taskMatch?.let { "[ ]" + it.groupValues[2] }
            val body = taskMatch?.groupValues?.get(3) ?: rawBody
            val nextNumber = number + 1
            return Continuation(
                indentation = indentation,
                marker = nextNumber.toString() + delimiter,
                spacing = spacing,
                taskMarker = taskMarker,
                body = body,
                nextPrefix = indentation + nextNumber + delimiter + spacing + (taskMarker ?: ""),
            )
        }

        return null
    }

    /**
     * Returns the complete leading blockquote marker run, including its indentation and separator
     * whitespace. Adjacent markers such as `>>` are normalized to readable `> > `.
     */
    private fun parseBlockquotePrefix(line: String): String? {
        var index = 0
        while (index < line.length && (line[index] == ' ' || line[index] == '\\t')) index++
        if (index >= line.length || line[index] != '>') return null

        val prefix = StringBuilder(line.substring(0, index))
        while (index < line.length && line[index] == '>') {
            prefix.append('>')
            index++
            val whitespaceStart = index
            while (index < line.length && (line[index] == ' ' || line[index] == '\\t')) index++
            if (index == whitespaceStart || index < line.length && line[index] == '>') {
                prefix.append(' ')
            } else {
                prefix.append(line.substring(whitespaceStart, index))
            }
        }
        return prefix.toString()
    }
}
