package com.zerostudio.idea.editor.api

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ZeroEditorDocumentHitTestingTest {

    @Test
    fun hostCanResolveDocumentLineFromGutterCoordinates() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setWordwrap(false)
            editor.setText("zero\none\ntwo\nthree")
            val width = 320
            val height = 480
            editor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            editor.layout(0, 0, width, height)

            val point = editor.resolveDocumentPositionAtScreenPoint(
                0f,
                editor.getRowHeight() * 2f + 1f,
            )

            assertTrue("Gutter hit testing must return a document position", point != null)
            assertEquals(2, point!!.line)
            assertEquals(0, point.column)
        } finally {
            editor.release()
        }
    }

    @Test
    fun hostHitTestingRejectsPointsOutsideTheViewport() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("zero\none")
            val width = 320
            val height = 240
            editor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            editor.layout(0, 0, width, height)

            assertNull(editor.resolveDocumentPositionAtScreenPoint(-1f, 10f))
            assertNull(editor.resolveDocumentPositionAtScreenPoint(10f, -1f))
            assertNull(editor.resolveDocumentPositionAtScreenPoint(width.toFloat(), 10f))
            assertNull(editor.resolveDocumentPositionAtScreenPoint(10f, height.toFloat()))
            assertNull(editor.resolveDocumentPositionAtScreenPoint(Float.NaN, 10f))
        } finally {
            editor.release()
        }
    }
}
