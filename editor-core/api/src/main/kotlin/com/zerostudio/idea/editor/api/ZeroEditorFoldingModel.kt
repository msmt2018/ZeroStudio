package com.zerostudio.idea.editor.api

/**
 * A document-line range that can be collapsed.
 *
 * Both bounds are zero-based and inclusive. The start line remains visible; lines
 * [startLine + 1, endLine] are hidden while the range is collapsed.
 */
data class ZeroEditorFoldingRange(
    val startLine: Int,
    val endLine: Int,
) {
    init {
        require(startLine >= 0) { "Folding start line must not be negative" }
        require(endLine > startLine) { "A folding range must contain at least two lines" }
    }

    fun containsLine(line: Int): Boolean = line > startLine && line <= endLine
}

/**
 * Pure folding state for a single document.
 *
 * This model deliberately does not claim to hide rows by itself. ZeroEditor must connect its
 * immutable hidden-line snapshot to a Sora Layout decorator before exposing visual folding.
 * Keeping range state independent makes parsing, persistence and edit mapping testable without
 * touching the editor view.
 *
 * All methods are synchronized. The returned collections and arrays are defensive copies.
 */
class ZeroEditorFoldingModel {

    private val folds = ArrayList<ZeroEditorFoldingRange>()

    @Volatile
    var version: Long = 0L
        private set

    private var cachedHiddenRanges: IntArray? = null

    val isEmpty: Boolean
        get() = synchronized(this) { folds.isEmpty() }

    fun ranges(): List<ZeroEditorFoldingRange> = synchronized(this) { folds.toList() }

    fun rangeAt(startLine: Int): ZeroEditorFoldingRange? = synchronized(this) {
        val index = indexOfStart(startLine)
        if (index >= 0) folds[index] else null
    }

    fun fold(range: ZeroEditorFoldingRange): Boolean = synchronized(this) {
        val index = indexOfStart(range.startLine)
        if (index >= 0) {
            if (folds[index] == range) return@synchronized false
            folds[index] = range
        } else {
            folds.add(-index - 1, range)
        }
        changed()
        true
    }

    fun unfold(startLine: Int): Boolean = synchronized(this) {
        val index = indexOfStart(startLine)
        if (index < 0) return@synchronized false
        folds.removeAt(index)
        changed()
        true
    }

    /** Opens every collapsed range whose hidden portion contains [line]. */
    fun reveal(line: Int): Boolean = synchronized(this) {
        require(line >= 0) { "Line must not be negative" }
        val removed = folds.removeAll { it.containsLine(line) }
        if (removed) changed()
        removed
    }

    fun clear(): Boolean = synchronized(this) {
        if (folds.isEmpty()) return@synchronized false
        folds.clear()
        changed()
        true
    }

    fun isHidden(line: Int): Boolean {
        require(line >= 0) { "Line must not be negative" }
        val ranges = hiddenLineRanges()
        var index = 0
        while (index + 1 < ranges.size) {
            if (line < ranges[index]) return false
            if (line <= ranges[index + 1]) return true
            index += 2
        }
        return false
    }

    /** Returns [line] or the first line below it that is not hidden. */
    fun nextVisibleLine(line: Int): Int {
        require(line >= 0) { "Line must not be negative" }
        val ranges = hiddenLineRanges()
        var index = 0
        while (index + 1 < ranges.size) {
            if (line < ranges[index]) return line
            if (line <= ranges[index + 1]) return ranges[index + 1] + 1
            index += 2
        }
        return line
    }

    /** Returns [line] or the first line above it that is not hidden. */
    fun previousVisibleLine(line: Int): Int {
        require(line >= 0) { "Line must not be negative" }
        val ranges = hiddenLineRanges()
        var index = 0
        while (index + 1 < ranges.size) {
            if (line < ranges[index]) return line
            if (line <= ranges[index + 1]) return ranges[index] - 1
            index += 2
        }
        return line
    }

