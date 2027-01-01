package com.zerostudio.idea.editor.api

import android.graphics.Canvas
import io.github.rosemoe.sora.widget.EditorRenderer
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * Sora renderer extension owned by ZeroEditor.
 *
 * Sora continues to perform the complete text/layout pass. The extension only adds secondary
 * selection outlines through EditorRenderer's protected text-region patcher, which already
 * accounts for wrapped rows, row translations, bidi text and visible-row clipping.
 *
 * Rendering stays gated by ZeroEditor's full-runtime availability flag. The class is installed
 * now so the renderer integration point is explicit, but it does not expose incomplete
 * multi-cursor visuals while editing, hit-testing and accessibility are still unfinished.
 */
internal class ZeroEditorRenderer(
    private val zeroEditor: ZeroEditor,
) : EditorRenderer(zeroEditor) {

    override fun drawView(canvas: Canvas) {
        super.drawView(canvas)
        if (!zeroEditor.isMultiCursorAvailable || !zeroEditor.multiCursorSettings.enabled) return

        val selections = zeroEditor.multiCursorController.selectionRanges(zeroEditor.text)
            ?: return
        if (selections.isEmpty()) return

        val borderColor = zeroEditor.colorScheme.getColor(EditorColorScheme.SELECTED_TEXT_BORDER)
        if (borderColor == 0) return

        val textOffset = -zeroEditor.offsetX + zeroEditor.measureTextRegionOffset()
        val borderWidth = zeroEditor.dpUnit.coerceAtLeast(1f)
        selections.asSequence()
            .filter { it.cursorId != null }
            .forEach { selection ->
                patchTextBackgroundRegions(
                    canvas,
                    textOffset,
                    selection.startIndex,
                    selection.endIndex,
                    0,
                    borderWidth,
                    borderColor,
                )
            }
    }
}
