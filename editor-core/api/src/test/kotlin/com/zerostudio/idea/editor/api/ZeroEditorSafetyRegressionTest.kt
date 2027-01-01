package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.completion.snippet.CodeSnippet
import io.github.rosemoe.sora.widget.CodeEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ZeroEditorSafetyRegressionTest {

    @Test
    fun invalidSnippetDoesNotDeleteCurrentSelection() {
        val editor = CodeEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("selected text")
            editor.setSelectionRegion(0, 0, 0, "selected text".length)

            val controller = ZeroEditorSnippetController(editor)
            val inserted = controller.insert(CodeSnippet.Builder().build())

            assertFalse(inserted)
            assertEquals("selected text", editor.text.toString())
            assertEquals(
                "selected text",
                editor.text.substring(editor.cursor.left().index, editor.cursor.right().index),
            )
        } finally {
            editor.release()
        }
    }

    @Test
    fun diagnosticsFromPreviousDocumentVersionAreRejected() {
        val editor = CodeEditor(RuntimeEnvironment.getApplication())
        val controller = ZeroEditorDiagnosticsController(editor)
        try {
            editor.setText("abc")
            val analysisVersion = controller.currentDocumentVersion
            editor.setText("xabc")

            val diagnostic = ZeroEditorDiagnostic(
                id = 1L,
                startIndex = 0,
                endIndex = 1,
                severity = ZeroEditorDiagnosticSeverity.ERROR,
                briefMessage = "stale",
            )

            assertFalse(controller.setDiagnostics(analysisVersion, listOf(diagnostic)))
            assertTrue(controller.diagnostics().isEmpty())

            val currentVersion = controller.currentDocumentVersion
            assertTrue(controller.setDiagnostics(currentVersion, listOf(diagnostic)))
            assertEquals(1, controller.diagnostics().size)
        } finally {
            controller.close()
            editor.release()
        }
    }

    @Test
    fun pointerInputListenerObservesEventsAfterSoraHandling() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        val observedAction = java.util.concurrent.atomic.AtomicReference<Int?>(null)
        editor.setPointerInputListener { _, event ->
            observedAction.set(event.actionMasked)
        }
        val event = android.view.MotionEvent.obtain(
            0L,
            0L,
            android.view.MotionEvent.ACTION_CANCEL,
            0f,
            0f,
            0,
        )

        try {
            editor.onTouchEvent(event)
            assertEquals(android.view.MotionEvent.ACTION_CANCEL, observedAction.get())
            editor.release()
            observedAction.set(null)
            editor.onTouchEvent(event)
            assertEquals(null, observedAction.get())
        } finally {
            event.recycle()
            editor.release()
        }
    }

    @Test
    fun zeroEditorReleaseIsIdempotentAndSettingsAreInstanceLocal() {
        val first = ZeroEditor(RuntimeEnvironment.getApplication())
        val second = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            val compact = ZeroEditorSettings(tabSize = 2, textSizeSp = 16f)
            first.applySettings(compact)
            first.applySettings(compact)
            first.applyEditorConfig(ZeroEditorConfig(tabWidth = 3))
            assertEquals(3, first.tabWidth)
            first.applySettings(compact)
            second.applySettings(ZeroEditorSettings())

            assertEquals(2, first.tabWidth)
            assertEquals(4, second.tabWidth)
            assertTrue(first.textSizePx != second.textSizePx)
        } finally {
            first.release()
            first.release()
            second.release()
        }
    }

    @Test
    fun cachedDiagnosticRegionsRemainStableAcrossProviderInvalidations() {
        val editor = CodeEditor(RuntimeEnvironment.getApplication())
        val controller = ZeroEditorDiagnosticsController(editor)
        try {
            editor.setText("abc")
            val version = controller.currentDocumentVersion
            val diagnostic = ZeroEditorDiagnostic(
                id = 9L,
                startIndex = 0,
                endIndex = 2,
                severity = ZeroEditorDiagnosticSeverity.WARNING,
                briefMessage = "cached",
            )
            assertTrue(controller.setDiagnostics(version, listOf(diagnostic)))

            editor.invalidateDiagnostics()
            editor.invalidateDiagnostics()

            val regions = editor.diagnostics?.regions.orEmpty()
            assertEquals(1, regions.size)
            assertEquals(0, regions.single().startIndex)
            assertEquals(2, regions.single().endIndex)
        } finally {
            controller.close()
            editor.release()
        }
    }

    @Test
    fun editorConfigIndentStyleAppliesToGenericSoraLanguage() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.applyEditorConfig(
                ZeroEditorConfig(indentStyle = ZeroEditorIndentStyle.TABS, indentSize = 2),
            )
            assertTrue(editor.editorLanguage.useTab())
            assertEquals(2, editor.tabWidth)

            editor.applyEditorConfig(
                ZeroEditorConfig(indentStyle = ZeroEditorIndentStyle.SPACES, indentSize = 3),
            )
            assertFalse(editor.editorLanguage.useTab())
            assertEquals(3, editor.tabWidth)
        } finally {
            editor.release()
        }
    }

    @Test
    fun selectedLineRangeMoveUpdatesEditorSelection() {
        val editor = ZeroEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("before\nfirst\nsecond\nafter")
            editor.setLayoutBusy(false)
            editor.setEditable(true)
            assertTrue(editor.isEditable)
            editor.setSelectionRegion(1, 0, 3, 0)

            assertTrue(editor.lineActions.moveCurrentLineDown())

            assertEquals("before\nafter\nfirst\nsecond", editor.text.toString())
            assertEquals(2, editor.cursor.leftLine)
            assertEquals(0, editor.cursor.leftColumn)
            assertEquals(3, editor.cursor.rightLine)
            assertEquals(6, editor.cursor.rightColumn)
        } finally {
            editor.release()
        }
    }
}
