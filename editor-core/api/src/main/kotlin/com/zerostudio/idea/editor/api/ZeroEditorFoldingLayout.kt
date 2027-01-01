package com.zerostudio.idea.editor.api

import android.util.SparseArray
import io.github.rosemoe.sora.lang.analysis.StyleUpdateRange
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentLine
import io.github.rosemoe.sora.util.IntPair
import io.github.rosemoe.sora.widget.layout.Layout
import io.github.rosemoe.sora.widget.layout.Row
import io.github.rosemoe.sora.widget.layout.RowIterator
import java.util.NoSuchElementException
import kotlin.math.floor

/**
 * A row-filtering Layout decorator for ZeroEditor folding.
 *
 * The delegate remains the sole owner of text measurement, soft-wrap rows, bidi regions,
 * inlay hints and row objects. This decorator maps visible row indices to delegate row indices
 * and translates vertical coordinates in both directions. It never mutates Content or creates
 * replacement Row geometry.
 */
internal class ZeroEditorFoldingLayout(
    private val delegate: Layout,
    private val content: Content,
    private val foldingModel: ZeroEditorFoldingModel,
    private val rowHeightPx: Int,
) : Layout by delegate {

    private val hiddenRanges = foldingModel.hiddenLineRanges()
    private val visibleToBaseRow: IntArray
    private val baseToVisibleRow: IntArray
    private val hiddenRowCount: Int

    /*
     * LineBreakLayout resolves pointer coordinates by asking EditorRenderer to create a text row.
     * EditorRenderer calls back into the editor's active Layout, which is this decorator, but the
     * delegate is asking for a base-row index. Keep that narrow re-entrant call in base-row space.
     */
    private val resolvingBaseVisualRow = ThreadLocal.withInitial { false }

    init {
        require(rowHeightPx > 0) { "Row height must be positive" }
        val baseCount = delegate.rowCount.coerceAtLeast(0)
        baseToVisibleRow = IntArray(baseCount) { -1 }
        val visibleRows = ArrayList<Int>(baseCount)
        for (baseRow in 0 until baseCount) {
            val line = delegate.getLineNumberForRow(baseRow)
            if (!isHidden(line)) {
                baseToVisibleRow[baseRow] = visibleRows.size
                visibleRows += baseRow
            }
        }
        visibleToBaseRow = visibleRows.toIntArray()
        hiddenRowCount = baseCount - visibleToBaseRow.size
    }

    fun delegateLayout(): Layout = delegate

    override fun destroyLayout() {
        delegate.destroyLayout()
    }

    override fun getLineNumberForRow(row: Int): Int {
        require(row in visibleToBaseRow.indices) { "Visible row is outside the layout" }
        return delegate.getLineNumberForRow(visibleToBaseRow[row])
    }

    override fun obtainRowIterator(initialRow: Int): RowIterator =
        obtainRowIterator(initialRow, null)

    override fun getCharPositionForLayoutOffset(offsetX: Float, offsetY: Float): Long {
        val position = getVisualPositionForLayoutOffset(offsetX, offsetY)
        return IntPair.pack(position.line, position.column)
    }

    override fun getCharLayoutOffset(line: Int, column: Int): FloatArray =
        getCharLayoutOffset(line, column, null)

    override fun obtainRowIterator(
        initialRow: Int,
        preloadedLines: SparseArray<ContentLine>?,
    ): RowIterator {
        if (initialRow !in visibleToBaseRow.indices) {
            return object : RowIterator {
                override fun next(): Row = throw NoSuchElementException("No more visible rows")
                override fun hasNext(): Boolean = false
                override fun reset() = Unit
            }
        }

        val firstBaseRow = visibleToBaseRow[initialRow]
        val source = delegate.obtainRowIterator(firstBaseRow, preloadedLines)
        return object : RowIterator {
            private var visibleIndex = initialRow
            private var baseIndex = firstBaseRow

            override fun next(): Row {
                if (!hasNext()) throw NoSuchElementException("No more visible rows")
                val targetBaseRow = visibleToBaseRow[visibleIndex++]
                while (baseIndex < targetBaseRow) {
                    source.next()
                    baseIndex++
                }
                val row = source.next()
                baseIndex++
                return row
            }

            override fun hasNext(): Boolean = visibleIndex < visibleToBaseRow.size

            override fun reset() {
                source.reset()
                visibleIndex = initialRow
                baseIndex = firstBaseRow
            }
        }
    }

    override fun getRowAt(rowIndex: Int): Row {
        if (resolvingBaseVisualRow.get() == true) {
            require(rowIndex in 0 until delegate.rowCount) { "Base row is outside the layout" }
            return delegate.getRowAt(rowIndex)
        }
        require(rowIndex in visibleToBaseRow.indices) { "Visible row is outside the layout" }
        return delegate.getRowAt(visibleToBaseRow[rowIndex])
    }

    override fun getLayoutHeight(): Int =
        (delegate.layoutHeight - hiddenRowCount * rowHeightPx).coerceAtLeast(0)

    override fun getRowCount(): Int = visibleToBaseRow.size

    override fun getVisualPositionForLayoutOffset(offsetX: Float, offsetY: Float): Layout.VisualLocation {
        if (visibleToBaseRow.isEmpty()) {
            return delegate.getVisualPositionForLayoutOffset(offsetX, 0f)
        }

        val visibleRow = floor(offsetY.coerceAtLeast(0f) / rowHeightPx)
            .toInt()
            .coerceIn(0, visibleToBaseRow.lastIndex)
        val rowLocalY = offsetY - visibleRow * rowHeightPx
        val baseY = visibleToBaseRow[visibleRow] * rowHeightPx + rowLocalY

        val previous = resolvingBaseVisualRow.get()
        resolvingBaseVisualRow.set(true)
        val location = try {
            delegate.getVisualPositionForLayoutOffset(offsetX, baseY)
        } finally {
            resolvingBaseVisualRow.set(previous)
        }
        if (!isHidden(location.line)) return location

        val anchorLine = foldingModel.visibleAnchorLine(location.line)
            .coerceIn(0, content.lineCount - 1)
        return Layout.VisualLocation(
            anchorLine,
            content.getColumnCount(anchorLine),
            location.element,
            location.isInElementBounds,
        )
    }

    override fun getCharLayoutOffset(line: Int, column: Int, array: FloatArray?): FloatArray {
        require(line in 0 until content.lineCount) { "Line is outside the document" }
        val visibleLine = if (isHidden(line)) {
            foldingModel.visibleAnchorLine(line).coerceIn(0, content.lineCount - 1)
        } else {
            line
        }
        val visibleColumn = if (visibleLine != line) {
            content.getColumnCount(visibleLine)
        } else {
            column.coerceIn(0, content.getColumnCount(line))
        }
        val baseOffset = delegate.getCharLayoutOffset(visibleLine, visibleColumn, array)
        val baseRow = delegate.getRowIndexForPosition(content.getCharIndex(visibleLine, visibleColumn))
        val visibleRow = visibleIndexForBaseRow(baseRow)
        val removedRowsBefore = (baseRow - visibleRow).coerceAtLeast(0)
        baseOffset[0] -= removedRowsBefore * rowHeightPx
        return baseOffset
    }

    override fun getRowCountForLine(line: Int): Int {
        if (isHidden(line)) return 0
        return delegate.getRowCountForLine(line)
    }

    override fun getUpPosition(line: Int, column: Int): Long {
        val position = delegate.getUpPosition(line, column)
        val targetLine = IntPair.getFirst(position)
        if (!isHidden(targetLine)) return position
        val visibleLine = foldingModel.visibleAnchorLine(targetLine).coerceIn(0, content.lineCount - 1)
        return IntPair.pack(visibleLine, column.coerceIn(0, content.getColumnCount(visibleLine)))
    }

    override fun getDownPosition(line: Int, column: Int): Long {
        val position = delegate.getDownPosition(line, column)
        val targetLine = IntPair.getFirst(position)
        if (!isHidden(targetLine)) return position
        val nextLine = foldingModel.nextVisibleLine(targetLine).coerceIn(0, content.lineCount - 1)
        val visibleLine = if (isHidden(nextLine)) {
            foldingModel.visibleAnchorLine(nextLine).coerceIn(0, content.lineCount - 1)
        } else {
            nextLine
        }
        return IntPair.pack(visibleLine, column.coerceIn(0, content.getColumnCount(visibleLine)))
    }

    override fun getRowIndexForPosition(index: Int): Int {
        val position = content.indexer.getCharPosition(index.coerceIn(0, content.length))
        val visibleLine = if (isHidden(position.line)) {
            foldingModel.visibleAnchorLine(position.line).coerceIn(0, content.lineCount - 1)
        } else {
            position.line
        }
        val visibleColumn = if (visibleLine != position.line) {
            content.getColumnCount(visibleLine)
        } else {
            position.column.coerceIn(0, content.getColumnCount(visibleLine))
        }
        val baseRow = delegate.getRowIndexForPosition(content.getCharIndex(visibleLine, visibleColumn))
        return visibleIndexForBaseRow(baseRow)
    }

    override fun invalidateLines(range: StyleUpdateRange) {
        delegate.invalidateLines(range)
    }

    private fun visibleIndexForBaseRow(baseRow: Int): Int {
        if (baseToVisibleRow.isEmpty()) return 0
        val safeBaseRow = baseRow.coerceIn(0, baseToVisibleRow.lastIndex)
        val direct = baseToVisibleRow[safeBaseRow]
        if (direct >= 0) return direct

        val line = delegate.getLineNumberForRow(safeBaseRow)
        val anchorLine = foldingModel.visibleAnchorLine(line).coerceIn(0, content.lineCount - 1)
        val anchorBaseRow = delegate.getRowIndexForPosition(
            content.getCharIndex(anchorLine, 0),
        ).coerceIn(0, baseToVisibleRow.lastIndex)
        val anchorVisibleRow = baseToVisibleRow[anchorBaseRow]
        if (anchorVisibleRow >= 0) return anchorVisibleRow

        for (candidate in anchorBaseRow downTo 0) {
            val mapped = baseToVisibleRow[candidate]
            if (mapped >= 0) return mapped
        }
        return 0
    }

    private fun isHidden(line: Int): Boolean {
        var low = 0
        var high = hiddenRanges.size / 2 - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val start = hiddenRanges[middle * 2]
            val end = hiddenRanges[middle * 2 + 1]
            when {
                line < start -> high = middle - 1
                line > end -> low = middle + 1
                else -> return true
            }
        }
        return false
    }
}
