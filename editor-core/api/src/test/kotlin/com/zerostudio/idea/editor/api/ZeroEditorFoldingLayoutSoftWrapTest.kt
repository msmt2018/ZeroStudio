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
                    "0123456789 ".repeat(32),
                    "left אבגדהוזח right 123 ".repeat(12),
                    "tail",
                ).joinToString("\n"),
            )

            // WordwrapLayout captures the measured viewport width when it is created.
            val width = 128
            val height = 900
            editor.setWordwrap(false, false, true)
            editor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            editor.layout(0, 0, width, height)
            assertEquals(width, editor.width)

            // Force a fresh WordwrapLayout after the viewport has a stable non-zero width.
            editor.setWordwrap(true, false, true)
            assertTrue("Wordwrap must be enabled for the fixture", editor.isWordwrap)
            // The row table is installed only after the asynchronous layout task posts
            // its lifecycle callback. Wait for that completion signal first so a failed
            // worker/callback is distinguishable from a valid one-row result.
            awaitCondition("WordwrapLayout analysis did not complete") {
                editor.isEditable
            }
            assertTrue(
                "WordwrapLayout completed without producing wrapped rows",
                editor.layout.getRowCountForLine(1) > 1,
            )

            val initialLayout = editor.layout
            val hiddenLineRows = initialLayout.getRowCountForLine(1)
            val initialRowCount = initialLayout.rowCount

            assertTrue(editor.foldLines(0, 1))
            awaitCondition("Folding layout did not hide the selected line") {
                editor.layout.getRowCountForLine(1) == 0
            }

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

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(message, condition())
    }
}