    /**
     * Returns merged hidden ranges as pairs of inclusive zero-based line indices:
     * [firstStart, firstEnd, secondStart, secondEnd, ...].
     *
     * Nested and overlapping folds are merged; their visible start lines are never hidden.
     */
    fun hiddenLineRanges(): IntArray = synchronized(this) {
        cachedHiddenRanges?.let { return@synchronized it.copyOf() }
        val merged = ArrayList<Int>(folds.size * 2)
        for (fold in folds) {
            val first = fold.startLine + 1
            val last = fold.endLine
            if (merged.isNotEmpty() && first <= merged[merged.lastIndex] + 1) {
                if (last > merged[merged.lastIndex]) merged[merged.lastIndex] = last
            } else {
                merged.add(first)
                merged.add(last)
            }
        }
        val result = merged.toIntArray()
        cachedHiddenRanges = result
        result.copyOf()
    }

    /**
     * Maps collapsed ranges after a committed line edit.
     *
     * [startLine]/[endLine] are the inclusive old-document line bounds touched by the edit.
     * A fold strictly below the edit moves by [insertedLineCount - deletedLineCount]. A
     * same-line edit to a fold header is retained only when it does not change line count.
     * Any other edit intersecting a fold opens it, because its structural boundary is uncertain.
     *
     * Call once per committed document transaction, not once per low-level character event.
     */
    /**
     * Returns the nearest visible fold header that owns [line].
     *
     * Nested folds can have a header hidden by an outer fold. The method walks outward until
     * the returned line is visible, so layout hit-testing never maps to another hidden row.
     */
    fun visibleAnchorLine(line: Int): Int = synchronized(this) {
        require(line >= 0) { "Line must not be negative" }
        var candidate = line
        var owner = folds.firstOrNull { it.containsLine(candidate) }
        while (owner != null) {
            candidate = owner.startLine
            owner = folds.firstOrNull { it.containsLine(candidate) }
        }
        candidate
    }

    fun onLinesChanged(
        startLine: Int,
        endLine: Int,
        startColumn: Int,
        insertedLineCount: Int,
        deletedLineCount: Int,
    ): Boolean = synchronized(this) {
        require(startLine >= 0) { "Edit start line must not be negative" }
        require(endLine >= startLine) { "Edit end line must not precede start line" }
        require(startColumn >= 0) { "Edit start column must not be negative" }
        require(insertedLineCount >= 0) { "Inserted line count must not be negative" }
        require(deletedLineCount >= 0) { "Deleted line count must not be negative" }

        if (folds.isEmpty()) return@synchronized false
        val delta = insertedLineCount - deletedLineCount
        var modified = false
        val iterator = folds.listIterator()
        while (iterator.hasNext()) {
            val fold = iterator.next()
            when {
                endLine < fold.startLine ||
                    (endLine == fold.startLine && startColumn == 0) -> {
                    if (delta != 0) {
                        val shiftedStart = fold.startLine + delta
                        val shiftedEnd = fold.endLine + delta
                        if (shiftedStart < 0 || shiftedEnd <= shiftedStart) {
                            iterator.remove()
                        } else {
                            iterator.set(fold.copy(startLine = shiftedStart, endLine = shiftedEnd))
                        }
                        modified = true
                    }
                }
                startLine > fold.endLine -> Unit
                startLine == fold.startLine && endLine == fold.startLine && delta == 0 -> Unit
                else -> {
                    iterator.remove()
                    modified = true
                }
            }
        }
        if (modified) {
            folds.sortBy(ZeroEditorFoldingRange::startLine)
            changed()
        }
        modified
    }

    private fun indexOfStart(line: Int): Int {
        var low = 0
        var high = folds.lastIndex
        while (low <= high) {
            val middle = (low + high) ushr 1
            when {
                folds[middle].startLine < line -> low = middle + 1
                folds[middle].startLine > line -> high = middle - 1
                else -> return middle
            }
        }
        return -(low + 1)
    }

    private fun changed() {
        cachedHiddenRanges = null
        version++
    }
}
