package com.zerostudio.idea.editor.api

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.styling.ExtraStylesProvider
import io.github.rosemoe.sora.lang.styling.line.LineAnchorStyle
import io.github.rosemoe.sora.lang.styling.line.LineSideIcon
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Editor-local line bookmarks backed by Sora's line-anchor rendering extension point.
 *
 * Bookmark positions are maintained from Sora content-change events. They are not persisted:
 * document identity and persistence belong to the IDE document/session layer.
 */
class ZeroEditorBookmarkController(
    private val editor: CodeEditor,
    private val color: Int? = null,
) : AutoCloseable {

    private val closed = AtomicBoolean(false)
    private val bookmarkLines = sortedSetOf<Int>()
    private val marker = BookmarkDrawable {
        color ?: editor.colorScheme.getColor(EditorColorScheme.LINE_NUMBER_CURRENT)
    }

    private val stylesProvider = object : ExtraStylesProvider {
        override fun getExtraStyles(line: Int, styles: MutableList<LineAnchorStyle>) {
            if (!closed.get() && line in bookmarkLines) {
                styles.add(LineSideIcon(line, marker))
            }
        }

        override fun providesSideHintIcons(): Boolean = true
    }

    private val subscription = editor.subscribeEvent<ContentChangeEvent> { event, _ ->
        if (closed.get()) return@subscribeEvent
        when (event.action) {
            ContentChangeEvent.ACTION_SET_NEW_TEXT -> bookmarkLines.clear()
            ContentChangeEvent.ACTION_INSERT -> {
                val updated = ZeroEditorBookmarkLineMapper.afterInsert(
                    bookmarkLines,
                    event.changeStart.line,
                    event.changeStart.column,
                    event.changeEnd.line,
                )
                bookmarkLines.clear()
                bookmarkLines.addAll(updated)
            }
            ContentChangeEvent.ACTION_DELETE -> {
                val updated = ZeroEditorBookmarkLineMapper.afterDelete(
                    bookmarkLines,
                    event.changeStart.line,
                    event.changeEnd.line,
                )
                bookmarkLines.clear()
                bookmarkLines.addAll(updated)
            }
        }
        editor.invalidate()
    }

    init {
        editor.registerExtraStylesProvider(stylesProvider)
    }

    val lines: List<Int>
        get() = bookmarkLines.toList()

    val size: Int
        get() = bookmarkLines.size

    fun contains(line: Int): Boolean = line in bookmarkLines

    fun toggle(line: Int): Boolean {
        checkOpen()
        require(line in 0 until editor.text.lineCount) { "Bookmark line is outside the document" }
        val added = if (!bookmarkLines.add(line)) {
            bookmarkLines.remove(line)
            false
        } else {
            true
        }
        editor.invalidate()
        return added
    }

    fun add(line: Int): Boolean {
        checkOpen()
        require(line in 0 until editor.text.lineCount) { "Bookmark line is outside the document" }
        val changed = bookmarkLines.add(line)
        if (changed) editor.invalidate()
        return changed
    }

    fun remove(line: Int): Boolean {
        checkOpen()
        val changed = bookmarkLines.remove(line)
        if (changed) editor.invalidate()
        return changed
    }

    fun clear() {
        checkOpen()
        if (bookmarkLines.isEmpty()) return
        bookmarkLines.clear()
        editor.invalidate()
    }

    fun next(fromLine: Int = editor.cursor.leftLine, wrap: Boolean = true): Int? {
        checkOpen()
        bookmarkLines.firstOrNull { it > fromLine }?.let { return it }
        return if (wrap) bookmarkLines.firstOrNull() else null
    }

    fun previous(fromLine: Int = editor.cursor.leftLine, wrap: Boolean = true): Int? {
        checkOpen()
        bookmarkLines.lastOrNull { it < fromLine }?.let { return it }
        return if (wrap) bookmarkLines.lastOrNull() else null
    }

    fun goToNext(fromLine: Int = editor.cursor.leftLine, wrap: Boolean = true): Boolean {
        val target = next(fromLine, wrap) ?: return false
        editor.setSelection(target, 0)
        editor.invalidate()
        return true
    }

    fun goToPrevious(fromLine: Int = editor.cursor.leftLine, wrap: Boolean = true): Boolean {
        val target = previous(fromLine, wrap) ?: return false
        editor.setSelection(target, 0)
        editor.invalidate()
        return true
    }

    private fun checkOpen() {
        check(!closed.get()) { "Bookmark controller has been closed" }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        subscription.unsubscribe()
        editor.unregisterExtraStylesProvider(stylesProvider)
        bookmarkLines.clear()
        editor.invalidate()
    }

    private class BookmarkDrawable(
        private val colorProvider: () -> Int,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colorProvider()
        }

        private val path = Path()

        override fun draw(canvas: Canvas) {
            val bounds: Rect = bounds
            if (bounds.isEmpty) return
            paint.color = colorProvider()
            val left = bounds.left.toFloat()
            val top = bounds.top.toFloat()
            val right = bounds.right.toFloat()
            val bottom = bounds.bottom.toFloat()
            val middle = (left + right) / 2f
            val notch = bottom - (right - left) * 0.28f
            path.reset()
            path.moveTo(left, top)
            path.lineTo(right, top)
            path.lineTo(right, bottom)
            path.lineTo(middle, notch)
            path.lineTo(left, bottom)
            path.close()
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated by Android Drawable API")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

}


internal object ZeroEditorBookmarkLineMapper {

    fun afterInsert(
        lines: Set<Int>,
        startLine: Int,
        startColumn: Int,
        endLine: Int,
    ): Set<Int> {
        val delta = endLine - startLine
        if (delta <= 0) return lines.toSortedSet()
        return lines.mapTo(sortedSetOf()) { line ->
            if (line > startLine || (startColumn == 0 && line == startLine)) {
                line + delta
            } else {
                line
            }
        }
    }

    fun afterDelete(
        lines: Set<Int>,
        startLine: Int,
        endLine: Int,
    ): Set<Int> {
        val delta = endLine - startLine
        if (delta <= 0) return lines.toSortedSet()
        return lines.mapTo(sortedSetOf()) { line ->
            when {
                line in startLine..endLine -> startLine
                line > endLine -> line - delta
                else -> line
            }
        }
    }
}
