package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentListener
import java.util.concurrent.atomic.AtomicLong

/** Immutable description of one secondary, collapsed cursor. */
data class ZeroEditorCursorSnapshot(
    val id: Long,
    val index: Int,
    val line: Int,
    val column: Int,
)

/**
 * Tracks secondary Sora cursors against Content mutations.
 *
 * Content internally updates only its canonical cursor. This controller therefore snapshots
 * secondary cursor offsets before each mutation and maps them after the corresponding callback.
 * It deliberately does not implement drawing, hit testing, IME, selection ranges or multi-edit.
 */
class ZeroEditorMultiCursorController(
    private val contentProvider: () -> Content,
    private val settingsProvider: () -> ZeroEditorMultiCursorSettings,
    private val onCursorsChanged: () -> Unit = {},
) : ContentListener, AutoCloseable {

    private data class TrackedCursor(
        val id: Long,
        val cursor: ZeroEditorCursor,
    )

    private data class PendingMutation(
        val lineStarts: IntArray,
        val cursorIndices: List<Pair<TrackedCursor, Int>>,
    )

    private val lock = Any()
    private val nextId = AtomicLong(1L)
    private val cursors = ArrayList<TrackedCursor>()
    private var boundContent: Content? = null
    private var pendingMutation: PendingMutation? = null
    private var closed = false

    /** Adds a collapsed secondary cursor at an absolute UTF-16 document index. */
    fun addCursorAt(index: Int): ZeroEditorCursorSnapshot? = synchronized(lock) {
        checkOpen()
        val content = ensureBound()
        val settings = settingsProvider()
        if (!settings.enabled || cursors.size + 1 >= settings.maximumCursorCount) return null
        require(index in 0..content.length) { "Cursor index is outside the document" }

        val primary = content.cursor
        if (primary != null) {
            val primaryStart = minOf(primary.left, primary.right)
            val primaryEnd = maxOf(primary.left, primary.right)
            if (index in primaryStart..primaryEnd) return null
        }
        if (cursors.any { it.cursor.left == index && it.cursor.right == index }) return null

        val position = content.indexer.getCharPosition(index)
        val cursor = ZeroEditorCursor(content).apply { set(position.line, position.column) }
        val tracked = TrackedCursor(nextId.getAndIncrement(), cursor)
        cursors += tracked
        onCursorsChanged()
        snapshotOf(tracked)
    }

    /** Adds a collapsed secondary cursor at a line and column. */
    fun addCursorAt(line: Int, column: Int): ZeroEditorCursorSnapshot? = synchronized(lock) {
        val content = ensureBound()
        require(line in 0 until content.lineCount) { "Line is outside the document" }
        require(column in 0..content.getColumnCount(line)) { "Column is outside the line" }
        addCursorAt(content.indexer.getCharIndex(line, column))
    }

    /** Removes a secondary cursor. The primary Sora cursor cannot be removed here. */
    fun removeCursor(id: Long): Boolean = synchronized(lock) {
        checkOpen()
        ensureBound()
        val index = cursors.indexOfFirst { it.id == id }
        if (index < 0) return false
        cursors.removeAt(index)
        onCursorsChanged()
        true
    }

    /** Removes all secondary cursors while preserving the editor's canonical Sora cursor. */
    fun clearSecondaryCursors() = synchronized(lock) {
        checkOpen()
        ensureBound()
        val hadCursors = cursors.isNotEmpty()
        cursors.clear()
        pendingMutation = null
        if (hadCursors) onCursorsChanged()
    }

    /** Returns an immutable, document-order snapshot of all secondary cursors. */
    fun snapshot(): List<ZeroEditorCursorSnapshot> = synchronized(lock) {
        checkOpen()
        ensureBound()
        cursors.map(::snapshotOf).sortedBy(ZeroEditorCursorSnapshot::index)
    }

    /**
     * Returns the primary and secondary collapsed cursor offsets in ascending document order.
     * A null result means the primary cursor is selected or two cursors overlap.
     */
    fun allCursorIndices(expectedContent: Content? = null): List<Int>? = synchronized(lock) {
        checkOpen()
        val content = ensureBound()
        if (expectedContent != null && expectedContent !== content) return null
        val settings = settingsProvider()
        if (!settings.enabled) return null
        val primary = content.cursor ?: return null
        if (primary.isSelected()) return null

        val indices = ArrayList<Int>(cursors.size + 1)
        indices += primary.right
        cursors.forEach { tracked ->
            if (tracked.cursor.isSelected()) return null
            indices += tracked.cursor.right
        }
        if (indices.size > settings.maximumCursorCount) return null
        if (indices.toSet().size != indices.size) return null
        indices.sorted()
    }

    fun cursor(id: Long): ZeroEditorCursor? = synchronized(lock) {
        checkOpen()
        ensureBound()
        cursors.firstOrNull { it.id == id }?.cursor
    }

    override fun beforeReplace(content: Content) {
        synchronized(lock) {
            if (content !== boundContent) return
            pendingMutation = null
            if (cursors.isNotEmpty()) {
                cursors.clear()
                onCursorsChanged()
            }
        }
    }

    override fun beforeModification(content: Content) {
        synchronized(lock) {
            if (closed || content !== boundContent) return
            val lineStarts = IntArray(content.lineCount) { line ->
                content.indexer.getCharIndex(line, 0)
            }
            pendingMutation = PendingMutation(
                lineStarts = lineStarts,
                cursorIndices = cursors.map { it to it.cursor.left },
            )
        }
    }

    override fun afterInsert(
        content: Content,
        startLine: Int,
        startColumn: Int,
        endLine: Int,
        endColumn: Int,
        insertedContent: CharSequence,
    ) {
        synchronized(lock) {
            if (closed || content !== boundContent) return
            val pending = pendingMutation ?: return
            val start = offsetAt(pending.lineStarts, startLine, startColumn)
            val insertedLength = insertedContent.length
            applyMappedPositions(content, pending) { index ->
                if (index >= start) index + insertedLength else index
            }
            pendingMutation = null
        }
    }

    override fun afterDelete(
        content: Content,
        startLine: Int,
        startColumn: Int,
        endLine: Int,
        endColumn: Int,
        deletedContent: CharSequence,
    ) {
        synchronized(lock) {
            if (closed || content !== boundContent) return
            val pending = pendingMutation ?: return
            val start = offsetAt(pending.lineStarts, startLine, startColumn)
            val end = offsetAt(pending.lineStarts, endLine, endColumn)
            val removedLength = (end - start).coerceAtLeast(0)
            applyMappedPositions(content, pending) { index ->
                when {
                    index <= start -> index
                    index >= end -> index - removedLength
                    else -> start
                }
            }
            pendingMutation = null
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            boundContent?.removeContentListener(this)
            boundContent = null
            pendingMutation = null
            val hadCursors = cursors.isNotEmpty()
            cursors.clear()
            if (hadCursors) onCursorsChanged()
        }
    }

    private fun ensureBound(): Content {
        checkOpen()
        val current = contentProvider()
        if (current !== boundContent) {
            boundContent?.removeContentListener(this)
            cursors.clear()
            pendingMutation = null
            boundContent = current
            current.addContentListener(this)
        }
        return current
    }

    private fun applyMappedPositions(
        content: Content,
        pending: PendingMutation,
        mapper: (Int) -> Int,
    ) {
        pending.cursorIndices.forEach { (tracked, oldIndex) ->
            if (cursors.none { it === tracked }) return@forEach
            val mapped = mapper(oldIndex).coerceIn(0, content.length)
            tracked.cursor.refreshAfterContentMutation()
            val position = content.indexer.getCharPosition(mapped)
            tracked.cursor.set(position.line, position.column)
        }
        if (pending.cursorIndices.isNotEmpty()) onCursorsChanged()
    }

    private fun offsetAt(lineStarts: IntArray, line: Int, column: Int): Int {
        require(line in lineStarts.indices) { "Mutation line is outside the pre-edit document" }
        return lineStarts[line] + column
    }

    private fun snapshotOf(tracked: TrackedCursor): ZeroEditorCursorSnapshot {
        val position = tracked.cursor.right()
        return ZeroEditorCursorSnapshot(
            id = tracked.id,
            index = position.index,
            line = position.line,
            column = position.column,
        )
    }

    private fun checkOpen() {
        check(!closed) { "ZeroEditorMultiCursorController is closed" }
    }
}
