package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentListener
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Supplier

/** Immutable description of one secondary, collapsed cursor. */
data class ZeroEditorCursorSnapshot(
    val id: Long,
    val index: Int,
    val line: Int,
    val column: Int,
)

/** A normalized selection range. A null cursorId identifies the primary Sora cursor. */
data class ZeroEditorSelectionRange(
    val cursorId: Long?,
    val startIndex: Int,
    val endIndex: Int,
)

/** A normalized, half-open selection range resolved from editor coordinates. */
data class ZeroEditorResolvedSelectionRange(
    val startIndex: Int,
    val endIndexExclusive: Int,
) {
    init {
        require(startIndex >= 0) { "Selection start must not be negative" }
        require(endIndexExclusive > startIndex) { "Selection range must be non-empty" }
    }
}

/**
 * Tracks secondary Sora cursors against Content mutations.
 *
 * The canonical Sora cursor remains owned by Content. Secondary cursors are mapped from UTF-16
 * offsets for each Content mutation and have their own inherited CachedIndexer instances.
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

    private data class CursorOffsets(
        val tracked: TrackedCursor,
        val left: Int,
        val right: Int,
    )

    private data class PendingMutation(
        val lineStarts: IntArray,
        val cursorOffsets: List<CursorOffsets>,
    )

    private val lock = Any()
    private val nextId = AtomicLong(1L)
    private val cursors = ArrayList<TrackedCursor>()
    private var boundContent: Content? = null
    private var pendingMutation: PendingMutation? = null
    private var activeCursorIdValue: Long? = null
    private var closed = false

    /** Logical identity of the cursor currently represented by Sora's primary cursor. */
    val activeCursorId: Long?
        get() = withControllerLock {
            checkOpen()
            ensureBound()
            activeCursorIdValue
        }

    /** Adds a collapsed secondary cursor at an absolute UTF-16 document index. */
    fun addCursorAt(index: Int): ZeroEditorCursorSnapshot? = withControllerLock {
        checkOpen()
        val content = ensureBound()
        val settings = settingsProvider()
        if (!settings.enabled || cursors.size + 1 >= settings.maximumCursorCount) return@withControllerLock null
        require(index in 0..content.length) { "Cursor index is outside the document" }

        val primary = content.cursor
        if (primary != null) {
            val primaryStart = minOf(primary.left, primary.right)
            val primaryEnd = maxOf(primary.left, primary.right)
            if (cursorPositionOverlapsRange(index, primaryStart, primaryEnd)) return@withControllerLock null
        }
        if (cursors.any {
                val start = minOf(it.cursor.left, it.cursor.right)
                val end = maxOf(it.cursor.left, it.cursor.right)
                cursorPositionOverlapsRange(index, start, end)
            }) return@withControllerLock null

        val position = content.indexer.getCharPosition(index)
        val cursor = ZeroEditorCursor(content).apply { set(position.line, position.column) }
        val tracked = TrackedCursor(nextId.getAndIncrement(), cursor)
        cursors += tracked
        markCursorsChanged()
        snapshotOf(tracked)
    }

    /** Adds a secondary selection at a non-empty UTF-16 document range. */
    fun addSelectionAt(startIndex: Int, endIndex: Int): ZeroEditorCursorSnapshot? = withControllerLock {
        checkOpen()
        val content = ensureBound()
        val settings = settingsProvider()
        if (!settings.enabled || cursors.size + 1 >= settings.maximumCursorCount) return@withControllerLock null
        require(startIndex in 0 until content.length) { "Selection start is outside the document" }
        require(endIndex in 1..content.length) { "Selection end is outside the document" }
        require(startIndex < endIndex) { "Selection must not be empty or reversed" }

        val primary = content.cursor
        if (primary != null && cursorOrRangeOverlaps(
                startIndex, endIndex, primary.left, primary.right
            )
        ) return@withControllerLock null
        if (cursors.any { cursorOrRangeOverlaps(startIndex, endIndex, it.cursor.left, it.cursor.right) }) {
            return@withControllerLock null
        }

        val start = content.indexer.getCharPosition(startIndex)
        val end = content.indexer.getCharPosition(endIndex)
        val cursor = ZeroEditorCursor(content).apply {
            setLeft(start.line, start.column)
            setRight(end.line, end.column)
        }
        val tracked = TrackedCursor(nextId.getAndIncrement(), cursor)
        cursors += tracked
        markCursorsChanged()
        snapshotOf(tracked)
    }

    /** Adds a collapsed secondary cursor at a line and column. */
    fun addCursorAt(line: Int, column: Int): ZeroEditorCursorSnapshot? = withControllerLock {
        checkOpen()
        val content = ensureBound()
        require(line in 0 until content.lineCount) { "Line is outside the document" }
        require(column in 0..content.getColumnCount(line)) { "Column is outside the line" }
        addCursorAt(content.indexer.getCharIndex(line, column))
    }

    /**
     * Makes a secondary cursor the primary Sora cursor while preserving the previous primary
     * cursor as a secondary cursor. Logical cursor IDs follow their positions across the swap.
     */
    fun activateCursor(id: Long): Boolean = withControllerLock {
        checkOpen()
        val content = ensureBound()
        if (!settingsProvider().enabled) return@withControllerLock false

        val targetIndex = cursors.indexOfFirst { it.id == id }
        if (targetIndex < 0) return@withControllerLock false
        val primary = content.cursor ?: return@withControllerLock false
        val target = cursors[targetIndex]
        val previousPrimaryId = activeCursorIdValue ?: nextId.getAndIncrement()

        val previousPrimaryLeft = primary.left
        val previousPrimaryRight = primary.right
        val nextPrimaryLeft = target.cursor.left
        val nextPrimaryRight = target.cursor.right

        val nextPrimaryLeftPosition = content.indexer.getCharPosition(nextPrimaryLeft)
        val nextPrimaryRightPosition = content.indexer.getCharPosition(nextPrimaryRight)
        val previousPrimaryLeftPosition = content.indexer.getCharPosition(previousPrimaryLeft)
        val previousPrimaryRightPosition = content.indexer.getCharPosition(previousPrimaryRight)

        primary.setLeft(nextPrimaryLeftPosition.line, nextPrimaryLeftPosition.column)
        primary.setRight(nextPrimaryRightPosition.line, nextPrimaryRightPosition.column)
        target.cursor.setLeft(previousPrimaryLeftPosition.line, previousPrimaryLeftPosition.column)
        target.cursor.setRight(previousPrimaryRightPosition.line, previousPrimaryRightPosition.column)

        cursors[targetIndex] = TrackedCursor(previousPrimaryId, target.cursor)
        activeCursorIdValue = id
        markCursorsChanged()
        true
    }

    /** Removes a secondary cursor. The primary Sora cursor cannot be removed here. */
    fun removeCursor(id: Long): Boolean = withControllerLock {
        checkOpen()
        ensureBound()
        val index = cursors.indexOfFirst { it.id == id }
        if (index < 0) return@withControllerLock false
        cursors.removeAt(index)
        markCursorsChanged()
        true
    }

    /** Removes all secondary cursors while preserving the editor's canonical Sora cursor. */
    fun clearSecondaryCursors() = withControllerLock {
        checkOpen()
        ensureBound()
        val hadCursors = cursors.isNotEmpty()
        cursors.clear()
        pendingMutation = null
        if (hadCursors) markCursorsChanged()
    }

    /** Returns an immutable, document-order snapshot of all secondary cursors. */
    fun snapshot(): List<ZeroEditorCursorSnapshot> = withControllerLock {
        checkOpen()
        ensureBound()
        cursors.map(::snapshotOf).sortedBy(ZeroEditorCursorSnapshot::index)
    }

    /** Returns collapsed primary and secondary cursor offsets, or null if any cursor is selected. */
    fun allCursorIndices(expectedContent: Content? = null): List<Int>? = withControllerLock {
        checkOpen()
        val content = ensureBound()
        if (expectedContent != null && expectedContent !== content) return@withControllerLock null
        if (!settingsProvider().enabled) return@withControllerLock null
        val primary = content.cursor ?: return@withControllerLock null
        if (primary.isSelected() || cursors.any { it.cursor.isSelected() }) return@withControllerLock null

        val indices = ArrayList<Int>(cursors.size + 1)
        indices += primary.right
        cursors.forEach { indices += it.cursor.right }
        if (indices.size > settingsProvider().maximumCursorCount) return@withControllerLock null
        if (indices.toSet().size != indices.size) return@withControllerLock null
        indices.sorted()
    }

    /** Returns all non-empty selections from the primary and secondary cursors. */
    fun selectionRanges(expectedContent: Content? = null): List<ZeroEditorSelectionRange>? =
        withControllerLock {
            checkOpen()
            val content = ensureBound()
            if (expectedContent != null && expectedContent !== content) return@withControllerLock null
            if (!settingsProvider().enabled) return@withControllerLock null
            val result = ArrayList<ZeroEditorSelectionRange>()
            val primary = content.cursor ?: return@withControllerLock null
            if (primary.isSelected()) {
                result += ZeroEditorSelectionRange(null, minOf(primary.left, primary.right), maxOf(primary.left, primary.right))
            }
            cursors.forEach { tracked ->
                val cursor = tracked.cursor
                if (cursor.isSelected()) {
                    result += ZeroEditorSelectionRange(
                        tracked.id, minOf(cursor.left, cursor.right), maxOf(cursor.left, cursor.right)
                    )
                }
            }
            result.sortedWith(compareBy(ZeroEditorSelectionRange::startIndex, ZeroEditorSelectionRange::endIndex))
        }

    /**
     * Returns every editing range, including the primary Sora cursor and collapsed secondary
     * cursors. Ranges are expressed as UTF-16 offsets and sorted in document order.
     */
    fun editRanges(expectedContent: Content? = null): List<ZeroEditorSelectionRange>? =
        withControllerLock {
            checkOpen()
            val content = ensureBound()
            if (expectedContent != null && expectedContent !== content) return@withControllerLock null
            if (!settingsProvider().enabled) return@withControllerLock null
            val primary = content.cursor ?: return@withControllerLock null
            val result = ArrayList<ZeroEditorSelectionRange>(cursors.size + 1)
            result += ZeroEditorSelectionRange(
                cursorId = null,
                startIndex = minOf(primary.left, primary.right),
                endIndex = maxOf(primary.left, primary.right),
            )
            cursors.forEach { tracked ->
                result += ZeroEditorSelectionRange(
                    cursorId = tracked.id,
                    startIndex = minOf(tracked.cursor.left, tracked.cursor.right),
                    endIndex = maxOf(tracked.cursor.left, tracked.cursor.right),
                )
            }
            val ordered = result.sortedWith(
                compareBy(ZeroEditorSelectionRange::startIndex, ZeroEditorSelectionRange::endIndex),
            )
            for (index in 1 until ordered.size) {
                val previous = ordered[index - 1]
                val current = ordered[index]
                val previousIsCollapsed = previous.startIndex == previous.endIndex
                val overlaps = if (previousIsCollapsed) {
                    current.startIndex == previous.startIndex
                } else {
                    current.startIndex < previous.endIndex
                }
                if (overlaps) return@withControllerLock null
            }
            ordered
        }

    /**
     * Replaces one secondary cursor's range with a non-empty selection.
     *
     * The range is expressed in UTF-16 document offsets, matching Sora Content indices. A
     * selection is rejected when it intersects the primary cursor/selection or another secondary
     * cursor/selection. The target cursor is excluded from collision checks.
     */
    fun setSelection(id: Long, startIndex: Int, endIndex: Int): Boolean = withControllerLock {
        checkOpen()
        val content = ensureBound()
        if (!settingsProvider().enabled) return@withControllerLock false
        require(startIndex in 0 until content.length) { "Selection start is outside the document" }
        require(endIndex in 1..content.length) { "Selection end is outside the document" }
        require(startIndex < endIndex) { "Selection must not be empty or reversed" }

        val target = cursors.firstOrNull { it.id == id } ?: return@withControllerLock false
        val primary = content.cursor ?: return@withControllerLock false
        if (cursorOrRangeOverlaps(startIndex, endIndex, primary.left, primary.right)) return@withControllerLock false
        if (cursors.any { other ->
                other !== target &&
                    cursorOrRangeOverlaps(startIndex, endIndex, other.cursor.left, other.cursor.right)
            }
        ) return@withControllerLock false

        val start = content.indexer.getCharPosition(startIndex)
        val end = content.indexer.getCharPosition(endIndex)
        target.cursor.setLeft(start.line, start.column)
        target.cursor.setRight(end.line, end.column)
        markCursorsChanged()
        true
    }

    /**
     * Collapses a secondary selection/cursor at an absolute UTF-16 document offset.
     *
     * A collapsed cursor cannot be placed inside another cursor's selected range or inside the
     * primary selection. The cursor being moved is excluded from collision checks.
     */
    fun setCursorPosition(id: Long, index: Int): Boolean = withControllerLock {
        checkOpen()
        val content = ensureBound()
        if (!settingsProvider().enabled) return@withControllerLock false
        require(index in 0..content.length) { "Cursor index is outside the document" }

        val target = cursors.firstOrNull { it.id == id } ?: return@withControllerLock false
        val primary = content.cursor ?: return@withControllerLock false
        val primaryStart = minOf(primary.left, primary.right)
        val primaryEnd = maxOf(primary.left, primary.right)
        if (cursorPositionOverlapsRange(index, primaryStart, primaryEnd)) return@withControllerLock false
        if (cursors.any { other ->
                other !== target && cursorPositionOverlapsRange(
                    index,
                    minOf(other.cursor.left, other.cursor.right),
                    maxOf(other.cursor.left, other.cursor.right),
                )
            }
        ) return@withControllerLock false

        val position = content.indexer.getCharPosition(index)
        target.cursor.set(position.line, position.column)
        markCursorsChanged()
        true
    }

    override fun beforeReplace(content: Content) {
        synchronized(lock) {
            if (content !== boundContent) return
            pendingMutation = null
            val hadLogicalCursors = cursors.isNotEmpty() || activeCursorIdValue != null
            activeCursorIdValue = null
            if (hadLogicalCursors) {
                cursors.clear()
                markCursorsChanged()
            }
        }
    }

    override fun beforeModification(content: Content) {
        synchronized(lock) {
            if (closed || content !== boundContent) return
            val lineStarts = IntArray(content.lineCount) { line -> content.indexer.getCharIndex(line, 0) }
            pendingMutation = PendingMutation(
                lineStarts = lineStarts,
                cursorOffsets = cursors.map { CursorOffsets(it, it.cursor.left, it.cursor.right) },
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

    override fun afterModification(content: Content) {
        synchronized(lock) {
            if (closed || content !== boundContent) return
        }
        flushPendingNotification()
    }

    override fun close() {
        withControllerLock {
            if (closed) return@withControllerLock
            closed = true
            boundContent?.removeContentListener(this)
            boundContent = null
            pendingMutation = null
            cursors.clear()
            activeCursorIdValue = null
            notificationPending = false
        }
    }

    private fun ensureBound(): Content {
        checkOpen()
        val current = contentProvider()
        if (current !== boundContent) {
            boundContent?.removeContentListener(this)
            val hadLogicalCursors = cursors.isNotEmpty() || activeCursorIdValue != null
            cursors.clear()
            activeCursorIdValue = null
            pendingMutation = null
            boundContent = current
            current.addContentListener(this)
            if (hadLogicalCursors) markCursorsChanged()
        }
        return current
    }

    private fun applyMappedPositions(
        content: Content,
        pending: PendingMutation,
        mapper: (Int) -> Int,
    ) {
        pending.cursorOffsets.forEach { offsets ->
            val tracked = offsets.tracked
            if (cursors.none { it === tracked }) return@forEach
            val left = mapper(offsets.left).coerceIn(0, content.length)
            val right = mapper(offsets.right).coerceIn(0, content.length)
            tracked.cursor.refreshAfterContentMutation()
            val leftPosition = content.indexer.getCharPosition(left)
            val rightPosition = content.indexer.getCharPosition(right)
            tracked.cursor.setLeft(leftPosition.line, leftPosition.column)
            tracked.cursor.setRight(rightPosition.line, rightPosition.column)
        }
        if (pending.cursorOffsets.isNotEmpty()) markCursorsChanged()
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

    private fun cursorOrRangeOverlaps(
        rangeStart: Int,
        rangeEnd: Int,
        cursorLeft: Int,
        cursorRight: Int,
    ): Boolean {
        val cursorStart = minOf(cursorLeft, cursorRight)
        val cursorEnd = maxOf(cursorLeft, cursorRight)
        return if (cursorStart == cursorEnd) {
            cursorStart >= rangeStart && cursorStart < rangeEnd
        } else {
            rangeStart < cursorEnd && cursorStart < rangeEnd
        }
    }

    private fun cursorPositionOverlapsRange(index: Int, rangeStart: Int, rangeEnd: Int): Boolean =
        if (rangeStart == rangeEnd) index == rangeStart else index >= rangeStart && index < rangeEnd

    private var notificationPending = false

    private fun markCursorsChanged() {
        notificationPending = true
    }

    /** Calls the host only after releasing the controller state lock. */
    private fun flushPendingNotification() {
        val shouldNotify = synchronized(lock) {
            if (!notificationPending) {
                false
            } else {
                notificationPending = false
                true
            }
        }
        if (shouldNotify) onCursorsChanged()
    }

    private data class LockedResult<T>(val value: T)

    /**
     * Acquires the current document write lock before the controller state lock.
     *
     * Content dispatches listeners while holding its write lock. Using the same order here
     * prevents a writer from waiting for the controller while a controller operation waits
     * for that writer. If the host swaps the document while the lock is being acquired, retry
     * against the newly published instance.
     */
    private fun <T> withControllerLock(block: () -> T): T {
        while (true) {
            val content = contentProvider()
            val result = content.runWithWriteLock(
                Supplier {
                    synchronized(lock) {
                        if (contentProvider() !== content) null else LockedResult(block())
                    }
                }
            )
            if (result != null) {
                flushPendingNotification()
                return result.value
            }
        }
    }

    private fun checkOpen() {
        check(!closed) { "ZeroEditorMultiCursorController is closed" }
    }
}
