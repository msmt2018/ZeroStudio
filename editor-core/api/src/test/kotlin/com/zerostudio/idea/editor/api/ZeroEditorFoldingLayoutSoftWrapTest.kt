package com.zerostudio.idea.editor.api

import android.os.Looper
import android.view.View
import io.github.rosemoe.sora.event.LayoutStateChangeEvent
import java.util.concurrent.atomic.AtomicBoolean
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

            // Listen before enabling word-wrap so the test observes this layout's actual
            // busy -> idle lifecycle, rather than an unrelated editor property.
            val observedBusy = AtomicBoolean(false)
            val observedIdleAfterBusy = AtomicBoolean(false)
            val layoutStateReceipt = editor.subscribeEvent(
                LayoutStateChangeEvent::class.java,
            ) { event, _ ->
                if (event.isLayoutBusy) {
                    observedBusy.set(true)
                } else if (observedBusy.get()) {
                    observedIdleAfterBusy.set(true)
                }
            }

            try {
                editor.setWordwrap(true, false, true)
                assertTrue("Wordwrap must be enabled for the fixture", editor.isWordwrap)
                awaitCondition("WordwrapLayout analysis did not complete") {
                    observedBusy.get() && observedIdleAfterBusy.get()
                }
                assertTrue(
                    "WordwrapLayout completed without producing wrapped rows",
                    editor.layout.getRowCountForLine(1) > 1,
                )
            } finally {
                layoutStateReceipt.unsubscribe()
            }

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
