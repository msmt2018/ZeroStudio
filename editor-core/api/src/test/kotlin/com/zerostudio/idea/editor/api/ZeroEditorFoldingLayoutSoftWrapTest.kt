package com.zerostudio.idea.editor.api

import android.os.Looper
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ZeroEditorFoldingLayoutSoftWrapTest {

    @Test
    fun foldingRemovesWrappedRowsAndKeepsBidiHitTestingOnVisibleLines() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText(
                listOf(
                    "fold header",
                    "0123456789 ".repeat(18) + "אבגדהוזחטיכלמנסע",
                    "left אבגדהוזח right 123 ".repeat(12),
                    "tail",
                ).joinToString("\n"),
            )

            // WordwrapLayout captures the measured viewport width when it is created. Measure
            // the View first so the layout is not initialized with a zero-width viewport.
            val width = 220
            val height = 900
            editor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            editor.layout(0, 0, width, height)

            editor.setWordwrap(true, false, true)
            awaitLayout(editor)

            val initialLayout = editor.layout
            val hiddenLineRows = initialLayout.getRowCountForLine(1)
            assertTrue("The fixture must wrap the hidden line", hiddenLineRows > 1)
            val initialRowCount = initialLayout.rowCount

            assertTrue(editor.foldLines(0, 1))
            awaitLayout(editor)

            val foldedLayout = editor.layout
            assertEquals(initialRowCount - hiddenLineRows, foldedLayout.rowCount)
            assertEquals(0, foldedLayout.getRowCountForLine(1))
            assertTrue(foldedLayout.getRowCountForLine(2) > 0)

            val positionOffset = foldedLayout.getCharLayoutOffset(2, 5)
            val hit = foldedLayout.getVisualPositionForLayoutOffset(
                positionOffset[0],
                positionOffset[1] + editor.getRowHeight() / 2f,
            )
            assertEquals(2, hit.line)
            assertTrue(hit.column in 0..editor.text.getColumnCount(2))
        } finally {
            editor.release()
        }
    }

    private fun awaitLayout(editor: ZeroEditor) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (editor.isLayoutBusy && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Editor layout did not finish", !editor.isLayoutBusy)
    }
}
