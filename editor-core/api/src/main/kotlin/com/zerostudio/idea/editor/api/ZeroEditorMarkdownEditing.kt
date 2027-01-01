package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent

/**
 * Adds Markdown list continuation to a Sora editor without replacing its input pipeline.
 *
 * Sora explicitly requires content mutations to be deferred out of ContentChangeEvent dispatch.
 * This controller therefore posts the continuation edit to the editor View queue.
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
            continueListAt(sourceLine)
        }
    }

    private fun continueListAt(sourceLine: Int) {
        val content = editor.text
        val targetLine = sourceLine + 1
        if (sourceLine !in 0 until content.lineCount || targetLine !in 0 until content.lineCount) return

        val sourceText = content.getLineString(sourceLine)
        val continuation = ZeroEditorMarkdownPrefix.parse(sourceText) ?: return
        if (continuation.body.isBlank()) {
            val markerStart = continuation.indentation.length
            val markerEnd = sourceText.length
            if (markerStart < markerEnd) {
                content.delete(
                    content.getCharIndex(sourceLine, markerStart),
                    content.getCharIndex(sourceLine, markerEnd),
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
    )

    private val unordered = Regex("^(\\s*)([-*+])(\\s+)(.*)$")
    private val ordered = Regex("^(\\s*)([0-9]+)([.)])(\\s+)(.*)$")
    private val task = Regex("^\\[([ xX])\\](\\s+)(.*)$")

    fun isSingleLineBreak(value: String): Boolean =
        value == "\\n" || value == "\\r" || value == "\\r\\n"

    fun parse(line: String): Continuation? {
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
            return Continuation(
                indentation = indentation,
                marker = (number + 1).toString() + delimiter,
                spacing = spacing,
                taskMarker = taskMarker,
                body = body,
                nextPrefix = indentation + (number + 1) + delimiter + spacing + (taskMarker ?: ""),
            )
        }

        return null
    }
}
