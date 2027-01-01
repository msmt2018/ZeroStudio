package com.zerostudio.idea.editor.api

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import io.github.rosemoe.sora.lang.styling.ExtraStylesProvider
import io.github.rosemoe.sora.lang.styling.line.LineAnchorStyle
import io.github.rosemoe.sora.lang.styling.line.LineSideIcon
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Displays a collapsed-fold affordance in Sora's native line-side gutter.
 *
 * The controller owns only the visual projection of the folding model. It does not infer
 * foldable regions, handle pointer gestures or persist fold state; those responsibilities stay
 * with the language/host and document layers respectively.
 */
class ZeroEditorFoldingGutterController internal constructor(
    private val editor: ZeroEditor,
    private val model: ZeroEditorFoldingModel,
) : ExtraStylesProvider, AutoCloseable {

    private val closed = AtomicBoolean(false)
    private val marker = FoldMarkerDrawable {
        editor.colorScheme.getColor(EditorColorScheme.LINE_NUMBER_CURRENT)
    }

    @Volatile
    private var collapsedHeaders: Set<Int> = emptySet()

    init {
        editor.registerExtraStylesProvider(this)
        refresh()
    }

    val collapsedLines: Set<Int>
        get() = collapsedHeaders.toSet()

    fun hasMarkerAt(line: Int): Boolean = !closed.get() && line in collapsedHeaders

    /**
     * Synchronizes the gutter projection with the current immutable folding-model snapshot.
     * This is called by ZeroEditor whenever fold ranges are changed or remapped after edits.
     */
    fun refresh(): Boolean {
        check(!closed.get()) { "Folding gutter controller has been closed" }
        val next = model.ranges().mapTo(sortedSetOf()) { it.startLine }
        if (collapsedHeaders == next) return false
        collapsedHeaders = next
        editor.invalidate()
        return true
    }

    override fun getExtraStyles(line: Int, styles: MutableList<LineAnchorStyle>) {
        if (!closed.get() && line in collapsedHeaders) {
            styles.add(LineSideIcon(line, marker))
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        collapsedHeaders = emptySet()
        editor.unregisterExtraStylesProvider(this)
        editor.invalidate()
    }

    private class FoldMarkerDrawable(
        private val colorProvider: () -> Int,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val bounds: Rect = bounds
            if (bounds.isEmpty) return
            val insetX = bounds.width() * 0.24f
            val insetY = bounds.height() * 0.2f
            val left = bounds.left + insetX
            val right = bounds.right - insetX
            val top = bounds.top + insetY
            val bottom = bounds.bottom - insetY
            val middleY = (top + bottom) / 2f

            paint.color = colorProvider()
            paint.strokeWidth = (bounds.width() * 0.11f).coerceAtLeast(1f)
            path.reset()
            path.moveTo(left, top)
            path.lineTo(right, middleY)
            path.lineTo(left, bottom)
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated by Android Drawable API")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
