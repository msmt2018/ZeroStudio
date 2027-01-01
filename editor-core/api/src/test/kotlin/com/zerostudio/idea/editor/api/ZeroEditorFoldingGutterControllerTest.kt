package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.styling.line.LineAnchorStyle
import io.github.rosemoe.sora.lang.styling.line.LineSideIcon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
class ZeroEditorFoldingGutterControllerTest {

    @Test
    fun collapsedFoldHeaderProducesNativeSoraSideIcon() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("zero\none\ntwo\nthree")
            assertTrue(editor.foldLines(1, 3))

            assertTrue(editor.foldingGutter.hasMarkerAt(1))
            val styles = mutableListOf<LineAnchorStyle>()
            editor.foldingGutter.getExtraStyles(1, styles)
            assertTrue(styles.any { it is LineSideIcon })

            assertTrue(editor.unfoldLine(1))
            assertFalse(editor.foldingGutter.hasMarkerAt(1))
        } finally {
            editor.release()
        }
    }

    @Test
    fun gutterMarkerTracksFoldRangeAfterLineInsertion() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("zero\none\ntwo\nthree\nfour")
            assertTrue(editor.foldLines(2, 3))
            assertTrue(editor.foldingGutter.hasMarkerAt(2))

            editor.text.insert(0, 0, "new\n")
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(editor.foldingGutter.hasMarkerAt(2))
            assertTrue(editor.foldingGutter.hasMarkerAt(3))
        } finally {
            editor.release()
        }
    }

    @Test
    fun releasedEditorUnregistersFoldingGutterProvider() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        editor.setText("zero\none\ntwo")
        assertTrue(editor.foldLines(0, 2))
        val gutter = editor.foldingGutter

        editor.release()

        val styles = mutableListOf<LineAnchorStyle>()
        gutter.getExtraStyles(0, styles)
        assertTrue(styles.isEmpty())
        assertFalse(gutter.hasMarkerAt(0))
    }
}
